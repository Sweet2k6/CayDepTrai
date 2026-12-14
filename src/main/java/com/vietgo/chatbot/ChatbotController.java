package com.vietgo.chatbot;

import com.vietgo.auth.CurrentUser;
import com.vietgo.consultation.ConsultationService;
import com.vietgo.domain.User;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Trang "Tro giup & tu van" va API cua chatbot.
 * POST /api/chatbot nhan JSON {"message": "..."} va tra ve ChatReply dang JSON.
 * Ngu canh hoi thoai luu trong HttpSession nen moi trinh duyet co mot cuoc tro chuyen rieng.
 */
@Controller
public class ChatbotController {

    private static final Logger log = LoggerFactory.getLogger(ChatbotController.class);
    static final int MAX_LENGTH = 300;
    /** Chong spam: toi da 20 cau hoi / phut / phien. */
    static final int RATE_LIMIT_PER_MINUTE = 20;
    private static final String RATE_KEY = "VIETGO_CHAT_RATE";

    public record ChatRequest(String message) {
    }

    /** Mot cau hoi thuong gap tren trang tro giup; html da duoc escape roi moi dinh dang. */
    public record Faq(String question, String html) {
    }

    public record FaqGroup(String title, String icon, List<Faq> items) {
    }

    private static final Object[][] FAQ = {
            {"Đặt vé & giữ chỗ", "bi-ticket-perforated", new String[][]{
                    {"Đặt vé trên VietGo gồm những bước nào?", "how_to_book"},
                    {"Giữ chỗ được bao lâu, quá hạn thì sao?", "hold_time"},
                    {"Mỗi đơn đặt được tối đa bao nhiêu vé?", "max_seats"},
                    {"Có bán vé khứ hồi không?", "round_trip"},
                    {"Muốn đổi ngày, đổi tên trên vé thì làm thế nào?", "change_ticket"}}},
            {"Thanh toán & vé điện tử", "bi-credit-card", new String[][]{
                    {"VietGo nhận những hình thức thanh toán nào?", "payment_methods"},
                    {"Đã trừ tiền nhưng đơn chưa thanh toán?", "payment_safety"},
                    {"Nhận vé ở đâu, có cần in vé không?", "eticket"},
                    {"Nên có mặt ở ga/bến trước bao lâu?", "boarding"}}},
            {"Hủy vé & hoàn tiền", "bi-arrow-counterclockwise", new String[][]{
                    {"Phí hủy vé tính thế nào?", "refund"},
                    {"Bao lâu thì nhận được tiền hoàn?", "refund_time"},
                    {"Chuyến bị hủy hoặc trễ thì sao?", "operator_cancel"}}},
            {"Hành khách, giá & ưu đãi", "bi-people", new String[][]{
                    {"Giá vé tàu và xe được tính như thế nào?", "price_formula"},
                    {"Trẻ em đi tàu, đi xe tính vé ra sao?", "child"},
                    {"Có những ưu đãi nào?", "discounts"},
                    {"Cần mang giấy tờ gì?", "id_docs"},
                    {"Hành lý được mang bao nhiêu?", "luggage"}}}
    };

    private final ChatbotService chatbot;
    private final ChatLogRepository logRepo;
    private final CurrentUser currentUser;
    private final KnowledgeBase kb;

    public ChatbotController(ChatbotService chatbot, ChatLogRepository logRepo, CurrentUser currentUser,
                             KnowledgeBase kb) {
        this.chatbot = chatbot;
        this.logRepo = logRepo;
        this.currentUser = currentUser;
        this.kb = kb;
    }

    @GetMapping("/tro-giup")
    public String help(Model model) {
        model.addAttribute("topics", ConsultationService.TOPICS);
        model.addAttribute("intentCount", kb.all().size());
        model.addAttribute("faqGroups", faqGroups());
        return "help";
    }

    @PostMapping("/api/chatbot")
    @ResponseBody
    public ResponseEntity<ChatReply> chat(@RequestBody ChatRequest req, HttpSession session) {
        String msg = req == null || req.message() == null ? "" : req.message().strip();
        if (msg.length() > MAX_LENGTH) msg = msg.substring(0, MAX_LENGTH);
        if (!allow(session)) {
            return ResponseEntity.status(429).body(ChatReply.of(
                    "Bạn gửi hơi nhanh, đợi một chút rồi hỏi tiếp nhé 🙏").intent("rate_limited"));
        }

        ChatContext ctx = (ChatContext) session.getAttribute(ChatContext.SESSION_KEY);
        if (ctx == null) ctx = new ChatContext();
        User user = currentUser.find().orElse(null);

        ChatReply reply;
        try {
            reply = chatbot.answer(msg, ctx, user, LocalDateTime.now());
        } catch (RuntimeException e) {
            log.error("Chatbot loi voi cau hoi: {}", msg, e);
            reply = ChatReply.of("Xin lỗi, mình đang gặp trục trặc khi xử lý câu này. Bạn thử lại sau ít phút "
                    + "hoặc gọi 1900 6868 nhé.").intent("error").unmatched();
        }
        session.setAttribute(ChatContext.SESSION_KEY, ctx);
        save(session, user, msg, reply);
        return ResponseEntity.ok(reply);
    }

    private List<FaqGroup> faqGroups() {
        List<FaqGroup> groups = new java.util.ArrayList<>();
        for (Object[] g : FAQ) {
            List<Faq> items = new java.util.ArrayList<>();
            for (String[] q : (String[][]) g[2]) {
                kb.byId(q[1]).ifPresent(it -> items.add(new Faq(q[0],
                        toHtml(it.answer().apply(new KnowledgeBase.Ask("", null, false)).getText()))));
            }
            groups.add(new FaqGroup((String) g[0], (String) g[1], items));
        }
        return groups;
    }

    /** Escape HTML truoc, sau do moi doi **dam**, *nghieng*, xuong dong -> an toan khi dung th:utext. */
    static String toHtml(String text) {
        String h = org.springframework.web.util.HtmlUtils.htmlEscape(text, "UTF-8");
        h = h.replaceAll("\\*\\*(.+?)\\*\\*", "<strong>$1</strong>");
        h = h.replaceAll("(^|[\\s(])\\*(?!\\s)(.+?)\\*(?=$|[\\s.,!?:)])", "$1<em>$2</em>");
        return h.replace("\n", "<br>");
    }

    @SuppressWarnings("unchecked")
    private boolean allow(HttpSession session) {
        Deque<Long> times = (Deque<Long>) session.getAttribute(RATE_KEY);
        if (times == null) times = new ArrayDeque<>();
        long now = System.currentTimeMillis();
        while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
        if (times.size() >= RATE_LIMIT_PER_MINUTE) return false;
        times.addLast(now);
        session.setAttribute(RATE_KEY, times);
        return true;
    }

    private void save(HttpSession session, User user, String question, ChatReply reply) {
        if (question.isEmpty()) return;
        try {
            ChatLog l = new ChatLog();
            l.setSessionKey(Integer.toHexString(session.getId().hashCode()));
            l.setUserEmail(user == null ? null : user.getEmail());
            l.setQuestion(question);
            l.setIntent(reply.getIntent());
            l.setMatched(reply.isMatched());
            String a = reply.getText();
            l.setAnswer(a.length() > 1000 ? a.substring(0, 1000) : a);
            logRepo.save(l);
        } catch (RuntimeException e) {
            log.warn("Khong ghi duoc log chatbot: {}", e.getMessage()); // log loi khong lam hong cau tra loi
        }
    }
}
