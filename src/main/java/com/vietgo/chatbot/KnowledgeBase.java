package com.vietgo.chatbot;

import com.vietgo.booking.BookingService;
import com.vietgo.bus.BusBookingValidator;
import com.vietgo.bus.BusFareCalculator;
import com.vietgo.bus.BusRefundPolicy;
import com.vietgo.common.RoundTripRules;
import com.vietgo.consultation.ConsultationService;
import com.vietgo.domain.Amenity;
import com.vietgo.domain.BusType;
import com.vietgo.domain.ConsultationChannel;
import com.vietgo.domain.PaymentMethod;
import com.vietgo.domain.TicketType;
import com.vietgo.domain.TrainCoachType;
import com.vietgo.domain.TrainPassengerType;
import com.vietgo.strategy.TicketStrategy;
import com.vietgo.strategy.TicketStrategyRegistry;
import com.vietgo.train.TrainBookingValidator;
import com.vietgo.train.TrainFareCalculator;
import com.vietgo.train.TrainRefundPolicy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.vietgo.common.Fmt.num;
import static com.vietgo.common.Fmt.vnd;

/**
 * Kho tri thuc cua chatbot: moi y dinh (intent) gom cac mau cau va ham sinh cau tra loi.
 *
 * Mau cau: "huy ve|hoan tien|phi+huy" nghia la khop khi cau chua "huy ve" HOAC "hoan tien"
 * HOAC chua dong thoi "phi" va "huy". Diem = tong do dai cac cum tu khop, mau cang cu the diem cang cao.
 *
 * Moi con so trong cau tra loi deu lay tu hang so cua tang nghiep vu (TrainFareCalculator, BusRefundPolicy...),
 * vi vay khi doi chinh sach trong code thi chatbot tra loi theo ngay, khong bi lech voi trang chinh sach.
 */
@Component
public class KnowledgeBase {

    /** Thong tin ve cau hoi dua vao ham tra loi. */
    public record Ask(String norm, TicketType type, boolean loggedIn) {
    }

    public record Intent(String id, String topic, List<String[]> patterns, Function<Ask, ChatReply> answer) {
    }

    public record Match(Intent intent, int score) {
    }

    private final List<Intent> intents = new ArrayList<>();
    private final TicketStrategy train;
    private final TicketStrategy bus;

    public KnowledgeBase(TicketStrategyRegistry strategies) {
        this.train = strategies.of(TicketType.TRAIN);
        this.bus = strategies.of(TicketType.BUS);
        build();
    }

    public List<Intent> all() {
        return intents;
    }

    /** Chon y dinh co diem cao nhat. Loi chao chi thang khi khong co y dinh nao khac. */
    public Optional<Match> best(String norm) {
        Match best = null;
        for (Intent it : intents) {
            int s = score(it, norm);
            if (s == 0) continue;
            if (it.topic().equals("smalltalk") && TextNorm.tokens(norm).size() > 6) s = Math.min(s, 2);
            if (best == null || s > best.score()) best = new Match(it, s);
        }
        return Optional.ofNullable(best);
    }

    public Optional<Intent> byId(String id) {
        return intents.stream().filter(i -> i.id().equals(id)).findFirst();
    }

    static int score(Intent it, String norm) {
        int best = 0;
        for (String[] p : it.patterns()) {
            int s = 0;
            boolean all = true;
            for (String phrase : p) {
                if (TextNorm.containsPhrase(norm, phrase)) {
                    s += phrase.length();
                } else {
                    all = false;
                    break;
                }
            }
            if (all) best = Math.max(best, s + 2 * (p.length - 1));
        }
        return best;
    }

    private void add(String id, String topic, String patterns, Function<Ask, ChatReply> fn) {
        List<String[]> ps = Arrays.stream(patterns.split("\\|"))
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> Arrays.stream(s.split("\\+")).map(String::trim).toArray(String[]::new))
                .toList();
        intents.add(new Intent(id, topic, ps, a -> fn.apply(a).intent(id)));
    }

    private static String byType(Ask a, String trainText, String busText) {
        if (a.type() == TicketType.TRAIN) return "**Vé tàu:** " + trainText;
        if (a.type() == TicketType.BUS) return "**Vé xe khách:** " + busText;
        return "**Tàu hỏa:** " + trainText + "\n\n**Xe khách:** " + busText;
    }

    // =====================================================================================
    private void build() {
        smallTalk();
        booking();
        payment();
        refund();
        passengers();
        tripInfo();
        account();
        support();
    }

    private void smallTalk() {
        add("greeting", "smalltalk",
                "xin chao|chao|chao ban|hello|helo|hi|alo|hey|ad oi|admin oi|shop oi|co ai khong|ban oi|e oi|em oi",
                a -> ChatReply.of("Chào bạn 👋 Mình là trợ lý tự động của **VietGo**. Mình có thể tìm chuyến tàu, "
                                + "xe khách ngay trong khung chat, tra cứu đơn theo mã, giải thích giá vé, chính sách "
                                + "hủy – hoàn tiền và đặt lịch tư vấn với nhân viên.\n"
                                + "Bạn thử gõ kiểu: *\"Tàu Hà Nội đi Huế ngày mai\"* nhé.")
                        .suggest("Tàu Hà Nội đi Đà Nẵng ngày mai", "Xe Sài Gòn đi Đà Lạt cuối tuần",
                                "Hủy vé được hoàn bao nhiêu?", "Đặt lịch tư vấn"));
        add("thanks", "smalltalk", "cam on|thank|thanks|tks|thank you|cam on nhieu|ok cam on|cam on ban|camon",
                a -> ChatReply.of("Không có gì ạ 😊 Nếu cần gì thêm bạn cứ nhắn, mình trực 24/7.")
                        .suggest("Tìm chuyến khác", "Vé của tôi"));
        add("bye", "smalltalk", "tam biet|bye|bye bye|hen gap lai|good bye|goodbye",
                a -> ChatReply.of("Chúc bạn có chuyến đi thuận lợi! Hẹn gặp lại 👋"));
        add("identity", "smalltalk",
                "ban la ai|ban la gi|may la ai|la nguoi that|nguoi that+khong|ai dang tra loi|chatbot|ban la bot|bot+a|ai tao ra ban",
                a -> ChatReply.of("Mình là **trợ lý tự động** của VietGo, không phải người thật. Mình trả lời dựa trên "
                                + "chính sách và dữ liệu chuyến đang mở bán của hệ thống nên con số luôn khớp với lúc bạn đặt vé.\n"
                                + "Với việc cần người xử lý (đặt vé đoàn, khiếu nại...), bạn có thể **đặt lịch tư vấn** "
                                + "hoặc gọi hotline **1900 6868** (7:00 – 22:00).")
                        .suggest("Đặt lịch tư vấn", "Liên hệ hotline"));
        add("capabilities", "smalltalk",
                "giup gi|lam duoc gi|ho tro gi|ban biet gi|tro giup|help|menu|chuc nang|hoi gi",
                a -> ChatReply.of("Mình giúp được mấy việc sau:\n"
                                + "• **Tìm chuyến**: \"tàu Sài Gòn – Nha Trang thứ 7\", \"xe Hà Nội Sa Pa tối nay 2 người\"\n"
                                + "• **Tra cứu đơn**: gõ mã đơn (vd TH7K2M9QX), hoặc \"vé của tôi\" khi đã đăng nhập\n"
                                + "• **Giá vé & ưu đãi**: cách tính giá, phụ phí lễ Tết, giảm giá trẻ em, sinh viên...\n"
                                + "• **Hủy – hoàn tiền**: phí hủy theo thời điểm, tính thử số tiền được hoàn theo mã đơn\n"
                                + "• **Lịch tư vấn**: xem khung giờ còn trống và cách đặt lịch")
                        .suggest("Tàu Hà Nội đi Huế ngày mai", "Giá vé tàu tính thế nào?", "Chính sách hoàn tiền",
                                "Lịch tư vấn còn trống ngày mai"));
        add("how_are_you", "smalltalk", "khoe khong|the nao roi|dang lam gi|an com chua",
                a -> ChatReply.of("Mình vẫn ổn và sẵn sàng tìm vé cho bạn 😄 Bạn định đi đâu?")
                        .suggest("Tìm vé tàu", "Tìm vé xe khách"));
    }

    private void booking() {
        add("how_to_book", "booking",
                "cach dat|dat ve nhu the nao|dat ve the nao|lam sao de dat|lam sao dat|huong dan dat|quy trinh dat|"
                        + "cac buoc dat|mua ve nhu the nao|mua ve o dau|dat ve o dau|dat ve+the nao|mua ve+the nao|"
                        + "dat ve+sao|cach mua",
                a -> ChatReply.of(byType(a,
                                "1) Tìm chuyến theo ga đi, ga đến, ngày đi → 2) chọn toa và chỗ trên sơ đồ (hoặc bấm "
                                        + "*Gợi ý chỗ liền nhau*) → 3) nhập thông tin hành khách (từ "
                                        + TrainBookingValidator.ID_REQUIRED_AGE + " tuổi cần CCCD/hộ chiếu) → 4) hệ thống "
                                        + "**giữ chỗ " + train.holdMinutes() + " phút** → 5) thanh toán → nhận vé điện tử có mã QR.",
                                "1) Tìm chuyến theo nơi đi, nơi đến, ngày đi (lọc được loại xe) → 2) chọn ghế/giường trên "
                                        + "sơ đồ xe → 3) chọn điểm đón – trả, khai báo hành lý, nhập hành khách → 4) hệ thống "
                                        + "**giữ chỗ " + bus.holdMinutes() + " phút** → 5) thanh toán → nhận vé điện tử có mã QR.")
                        + "\nBạn cần **đăng nhập** trước khi giữ chỗ để vé gắn với tài khoản.")
                        .link("Tìm vé tàu", "/tau-hoa").link("Tìm vé xe khách", "/xe-khach")
                        .suggest("Giữ chỗ được bao lâu?", "Thanh toán bằng gì?"));
        add("hold_time", "booking",
                "giu cho|giu ve|thoi gian giu|giu duoc bao lau|giu bao lau|dem nguoc|bao lau phai thanh toan|"
                        + "bao lau+thanh toan|phai thanh toan trong|han thanh toan",
                a -> ChatReply.of("Sau khi bấm giữ chỗ, ghế được khóa riêng cho bạn trong **" + train.holdMinutes()
                                + " phút với vé tàu** và **" + bus.holdMinutes() + " phút với vé xe khách**. Đồng hồ đếm ngược "
                                + "hiện ngay trên trang thanh toán.\n"
                                + "• Quá hạn chưa thanh toán: đơn chuyển sang *Hết hạn giữ chỗ*, ghế được nhả cho người khác "
                                + "(hệ thống quét mỗi 30 giây).\n"
                                + "• Mỗi tài khoản giữ tối đa **" + BookingService.MAX_ACTIVE_HOLDS + " đơn chưa thanh toán** "
                                + "cùng lúc, để tránh giữ ghế ảo.\n"
                                + "• Hủy đơn đang giữ chỗ thì **không mất phí**.")
                        .suggest("Thanh toán bằng gì?", "Đơn hết hạn thì sao?"));
        add("expired", "booking",
                "het han giu|qua gio thanh toan|bi huy tu dong|don het han|khong thanh toan kip|het gio giu|het han+don|"
                        + "het han+thanh toan|qua han",
                a -> ChatReply.of("Đơn hết hạn nghĩa là quá " + train.holdMinutes() + " phút (tàu) / " + bus.holdMinutes()
                                + " phút (xe) mà chưa thanh toán. Đơn này **không bị trừ tiền**, ghế đã trả lại cho hệ thống. "
                                + "Bạn chỉ cần tìm lại chuyến và giữ chỗ mới, nếu ghế cũ còn trống thì chọn lại được ngay.")
                        .link("Vé của tôi", "/don-hang").suggest("Tìm chuyến"));
        add("sales_close", "booking",
                "dong ban|ngung ban|sat gio|mua ve sat gio|truoc gio chay bao lau|dat truoc bao lau|truoc bao lau|"
                        + "dat som|mo ban|bao gio mo ban|dat truoc+ngay|mua truoc",
                a -> ChatReply.of(byType(a,
                                "Đóng bán trước giờ tàu chạy **" + train.salesCloseMinutes() + " phút**. Đặt trước từ **"
                                        + TrainFareCalculator.EARLY_BOOKING_DAYS + " ngày** trở lên được giảm thêm **"
                                        + TrainFareCalculator.EARLY_BOOKING_PERCENT + "%**.",
                                "Đóng bán trước giờ xuất bến **" + bus.salesCloseMinutes() + " phút**. Giá xe thay đổi theo "
                                        + "tỷ lệ lấp đầy nên đặt sớm thường rẻ hơn.")
                        + "\nChuyến đã khởi hành thì không bán nữa.")
                        .suggest("Phụ phí lễ Tết", "Giá xe thay đổi thế nào?"));
        add("max_seats", "booking",
                "toi da bao nhieu ve|toi da bao nhieu nguoi|toi da bao nhieu cho|bao nhieu ve mot lan|dat nhieu ve|"
                        + "ve doan|ve tap the|dat doan|di doan|nhom dong|so luong ve|gioi han+ve|toi da+ve|toi da+cho|cong ty+dat",
                a -> ChatReply.of("Mỗi đơn đặt tối đa **" + train.maxSeatsPerBooking() + " chỗ với tàu** và **"
                                + bus.maxSeatsPerBooking() + " chỗ với xe khách**. Xe khách từ **"
                                + BusFareCalculator.GROUP_MIN_SIZE + " khách/đơn** được giảm "
                                + BusFareCalculator.GROUP_DISCOUNT_PERCENT + "% giá vé.\n"
                                + "Đoàn đông hơn (công ty, trường học...) bạn nên đặt lịch tư vấn chủ đề *Đặt vé đoàn / vé tập thể*, "
                                + "nhân viên sẽ giữ chỗ theo khối và báo giá riêng.")
                        .link("Đặt lịch tư vấn", "/tu-van").suggest("Lịch tư vấn còn trống ngày mai"));
        add("round_trip", "booking",
                "khu hoi|di va ve|hai chieu|2 chieu|chieu ve|ve 2 chieu|round trip|ca di ca ve|ve luot ve",
                a -> ChatReply.of("Có hỗ trợ vé **khứ hồi** cho cả tàu và xe: ở ô tìm kiếm chọn *Khứ hồi* và ngày về.\n"
                                + "• Chiều về được giảm **" + RoundTripRules.RETURN_DISCOUNT_PERCENT + "%** trên giá vé "
                                + "(không giảm phí dịch vụ).\n"
                                + "• Chuyến về phải khởi hành sau giờ đến của chuyến đi, cùng số hành khách.\n"
                                + "• Hai chiều thanh toán một lần; mỗi chiều là một đơn riêng (cùng mã nhóm) nên muốn hủy "
                                + "chiều nào thì phí hủy tính theo chiều đó.")
                        .suggest("Chính sách hoàn tiền", "Tìm vé khứ hồi"));
        add("change_ticket", "booking",
                "doi ve|doi ngay|doi gio|doi chuyen|doi ten|sang ten|chuyen nhuong|doi cho|doi ghe|doi tau|doi xe|"
                        + "doi lich|doi sang chuyen|doi nguoi di|ban lai ve|nhuong ve",
                a -> ChatReply.of("Hiện VietGo **chưa đổi vé trực tiếp** (đổi ngày, đổi giờ, đổi tên). Cách làm là "
                                + "**hủy vé cũ** theo chính sách hoàn tiền rồi **đặt vé mới**.\n"
                                + "Vé tàu ghi họ tên và số giấy tờ của từng hành khách, nhân viên đối chiếu khi soát vé, "
                                + "nên không chuyển nhượng hay bán lại cho người khác được.\n"
                                + "Mẹo: hủy càng sớm phí càng thấp (từ 24 giờ trước giờ chạy chỉ mất phí "
                                + TrainRefundPolicy.FEE_EARLY_PERCENT + "%).")
                        .suggest("Phí hủy vé tàu", "Phí hủy vé xe"));
        add("seats_together", "booking",
                "ngoi canh|ngoi gan|ngoi chung|cung khoang|lien nhau|ghe canh|goi y cho|so do|chon cho|chon ghe|"
                        + "chon giuong|ghe dep|cua so|canh cua so|ghe dau|tang duoi|tang tren|giuong duoi|giuong tren",
                a -> ChatReply.of(byType(a,
                                "Trên sơ đồ toa bạn tự chọn từng chỗ. Đi nhóm thì bấm **Gợi ý chỗ liền nhau**: hệ thống "
                                        + "ưu tiên xếp cả nhóm vào **cùng một khoang** (toa giường), ưu tiên tầng thấp; nếu "
                                        + "không có khoang đủ chỗ thì tìm dãy chỗ trống có số gần nhau nhất trong cùng toa. "
                                        + "Giường tầng 1 khoang 6 đắt hơn 10%, tầng 3 rẻ hơn 10%.",
                                "Sơ đồ xe hiện đúng vị trí ghế/giường, xe 2 tầng ký hiệu A (tầng dưới) và B (tầng trên). "
                                        + "Ghế đã có người giữ hiện màu xám và không bấm được.")
                        + "\nMột chỗ chỉ một người giữ được tại một thời điểm, nên không lo bị trùng ghế.")
                        .suggest("Loại toa nào phù hợp?", "Các loại xe"));
        add("seat_taken", "booking",
                "da co nguoi|vua bi dat|vua co nguoi dat|khong chon duoc|cho bi khoa|ghe mau xam|bi nguoi khac dat|"
                        + "trung ghe|trung cho|loi chon|khong bam duoc|het cho|het ghe|het ve|sold out",
                a -> ChatReply.of("Mỗi chỗ trên một chuyến chỉ khóa được cho **một đơn** (ràng buộc duy nhất trong cơ sở dữ liệu). "
                                + "Nếu hai người bấm cùng lúc, người gửi trước giữ được, người sau nhận thông báo "
                                + "\"chỗ vừa được người khác đặt\" và chọn chỗ khác.\n"
                                + "Ghế xám có thể đang được người khác *giữ chỗ*; nếu họ không thanh toán thì sau "
                                + bus.holdMinutes() + "–" + train.holdMinutes() + " phút ghế được nhả lại. "
                                + "Chuyến hết chỗ thì bạn thử chuyến khác cùng ngày hoặc đổi sang xe khách/tàu.")
                        .suggest("Tìm chuyến khác"));
        add("booking_for_others", "booking",
                "dat ho|dat cho nguoi khac|mua ho|dat giup|mua cho bo me|mua cho nguoi than|dat cho ban|nguoi khac di",
                a -> ChatReply.of("Được bạn nhé. Người đặt (chủ tài khoản) là *người liên hệ*, còn ở bước hành khách bạn "
                                + "nhập đúng họ tên của người đi. Với vé tàu, hành khách từ "
                                + TrainBookingValidator.ID_REQUIRED_AGE + " tuổi phải nhập CCCD/hộ chiếu của **chính họ** "
                                + "vì khi lên tàu nhân viên đối chiếu giấy tờ.")
                        .suggest("Cần giấy tờ gì?"));
        add("lookup_howto", "booking",
                "tra cuu ve|kiem tra ve|tra cuu don|xem don|tinh trang ve|trang thai don|trang thai ve|ma don|ma dat cho|"
                        + "kiem tra don|don cua minh|xem lai ve",
                a -> ChatReply.of("Bạn gõ **mã đơn** vào đây (dạng TH… cho tàu, XK… cho xe, 9 ký tự) để mình tra trạng thái. "
                                + "Hoặc vào mục **Vé của tôi** để xem toàn bộ đơn. Vì lý do bảo mật, mình chỉ tra được đơn "
                                + "thuộc tài khoản đang đăng nhập.\n"
                                + "Trạng thái đơn: *Đang giữ chỗ* → *Đã thanh toán* (hoặc *Hết hạn giữ chỗ*) → có thể *Đã hủy*.")
                        .link("Vé của tôi", "/don-hang").suggest("Vé của tôi"));
    }

    private void payment() {
        String methods = Arrays.stream(PaymentMethod.values()).map(m -> "• " + m.getLabel())
                .collect(Collectors.joining("\n"));
        add("payment_methods", "payment",
                "thanh toan|tra tien|chuyen khoan|momo|zalopay|zalo pay|vnpay|the atm|napas|visa|mastercard|tien mat|"
                        + "phuong thuc|hinh thuc thanh toan|tra gop|cod|quet ma|vietqr|internet banking",
                a -> ChatReply.of("VietGo nhận các hình thức:\n" + methods + "\n"
                                + "Chưa hỗ trợ trả tiền mặt hay trả góp. Mỗi lần thanh toán hoặc hoàn tiền đều sinh một "
                                + "**mã giao dịch** (GD…) lưu trong lịch sử của đơn để đối soát.")
                        .suggest("Thanh toán có an toàn không?", "Giữ chỗ được bao lâu?"));
        add("payment_safety", "payment",
                "an toan|lua dao|bao mat the|mat tien|luu the|tru tien 2 lan|bi tru tien|tru tien|chua nhan ve|"
                        + "thanh toan roi|da chuyen tien|thanh toan loi|loi thanh toan|khong thanh toan duoc",
                a -> ChatReply.of("VietGo **không lưu số thẻ** của bạn; mật khẩu tài khoản được mã hóa một chiều (BCrypt).\n"
                                + "Nếu đã thanh toán mà đơn vẫn ở trạng thái *Đang giữ chỗ*: đừng thanh toán lại, hãy gửi "
                                + "mã đơn cho mình hoặc gọi **1900 6868** để nhân viên đối soát theo mã giao dịch. "
                                + "Hệ thống chỉ chuyển đơn sang *Đã thanh toán* một lần, nên không có chuyện một đơn bị ghi "
                                + "nhận thanh toán hai lần.")
                        .suggest("Vé của tôi", "Liên hệ hotline"));
        add("invoice", "payment", "hoa don|vat|xuat hoa don|hoa don do|hoa don dien tu|cong tac phi|ma so thue|mst",
                a -> ChatReply.of("Hiện website chưa tự xuất hóa đơn VAT. Bạn gửi email tới **hotro@vietgo.vn** kèm "
                                + "*mã đơn, tên công ty, mã số thuế, địa chỉ* để bộ phận kế toán xuất hóa đơn điện tử và gửi lại qua email.")
                        .suggest("Liên hệ hotline"));
    }

    private void refund() {
        String trainRefund = "Từ **" + TrainRefundPolicy.FULL_WINDOW_HOURS + " giờ** trở lên trước giờ chạy: phí **"
                + TrainRefundPolicy.FEE_EARLY_PERCENT + "%**; từ **" + TrainRefundPolicy.MIN_WINDOW_HOURS + " đến dưới "
                + TrainRefundPolicy.FULL_WINDOW_HOURS + " giờ**: phí **" + TrainRefundPolicy.FEE_LATE_PERCENT + "%**; "
                + "dưới " + TrainRefundPolicy.MIN_WINDOW_HOURS + " giờ: **không nhận hủy**. Phí tối thiểu "
                + vnd(TrainRefundPolicy.MIN_FEE_PER_TICKET) + "/vé, phí bảo hiểm không hoàn.";
        String busRefund = "Từ **" + BusRefundPolicy.FULL_WINDOW_HOURS + " giờ** trở lên trước giờ xuất bến: phí **"
                + BusRefundPolicy.FEE_EARLY_PERCENT + "%**; từ **" + BusRefundPolicy.MIN_WINDOW_HOURS + " đến dưới "
                + BusRefundPolicy.FULL_WINDOW_HOURS + " giờ**: phí **" + BusRefundPolicy.FEE_LATE_PERCENT + "%**; "
                + "dưới " + BusRefundPolicy.MIN_WINDOW_HOURS + " giờ: **không nhận hủy**. Phí đón tận nơi không hoàn.";
        add("refund", "refund",
                "huy ve|hoan tien|hoan ve|tra ve|tra lai ve|refund|khong di nua|doi y|huy don|bo ve|phi huy|mat phi|"
                        + "hoan bao nhieu|duoc hoan|tien hoan|chinh sach hoan|huy+mat|huy+phi|huy+duoc khong|muon huy|"
                        + "huy chuyen cua toi|khong di duoc|huy+bao nhieu|huy ve+bao nhieu|huy+mat bao nhieu|huy+tien",
                a -> ChatReply.of(refundByHours(a) + byType(a, trainRefund, busRefund)
                                + "\nHủy ngay trong trang chi tiết đơn, hệ thống tính sẵn số tiền hoàn trước khi bạn xác nhận. "
                                + "Đơn chưa thanh toán thì hủy miễn phí. Vé đã soát (đã lên tàu/xe) thì không hủy được.\n"
                                + "Muốn biết chính xác, bạn gửi **mã đơn** cho mình tính thử nhé.")
                        .link("Chính sách đầy đủ", "/chinh-sach").suggest("Tiền hoàn về khi nào?", "Vé của tôi"));
        add("refund_time", "refund",
                "bao lau nhan tien|bao lau thi hoan|khi nao nhan|tien ve khi nao|hoan ve dau|hoan vao dau|bao lau+hoan|"
                        + "tien hoan+khi nao|chua nhan duoc tien",
                a -> ChatReply.of("Khi bạn hủy, hệ thống ghi nhận ngay một **giao dịch hoàn tiền** (mã GD…) trong lịch sử đơn. "
                                + "Tiền được trả về **đúng phương thức đã thanh toán**; thời gian tiền về tài khoản tùy ngân hàng/ví, "
                                + "thường 3–7 ngày làm việc. Quá thời gian này bạn gửi mã đơn cho hotline để kiểm tra.")
                        .suggest("Liên hệ hotline"));
        add("operator_cancel", "refund",
                "chuyen bi huy|tau bi huy|xe bi huy|nha xe huy|tau tre|xe tre|tre gio|delay|hoan chuyen|bao lu|bao lut|"
                        + "thoi tiet|su co|tau hong|xe hong|ngung chay|dung chay|huy+do nha xe",
                a -> ChatReply.of("Nếu **nhà vận hành hủy chuyến** (thời tiết, sự cố kỹ thuật...), hệ thống tự hủy toàn bộ đơn "
                                + "của chuyến và **hoàn 100%** số tiền đã thanh toán, kể cả phí dịch vụ; đơn đang giữ chỗ thì tự hủy. "
                                + "Bạn sẽ thấy lý do và số tiền hoàn trong chi tiết đơn.\n"
                                + "Trường hợp tàu/xe trễ giờ, nhân viên liên hệ theo số điện thoại trên đơn; cần hỗ trợ gấp "
                                + "bạn gọi **1900 6868**.")
                        .suggest("Tiền hoàn về khi nào?"));
        add("missed", "refund",
                "lo tau|lo chuyen|lo xe|nho tau|nho xe|den muon|den tre|khong kip|khong len kip|bo lo",
                a -> ChatReply.of("Rất tiếc, khi chuyến đã khởi hành thì vé **không hủy, không hoàn** được nữa "
                                + "(tàu chỉ nhận hủy trước giờ chạy từ " + TrainRefundPolicy.MIN_WINDOW_HOURS + " giờ, xe từ "
                                + BusRefundPolicy.MIN_WINDOW_HOURS + " giờ). Nếu biết chắc không kịp, bạn nên hủy sớm để "
                                + "được hoàn phần lớn tiền vé.")
                        .suggest("Tìm chuyến khác"));
    }

    private void passengers() {
        add("discounts", "passenger",
                "giam gia|uu dai|khuyen mai|voucher|ma giam|sale|re hon|doi tuong uu tien|mien giam|coupon|chiet khau|"
                        + "duoc giam",
                a -> ChatReply.of(byType(a,
                                "trẻ em " + TrainPassengerType.CHILD.getDiscountPercent() + "%, học sinh – sinh viên "
                                        + TrainPassengerType.STUDENT.getDiscountPercent() + "%, người cao tuổi "
                                        + TrainPassengerType.ELDERLY.getDiscountPercent() + "% (không cộng dồn với nhau); "
                                        + "đặt trước từ " + TrainFareCalculator.EARLY_BOOKING_DAYS + " ngày giảm thêm "
                                        + TrainFareCalculator.EARLY_BOOKING_PERCENT + "%.",
                                "trẻ em " + com.vietgo.domain.BusPassengerType.CHILD.getDiscountPercent() + "%; nhóm từ "
                                        + BusFareCalculator.GROUP_MIN_SIZE + " khách giảm " + BusFareCalculator.GROUP_DISCOUNT_PERCENT
                                        + "% giá vé.")
                        + "\nVé khứ hồi: chiều về giảm thêm " + RoundTripRules.RETURN_DISCOUNT_PERCENT + "%. "
                        + "Hiện chưa áp dụng mã voucher.")
                        .suggest("Trẻ em đi tàu", "Vé sinh viên", "Vé khứ hồi"));
        add("child", "passenger",
                "tre em|tre con|em be|tre nho|con nho|be may tuoi|tre so sinh|con toi|chau toi|be nha|mang con|con be|"
                        + "tre+tuoi|be+tuoi|em be+ve",
                a -> ChatReply.of(byType(a,
                                "dưới " + TrainBookingValidator.FREE_CHILD_AGE + " tuổi **miễn vé**, đi cùng người lớn và "
                                        + "không có chỗ riêng; từ " + TrainPassengerType.CHILD.getMinAge() + " đến dưới "
                                        + (TrainPassengerType.CHILD.getMaxAge() + 1) + " tuổi giảm **"
                                        + TrainPassengerType.CHILD.getDiscountPercent() + "%**; từ 10 tuổi mua vé người lớn "
                                        + "(hoặc vé học sinh nếu có thẻ). Tuổi tính theo **ngày tàu chạy**.",
                                "dưới " + BusBookingValidator.CHILD_MIN_AGE + " tuổi đi kèm người lớn, **không cần mua vé** "
                                        + "(ngồi chung ghế); từ " + BusBookingValidator.CHILD_MIN_AGE + " đến "
                                        + BusBookingValidator.CHILD_MAX_AGE + " tuổi giảm **"
                                        + com.vietgo.domain.BusPassengerType.CHILD.getDiscountPercent() + "%**; từ 12 tuổi tính "
                                        + "như người lớn.")
                        + "\nTrẻ em phải đi cùng ít nhất một người lớn trong cùng đơn.")
                        .suggest("Cần giấy tờ gì?", "Các ưu đãi khác"));
        add("student", "passenger", "sinh vien|hoc sinh|the sinh vien|hssv|the hoc sinh|sv|sinh vien+giam|hoc sinh+giam|sinh vien+uu dai",
                a -> ChatReply.of("Vé tàu có đối tượng **Học sinh, sinh viên** giảm **"
                                + TrainPassengerType.STUDENT.getDiscountPercent() + "%** (từ "
                                + TrainPassengerType.STUDENT.getMinAge() + " đến " + TrainPassengerType.STUDENT.getMaxAge()
                                + " tuổi). Khi đặt cần nhập **mã thẻ HS-SV** (6–15 chữ cái hoặc chữ số) và mang thẻ theo "
                                + "để đối chiếu lúc soát vé.\nVé xe khách hiện chưa có giá riêng cho sinh viên.")
                        .suggest("Các ưu đãi khác", "Tàu Sài Gòn đi Nha Trang"));
        add("elderly", "passenger", "nguoi gia|cao tuoi|lon tuoi|ong ba|60 tuoi|huu tri|ong ba toi|bo me gia",
                a -> ChatReply.of("Vé tàu giảm **" + TrainPassengerType.ELDERLY.getDiscountPercent() + "%** cho người từ **"
                                + TrainPassengerType.ELDERLY.getMinAge() + " tuổi** (tính theo ngày tàu chạy), chọn đối tượng "
                                + "*Người cao tuổi* khi nhập hành khách. Xe khách chưa có mức giảm riêng.\n"
                                + "Gợi ý: người lớn tuổi nên chọn giường **tầng 1** hoặc toa ngồi mềm cho dễ lên xuống.")
                        .suggest("Loại toa nào phù hợp?"));
        add("id_docs", "passenger",
                "cccd|can cuoc|cmnd|chung minh|giay to|ho chieu|passport|giay khai sinh|mang theo gi|can gi khi|"
                        + "dinh danh|vneid",
                a -> ChatReply.of(byType(a,
                                "hành khách từ **" + TrainBookingValidator.ID_REQUIRED_AGE + " tuổi** phải nhập **CCCD (12 số)** "
                                        + "hoặc **hộ chiếu** (1 chữ cái + 7 số) và mang bản gốc khi lên tàu; dưới "
                                        + TrainBookingValidator.ID_REQUIRED_AGE + " tuổi mang giấy khai sinh. Một số giấy tờ "
                                        + "chỉ giữ được **một chỗ trên cùng một chuyến tàu**.",
                                "không bắt buộc giấy tờ khi đặt, chỉ cần họ tên và số điện thoại liên hệ; nhân viên đối "
                                        + "chiếu mã QR trên vé điện tử.")
                        + "\nTrên vé điện tử, số giấy tờ được che bớt (vd 0790****1234) để bảo vệ thông tin.")
                        .suggest("Vé điện tử dùng thế nào?"));
        add("foreigner", "passenger", "nguoi nuoc ngoai|foreigner|tieng anh|english|khach tay|viet kieu",
                a -> ChatReply.of("Khách nước ngoài đặt bình thường, ở ô giấy tờ nhập **số hộ chiếu**. Giao diện hiện có tiếng "
                                + "Việt; cần hỗ trợ tiếng Anh bạn đặt lịch tư vấn qua điện thoại hoặc video call.")
                        .suggest("Đặt lịch tư vấn"));
        add("luggage", "passenger",
                "hanh ly|vali|va li|kg|can nang|tui xach|mang do|do dac|thung|ky gui|xe may|xe dap|gui hang|cong kenh",
                a -> ChatReply.of(byType(a,
                                "hành lý xách tay khoảng 20 kg/khách theo quy định chung của đường sắt, để trên giá hoặc "
                                        + "gầm giường. VietGo chưa bán dịch vụ ký gửi hàng hóa, gửi xe máy.",
                                "miễn phí **" + BusFareCalculator.FREE_LUGGAGE_KG + " kg/khách**, phần vượt tính **"
                                        + vnd(BusFareCalculator.LUGGAGE_FEE_PER_KG) + "/kg**, tối đa **"
                                        + BusFareCalculator.MAX_LUGGAGE_KG + " kg/khách**. Bạn khai báo tổng số kg ở bước "
                                        + "nhập thông tin, giá được tính luôn vào đơn.")
                        + "")
                        .suggest("Đón tận nơi bao nhiêu tiền?"));
        add("pets", "passenger", "thu cung|con cho|con meo|cho meo|vat nuoi|mang cho|mang meo|pet|chim canh",
                a -> ChatReply.of("Tàu và xe trên VietGo **không nhận vật nuôi** đi cùng khoang hành khách. Nếu cần vận chuyển "
                                + "thú cưng, bạn liên hệ trực tiếp nhà xe hoặc dịch vụ vận chuyển chuyên biệt nhé."));
    }

    private void tripInfo() {
        String coaches = Arrays.stream(TrainCoachType.values())
                .map(t -> "• **" + t.getLabel() + "** (" + t.getCapacity() + " chỗ/toa, hệ số giá " + t.getClassFactor()
                        + "): " + amen(t.getAmenities()))
                .collect(Collectors.joining("\n"));
        String buses = Arrays.stream(BusType.values())
                .map(t -> "• **" + t.getLabel() + "**: " + amen(t.getAmenities()))
                .collect(Collectors.joining("\n"));
        add("train_classes", "trip",
                "loai toa|hang toa|ngoi mem|ngoi cung|giuong nam|khoang 4|khoang 6|toa vip|toa nao|chon toa|nen chon toa|"
                        + "khoang vip|giuong tang|tang 1|tang 2|tang 3|toa giuong|cac toa",
                a -> ChatReply.of("Các hạng toa trên tàu:\n" + coaches
                                + "\nGiá giường khoang 6: tầng 1 +10%, tầng 3 −10%; khoang 4: tầng 1 +5%. "
                                + "Đi đêm đường dài nên chọn giường nằm; đi ngắn dưới 4 tiếng ngồi mềm là đủ.")
                        .suggest("Giá vé tàu tính thế nào?"));
        add("bus_types", "trip",
                "loai xe|xe giuong|limousine|cabin|xe ghe|xe nao|45 cho|36 cho|24 phong|9 cho|giuong nam xe|phong nam|"
                        + "limo|xe vip|nen chon xe",
                a -> ChatReply.of("Các loại xe:\n" + buses
                                + "\nỞ trang tìm kiếm bạn lọc được theo loại xe. Giá gốc do nhà xe đặt cho từng chuyến.")
                        .suggest("Giá xe thay đổi thế nào?"));
        add("price_formula", "trip",
                "cach tinh gia|tinh gia|bang gia|gia ve tau|gia tau|gia xe|gia ve xe|bao nhieu tien|gia bao nhieu|"
                        + "het bao nhieu|ton bao nhieu|chi phi|gia ve|gia+bao nhieu|sao dat vay|gia cao",
                a -> ChatReply.of(byType(a,
                                "giá theo **cự ly lũy tiến**: " + TrainFareCalculator.TIER1_KM + " km đầu "
                                        + num(TrainFareCalculator.TIER1_RATE) + "đ/km, đến " + num(TrainFareCalculator.TIER2_KM)
                                        + " km " + num(TrainFareCalculator.TIER2_RATE) + "đ/km, phần còn lại "
                                        + num(TrainFareCalculator.TIER3_RATE) + "đ/km; nhân **hệ số hạng toa** (ngồi cứng 0,8 → "
                                        + "VIP 2,4) và hệ số tầng giường; cộng phụ phí lễ Tết/cuối tuần; trừ ưu đãi đối tượng; "
                                        + "cộng bảo hiểm " + vnd(TrainFareCalculator.INSURANCE_PER_PASSENGER) + "/khách.",
                                "giá gốc của chuyến (theo loại xe) cộng **phụ thu theo tỷ lệ lấp đầy** (từ "
                                        + BusFareCalculator.OCCUPANCY_MID + "% chỗ: +" + BusFareCalculator.OCCUPANCY_MID_PERCENT
                                        + "%, từ " + BusFareCalculator.OCCUPANCY_HIGH + "%: +"
                                        + BusFareCalculator.OCCUPANCY_HIGH_PERCENT + "%), phụ phí lễ Tết/cuối tuần; trừ ưu đãi "
                                        + "trẻ em, nhóm; cộng phí hành lý vượt và đón tận nơi nếu có.")
                        + "\nMọi khoản đều hiện từng dòng ở bảng giá trước khi bạn giữ chỗ. Gõ tuyến cụ thể (vd *giá tàu "
                        + "Hà Nội Huế*) mình báo giá tham khảo.")
                        .suggest("Giá tàu Hà Nội đi Huế", "Phụ phí lễ Tết"));
        add("surcharges", "trip",
                "phu phi|le tet|ngay le|tet|cuoi tuan|tang gia|cao diem|30/4|2/9|quoc khanh|tet duong lich|gia le",
                a -> ChatReply.of(byType(a,
                                "cao điểm lễ Tết **+" + TrainFareCalculator.HOLIDAY_SURCHARGE_PERCENT + "%**, thứ 7 – chủ nhật **+"
                                        + TrainFareCalculator.WEEKEND_SURCHARGE_PERCENT + "%**.",
                                "cao điểm lễ Tết **+" + BusFareCalculator.HOLIDAY_SURCHARGE_PERCENT + "%**, thứ 7 – chủ nhật **+"
                                        + BusFareCalculator.WEEKEND_SURCHARGE_PERCENT + "%**.")
                        + "\nCác dịp cao điểm: Tết Nguyên Đán (10 ngày trước đến 7 ngày sau mùng 1), 28/4 – 3/5, 31/8 – 3/9, "
                        + "31/12 – 1/1. Phụ phí chỉ áp một mức (lễ thì không cộng thêm cuối tuần).")
                        .suggest("Các ưu đãi", "Giá xe thay đổi thế nào?"));
        add("dynamic_price", "trip",
                "gia thay doi|gia dong|gia xe tang|sao gia khac|gia moi luc|lap day|con it ghe|gia khac nhau|"
                        + "luc nay gia|gia len|tang dan",
                a -> ChatReply.of("Giá vé **xe khách** thay đổi theo số ghế đã bán của chuyến: dưới "
                                + BusFareCalculator.OCCUPANCY_MID + "% giữ nguyên giá, từ " + BusFareCalculator.OCCUPANCY_MID
                                + "% tăng " + BusFareCalculator.OCCUPANCY_MID_PERCENT + "%, từ "
                                + BusFareCalculator.OCCUPANCY_HIGH + "% tăng " + BusFareCalculator.OCCUPANCY_HIGH_PERCENT
                                + "%. Giá chốt tại thời điểm bạn giữ chỗ, sau đó không đổi nữa.\n"
                                + "Vé **tàu** không tăng theo lấp đầy, chỉ phụ thuộc cự ly, hạng toa và ngày chạy.")
                        .suggest("Phụ phí lễ Tết"));
        add("door_pickup", "trip",
                "don tan noi|don tai nha|don o nha|trung chuyen|xe trung chuyen|don tan nha|don dia chi|don tan|tan noi",
                a -> ChatReply.of("Xe khách có dịch vụ **đón tận nơi** trong nội thành: chọn điểm đón *Đón tận nơi* và nhập địa "
                                + "chỉ, phí **" + vnd(BusFareCalculator.DOOR_PICKUP_FEE) + "/đơn**. Khoản này "
                                + "**không hoàn** khi hủy vé. Tàu hỏa không có dịch vụ này.")
                        .suggest("Điểm đón ở đâu?"));
        add("pickup_points", "trip",
                "diem don|diem tra|don o dau|tra o dau|ben xe nao|don khach o|diem len xe|xuong xe o dau|len xe o dau|"
                        + "xuong o dau|tra khach",
                a -> ChatReply.of("Mỗi chuyến xe có danh sách **điểm đón** và **điểm trả** riêng (bến xe, văn phòng nhà xe, "
                                + "điểm dọc đường). Bạn chọn ở bước nhập thông tin, vé điện tử sẽ ghi rõ. Với tàu, bạn lên ở "
                                + "ga đi và xuống ở ga đến ghi trên vé.\nGõ tuyến cụ thể, vd *xe Sài Gòn Đà Lạt*, mình tìm chuyến cho bạn xem.")
                        .suggest("Đón tận nơi bao nhiêu tiền?"));
        add("eticket", "trip",
                "ve dien tu|ma qr|qr|in ve|nhan ve|lay ve|ve giay|ve o dau|xem ve|tai ve|e ticket|eticket|gui ve|"
                        + "ve gui ve dau|can in",
                a -> ChatReply.of("Thanh toán xong, **vé điện tử** hiện ngay trong chi tiết đơn (mục Vé của tôi) kèm **mã QR**. "
                                + "Không cần in, bạn đưa QR trên điện thoại cho nhân viên soát vé là được.\n"
                                + "Mã QR có **chữ ký số** nên không làm giả được bằng cách sửa mã đơn; nếu điện thoại hết pin, "
                                + "nhân viên vẫn tra được theo mã đơn + giấy tờ.")
                        .link("Vé của tôi", "/don-hang").suggest("Ra ga trước bao lâu?"));
        add("boarding", "trip",
                "soat ve|len tau|co mat truoc|den ga truoc|ra ga|den som|bao lau truoc|check in|checkin|lam thu tuc|"
                        + "ra ben|den ben|truoc may tieng|di som",
                a -> ChatReply.of(byType(a,
                                "nên có mặt tại ga trước giờ chạy **30–45 phút**. Nhân viên soát vé từ "
                                        + train.checkInOpenHours() + " giờ trước giờ chạy bằng cách quét mã QR.",
                                "nên có mặt tại điểm đón trước **15–30 phút**; phụ xe quét QR khi bạn lên xe.")
                        + "\nMỗi vé chỉ soát được **một lần**, vé đã soát thì không hủy được nữa.")
                        .suggest("Lỡ tàu thì sao?"));
        add("schedule", "trip",
                "lich trinh|dung o dau|dung ga nao|di qua|tram dung|nghi o dau|ban do|hanh trinh|mat bao lau|"
                        + "thoi gian di|may tieng|bao nhieu km|quang duong|bao xa|di bao lau|dung nghi|an trua o dau",
                a -> ChatReply.of("Ở trang chuyến tàu/xe có mục **Hành trình** với bản đồ và danh sách điểm dừng, giờ đến dự kiến. "
                                + "Xe đường dài dừng nghỉ khoảng mỗi 3,5 giờ và có một bữa ăn ~30 phút.\n"
                                + "Bạn gõ tuyến cụ thể (vd *tàu Hà Nội đi Đà Nẵng mất bao lâu*) mình báo cự ly và thời gian.")
                        .suggest("Tàu Hà Nội đi Đà Nẵng mất bao lâu"));
        add("routes", "trip",
                "tuyen nao|nhung tuyen|di duoc dau|nhung ga nao|ga nao|tinh nao|di nhung dau|dia diem nao|tuyen duong|"
                        + "co nhung noi|cac tuyen|cac ga",
                a -> ChatReply.of("**Tàu hỏa** tuyến Bắc – Nam, các ga: " + String.join(", ", com.vietgo.train.TrainService.STATIONS)
                                + ".\n**Xe khách** các điểm: " + String.join(", ", com.vietgo.bus.BusService.CITIES)
                                + ".\nNơi chưa có ga tàu (Đà Lạt, Vũng Tàu, Sa Pa...) thì bạn đi xe khách nhé.")
                        .suggest("Tàu Hà Nội đi Huế ngày mai", "Xe Sài Gòn đi Vũng Tàu"));
        add("amenities", "trip",
                "wifi|dieu hoa|cho sac|o sac|sac dien thoai|usb|nha ve sinh|wc|tivi|man hinh|rem|massage|chan goi|tien ich|"
                        + "do an|an uong|suat an|nuoc uong|co phuc vu|mang do an|an trua",
                a -> ChatReply.of(byType(a,
                                "tiện ích theo hạng toa (đều có điều hòa): ngồi mềm có sạc USB, khoang 4 có Wi-Fi, "
                                        + "**khoang VIP 2 giường** có thêm màn hình, rèm riêng và **suất ăn nhẹ**. Bạn có thể mang đồ ăn lên tàu.",
                                "tùy loại xe: giường nằm có chăn gối, WC; cabin có rèm, màn hình, Wi-Fi; limousine có ghế "
                                        + "massage. Xe đường dài dừng ở trạm nghỉ để ăn uống.")
                        + "\nTiện ích cụ thể hiện ở từng chuyến trong kết quả tìm kiếm.")
                        .suggest("Các loại xe", "Loại toa nào phù hợp?"));
        add("compare", "trip",
                "nen di tau hay xe|tau hay xe|xe hay tau|so sanh|cai nao re|cai nao nhanh|nen di gi|di gi re|nen chon tau",
                a -> ChatReply.of("Tùy nhu cầu:\n"
                                + "• **Tàu**: êm, đi lại thoải mái, giường nằm rộng, giá ổn định, hợp đường dài và người lớn tuổi; "
                                + "chỉ đi các ga trên tuyến Bắc – Nam.\n"
                                + "• **Xe khách**: nhiều giờ chạy, có đón tận nơi, đến được nơi không có ga (Đà Lạt, Vũng Tàu, Sa Pa); "
                                + "giá thay đổi theo số ghế đã bán.\n"
                                + "Bạn cho mình tuyến và ngày, mình liệt kê cả hai để so sánh.")
                        .suggest("Hà Nội đi Đà Nẵng ngày mai"));
        add("unsupported", "trip",
                "may bay|ve may bay|tau thuy|tau cao toc|cano|pha|du thuyen|khach san|tour|thue xe|grab|taxi|"
                        + "xe tu lai|homestay|phong khach san",
                a -> ChatReply.of("VietGo hiện chỉ bán **vé tàu hỏa** và **vé xe khách** thôi bạn ạ. Vé máy bay, tàu thủy, "
                                + "khách sạn hay tour thì chưa có.")
                        .suggest("Tìm vé tàu", "Tìm vé xe khách"));
    }

    private void account() {
        add("register", "account", "dang ky|tao tai khoan|lap tai khoan|tai khoan moi|sign up|dang ki",
                a -> ChatReply.of("Bạn bấm **Đăng ký**, nhập họ tên, email, số điện thoại Việt Nam và mật khẩu (ít nhất 8 ký tự, "
                                + "có chữ hoa, chữ thường và chữ số). Mỗi email chỉ đăng ký được một tài khoản.")
                        .link("Đăng ký", "/dang-ky"));
        add("login", "account",
                "dang nhap|khong dang nhap duoc|sai mat khau|login|ghi nho dang nhap|dang xuat|bi khoa|tai khoan bi khoa",
                a -> ChatReply.of("Đăng nhập bằng **email** và mật khẩu; tick *Ghi nhớ đăng nhập* để không phải nhập lại trên máy "
                                + "của bạn. Nếu báo sai thông tin, kiểm tra lại bộ gõ (Caps Lock, tiếng Việt). Tài khoản bị "
                                + "quản trị viên khóa thì không đăng nhập được, bạn liên hệ hotline để được mở lại.")
                        .link("Đăng nhập", "/dang-nhap").suggest("Quên mật khẩu"));
        add("forgot_password", "account",
                "quen mat khau|lay lai mat khau|reset mat khau|khoi phuc mat khau|mat mat khau|quen pass|quen mk",
                a -> ChatReply.of("Hiện chưa có chức năng tự đặt lại mật khẩu qua email. Bạn gọi **1900 6868** hoặc email "
                                + "**hotro@vietgo.vn** từ chính địa chỉ đã đăng ký; bộ phận hỗ trợ xác minh số điện thoại rồi cấp lại "
                                + "mật khẩu tạm. Khi đã đăng nhập, bạn đổi mật khẩu trong mục **Tài khoản**.")
                        .suggest("Liên hệ hotline"));
        add("profile", "account",
                "doi mat khau|doi so dien thoai|doi email|cap nhat thong tin|sua thong tin|thong tin ca nhan|ho so|"
                        + "tai khoan cua toi|doi ten tai khoan",
                a -> ChatReply.of("Vào **Tài khoản** để sửa họ tên, số điện thoại và đổi mật khẩu (cần nhập mật khẩu cũ). "
                                + "Email là tên đăng nhập nên không đổi được.")
                        .link("Tài khoản", "/tai-khoan"));
        add("privacy", "account",
                "bao mat|thong tin ca nhan co|du lieu|lo thong tin|chia se thong tin|lo cccd|an toan thong tin|rieng tu",
                a -> ChatReply.of("Mật khẩu lưu dạng băm BCrypt, không ai đọc được kể cả quản trị viên. Số giấy tờ được che bớt "
                                + "trên vé, VietGo không lưu thông tin thẻ thanh toán. Trong khung chat này mình chỉ tra được đơn "
                                + "của chính tài khoản đang đăng nhập."));
    }

    private void support() {
        String channels = Arrays.stream(ConsultationChannel.values()).map(ConsultationChannel::getLabel)
                .collect(Collectors.joining(", "));
        add("consultation", "support",
                "tu van|dat lich|lich hen|goi lai cho toi|gap nhan vien|tu van vien|noi chuyen voi nguoi|nhan vien ho tro|"
                        + "can nguoi|gap nguoi|nguoi tu van|hen lich",
                a -> ChatReply.of("Bạn có thể **đặt lịch tư vấn** với nhân viên (" + channels + "):\n"
                                + "• Giờ làm việc 08:00 – 20:00, mỗi khung 30 phút, nghỉ trưa 12:00 – 13:00, **nghỉ Chủ nhật**.\n"
                                + "• Mỗi khung nhận tối đa " + ConsultationService.SLOT_CAPACITY + " lịch; đặt trước ít nhất "
                                + ConsultationService.MIN_LEAD_HOURS + " giờ, xa nhất " + ConsultationService.MAX_DAYS_AHEAD + " ngày.\n"
                                + "• Mỗi tài khoản tối đa " + ConsultationService.MAX_ACTIVE_PER_USER + " lịch đang chờ; hủy trước "
                                + ConsultationService.CANCEL_BEFORE_HOURS + " giờ.\n"
                                + "Muốn xem giờ trống, bạn gõ vd *\"lịch tư vấn trống ngày mai\"*.")
                        .link("Đặt lịch tư vấn", "/tu-van")
                        .suggest("Lịch tư vấn còn trống ngày mai", "Liên hệ hotline"));
        add("contact", "support",
                "lien he|hotline|so dien thoai|sdt|email|dia chi|van phong|zalo|fanpage|goi dien|tong dai|cham soc khach hang|cskh",
                a -> ChatReply.of("Liên hệ VietGo:\n• Hotline **1900 6868** (7:00 – 22:00 hằng ngày)\n"
                                + "• Email **hotro@vietgo.vn**\n• Văn phòng: 12 Nguyễn Văn Bảo, Gò Vấp, TP.HCM\n"
                                + "Gửi kèm mã đơn để được xử lý nhanh hơn.")
                        .suggest("Đặt lịch tư vấn"));
        add("hours", "support",
                "may gio|gio lam viec|mo cua|lam viec den|24/7|24 7|nghi le|ban ve dem|ban dem|chu nhat co lam",
                a -> ChatReply.of("Website và khung chat hoạt động **24/7**, bạn đặt vé lúc nào cũng được. Hotline trực "
                                + "7:00 – 22:00; lịch tư vấn với nhân viên từ 08:00 đến 20:00, thứ 2 – thứ 7."));
        add("insurance", "support", "bao hiem|tai nan|boi thuong",
                a -> ChatReply.of(byType(a,
                                "mỗi hành khách có **bảo hiểm " + vnd(TrainFareCalculator.INSURANCE_PER_PASSENGER) + "** cộng "
                                        + "sẵn trong đơn; khoản này không hoàn khi hủy vé.",
                                "nhà xe mua bảo hiểm hành khách theo quy định, đã nằm trong giá vé, VietGo không thu thêm."))
                        .suggest("Chính sách hoàn tiền"));
        add("complaint", "support",
                "khieu nai|phan nan|thai do|buc minh|khong hai long|gop y|danh gia|te qua|chan qua|lam an",
                a -> ChatReply.of("Mình rất tiếc vì trải nghiệm chưa tốt của bạn. Bạn gửi **mã đơn** và nội dung qua email "
                                + "**hotro@vietgo.vn** hoặc gọi **1900 6868**; hoặc đặt lịch tư vấn chủ đề *Hỗ trợ khác* để nhân "
                                + "viên gọi lại trực tiếp.")
                        .link("Đặt lịch tư vấn", "/tu-van"));
        add("lost_item", "support", "quen do|mat do|that lac|bo quen|roi do|de quen|mat vi|mat dien thoai tren",
                a -> ChatReply.of("Bạn gọi ngay **1900 6868** và cung cấp mã đơn, số ghế, mô tả đồ vật. Nhân viên sẽ liên hệ "
                                + "nhà xe/nhà ga của chuyến đó để tìm giúp bạn."));
        add("policy_page", "support", "chinh sach|dieu khoan|quy dinh|quy che",
                a -> ChatReply.of("Toàn bộ chính sách giá, hủy – hoàn tiền và quy định hành khách nằm ở trang **Chính sách**. "
                                + "Bạn hỏi cụ thể từng mục, mình trả lời ngắn gọn nhé.")
                        .link("Xem chính sách", "/chinh-sach")
                        .suggest("Chính sách hoàn tiền", "Ưu đãi", "Hành lý xe khách"));
    }

    private static final java.util.regex.Pattern HOURS =
            java.util.regex.Pattern.compile("(\\d{1,3}) ?(tieng|gio|h)(?: |$)");
    private static final java.util.regex.Pattern DAYS =
            java.util.regex.Pattern.compile("(\\d{1,2}) ngay");

    /** "Huy ve tau truoc 10 tieng" -> tinh luon muc phi ap dung cho khung gio do. */
    static String refundByHours(Ask a) {
        java.util.regex.Matcher m = HOURS.matcher(a.norm());
        Integer hours = null;
        if (m.find()) hours = Integer.parseInt(m.group(1));
        else {
            m = DAYS.matcher(a.norm());
            if (m.find() && TextNorm.containsPhrase(a.norm(), "truoc")) hours = Integer.parseInt(m.group(1)) * 24;
        }
        if (hours == null || !TextNorm.containsPhrase(a.norm(), "truoc")) return "";
        StringBuilder sb = new StringBuilder("Hủy trước giờ chạy **" + hours + " giờ**: ");
        if (a.type() != TicketType.BUS) {
            sb.append(a.type() == null ? "vé tàu " : "").append(hours >= TrainRefundPolicy.FULL_WINDOW_HOURS
                    ? "phí " + TrainRefundPolicy.FEE_EARLY_PERCENT + "%"
                    : hours >= TrainRefundPolicy.MIN_WINDOW_HOURS ? "phí " + TrainRefundPolicy.FEE_LATE_PERCENT + "%"
                    : "không được hủy");
        }
        if (a.type() == null) sb.append("; ");
        if (a.type() != TicketType.TRAIN) {
            sb.append(a.type() == null ? "vé xe " : "").append(hours >= BusRefundPolicy.FULL_WINDOW_HOURS
                    ? "phí " + BusRefundPolicy.FEE_EARLY_PERCENT + "%"
                    : hours >= BusRefundPolicy.MIN_WINDOW_HOURS ? "phí " + BusRefundPolicy.FEE_LATE_PERCENT + "%"
                    : "không được hủy");
        }
        return sb.append(".\n\n").toString();
    }

    private static String amen(List<Amenity> list) {
        return list.stream().map(Amenity::getLabel).collect(Collectors.joining(", "));
    }
}
