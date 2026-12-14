package com.vietgo.chatbot;

import com.vietgo.booking.BookingService;
import com.vietgo.bus.BusService;
import com.vietgo.common.Money;
import com.vietgo.common.NotFoundException;
import com.vietgo.common.RefundQuote;
import com.vietgo.consultation.ConsultationService;
import com.vietgo.consultation.SlotView;
import com.vietgo.domain.Booking;
import com.vietgo.domain.BookingStatus;
import com.vietgo.domain.BusTrip;
import com.vietgo.domain.TicketType;
import com.vietgo.domain.TrainCoachType;
import com.vietgo.domain.TrainTrip;
import com.vietgo.domain.User;
import com.vietgo.repository.BusTripRepository;
import com.vietgo.repository.TrainTripRepository;
import com.vietgo.route.Railway;
import com.vietgo.route.RoadNetwork;
import com.vietgo.train.TrainFareCalculator;
import com.vietgo.train.TrainService;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToLongFunction;

import static com.vietgo.chatbot.EntityExtractor.has;
import static com.vietgo.common.Fmt.vnd;

/**
 * Bo nao cua chatbot. Thu tu xu ly mot cau hoi:
 * <ol>
 *   <li>Co ma don (TH.../XK...) -> tra cuu don (chi chu don hoac nhan vien noi bo).</li>
 *   <li>"Ve cua toi" -> liet ke don cua tai khoan dang dang nhap.</li>
 *   <li>Hoi lich tu van con trong -> doc truc tiep tu ConsultationService.</li>
 *   <li>Co dia danh / dang hoi do thong tin chuyen -> tim chuyen that trong CSDL (slot filling: di, den, ngay).</li>
 *   <li>Con lai -> tra loi theo kho tri thuc (KnowledgeBase); khong hieu -> goi y + ghi log de bo sung.</li>
 * </ol>
 */
@Service
public class ChatbotService {

    static final int MAX_CARDS = 4;
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    /** Cac y dinh ma neu cau co dia danh thi nen tra loi bang du lieu chuyen thuc te. */
    private static final Set<String> ROUTE_INTENTS = Set.of("price_formula", "schedule", "compare", "routes",
            "hours", "greeting", "capabilities", "how_to_book", "sales_close", "train_classes", "bus_types",
            "pickup_points", "round_trip", "dynamic_price", "surcharges", "seat_taken", "lookup_howto");

    private final KnowledgeBase kb;
    private final TrainService trainService;
    private final BusService busService;
    private final TrainTripRepository trainRepo;
    private final BusTripRepository busRepo;
    private final TrainFareCalculator trainFare;
    private final BookingService bookingService;
    private final ConsultationService consultationService;

    public ChatbotService(KnowledgeBase kb, TrainService trainService, BusService busService,
                          TrainTripRepository trainRepo, BusTripRepository busRepo, TrainFareCalculator trainFare,
                          BookingService bookingService, ConsultationService consultationService) {
        this.kb = kb;
        this.trainService = trainService;
        this.busService = busService;
        this.trainRepo = trainRepo;
        this.busRepo = busRepo;
        this.trainFare = trainFare;
        this.bookingService = bookingService;
        this.consultationService = consultationService;
    }

    public ChatReply answer(String message, ChatContext ctx, User user, LocalDateTime now) {
        String raw = message == null ? "" : message.trim();
        String norm = TextNorm.normalize(raw);
        ctx.nextTurn();
        if (norm.isEmpty()) {
            return ChatReply.of("Bạn cần mình giúp gì? Ví dụ: *\"tàu Hà Nội đi Huế ngày mai\"*.").intent("empty")
                    .suggest("Tàu Hà Nội đi Huế ngày mai", "Chính sách hoàn tiền");
        }

        // 1. Ma don
        String code = EntityExtractor.bookingCode(raw);
        if (code != null) return remember(ctx, lookup(code, norm, user, now));

        // 2. Ve cua toi
        if (has(norm, "ve cua toi", "don cua toi", "ve da dat", "don da dat", "lich su dat", "ve cua minh",
                "don cua minh", "toi da dat", "cac don cua", "danh sach ve", "ve toi dat", "don hang cua toi")) {
            return remember(ctx, myBookings(user, now));
        }
        if (has(norm, "lam lai", "bat dau lai", "reset", "tim lai tu dau", "xoa lich su")) {
            ctx.resetSearch();
            return ChatReply.of("Ok, mình bắt đầu lại nhé. Bạn muốn đi từ đâu đến đâu?").intent("reset")
                    .suggest("Tàu Hà Nội đi Huế ngày mai", "Xe Sài Gòn đi Đà Lạt cuối tuần");
        }

        KnowledgeBase.Match match = kb.best(norm).orElse(null);
        String intentId = match == null ? null : match.intent().id();
        TicketType type = EntityExtractor.ticketType(norm);
        List<EntityExtractor.PlaceHit> hits = EntityExtractor.places(norm);
        LocalDate date = EntityExtractor.date(norm, now.toLocalDate());
        Integer pax = EntityExtractor.passengers(norm);

        if ("unsupported".equals(intentId)) return remember(ctx, kbAnswer(match, norm, type, user));

        // 3. Lich tu van con trong
        if ("consultation".equals(intentId) && (date != null
                || has(norm, "trong", "con cho", "khung gio", "con lich", "con slot", "gio nao"))) {
            return remember(ctx, consultSlots(date, now));
        }

        // 4. Tim chuyen / thong tin tuyen
        boolean routeIntent = match == null || ROUTE_INTENTS.contains(intentId) || match.score() < 8;
        boolean slotAnswer = ctx.isSearching() && ctx.getAwaiting() != null
                && (!hits.isEmpty() || date != null || type != null || pax != null);
        String order = orderOf(norm);
        boolean nextDay = ctx.getDate() != null && has(norm, "hom sau", "ngay hom sau", "ngay tiep theo", "ngay sau do");
        boolean followUp = ctx.hasRoute() && hits.isEmpty() && (order != null || nextDay
                || (match == null && (type != null || date != null || pax != null))
                || has(norm, "xem them", "chuyen khac", "con chuyen nao", "thi sao"));
        if ((!hits.isEmpty() && routeIntent) || slotAnswer || followUp) {
            if (nextDay) date = ctx.getDate().plusDays(1);
            if (!ctx.isSearching() && ctx.hasRoute() && hits.size() == 1
                    && !has(norm, "thi sao", "con", "nua", "the con", "doi sang", "chuyen sang", "neu", "con neu")) {
                // "Toi muon di Da Lat" sau mot lan tim xong: la yeu cau moi, khong ghep voi hanh trinh cu
                ctx.resetSearch();
            }
            return remember(ctx, routeFlow(ctx, hits, date, type, pax, order, intentId, now));
        }

        // 5. Kho tri thuc
        if (match != null) {
            if (type == null && ctx.getType() != null && ctx.getTurns() > 1) type = ctx.getType();
            return remember(ctx, kbAnswer(match, norm, type, user));
        }

        // 6. Khong hieu
        return ChatReply.of("Xin lỗi, câu này mình chưa hiểu rõ 😅 Bạn thử hỏi ngắn gọn hơn, ví dụ:\n"
                        + "• *\"Tàu Sài Gòn đi Nha Trang thứ 7\"*\n• *\"Hủy vé xe được hoàn bao nhiêu?\"*\n"
                        + "• *\"Trẻ em 8 tuổi đi tàu giảm bao nhiêu?\"*\n"
                        + "Hoặc gọi hotline **1900 6868** để gặp nhân viên.")
                .intent("fallback").unmatched()
                .suggest("Tìm vé tàu", "Chính sách hoàn tiền", "Ưu đãi", "Đặt lịch tư vấn");
    }

    private static ChatReply remember(ChatContext ctx, ChatReply r) {
        ctx.setLastIntent(r.getIntent());
        return r;
    }

    private ChatReply kbAnswer(KnowledgeBase.Match m, String norm, TicketType type, User user) {
        return m.intent().answer().apply(new KnowledgeBase.Ask(norm, type, user != null));
    }

    // =========================================================================== TRA CUU DON

    ChatReply lookup(String code, String norm, User user, LocalDateTime now) {
        if (user == null) {
            return ChatReply.of("Để bảo vệ thông tin hành khách, bạn cần **đăng nhập** mới tra được đơn **" + code + "**.")
                    .intent("lookup").link("Đăng nhập", "/dang-nhap");
        }
        Booking b;
        try {
            b = bookingService.getForUser(code, user);
        } catch (NotFoundException e) {
            return ChatReply.of("Mình không tìm thấy đơn **" + code + "** trong tài khoản của bạn. Bạn kiểm tra lại mã "
                            + "(9 ký tự, bắt đầu bằng TH hoặc XK) hoặc xem trong mục Vé của tôi nhé.")
                    .intent("lookup").link("Vé của tôi", "/don-hang");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Đơn **").append(b.getCode()).append("** (").append(b.isTrain() ? "vé tàu" : "vé xe khách").append("): ")
                .append(b.getOrigin()).append(" → ").append(b.getDestination()).append(", khởi hành **")
                .append(b.getDepartureTime().format(HM)).append(" ngày ").append(b.getDepartureTime().format(DMY))
                .append("**, ").append(b.getPassengerCount()).append(" hành khách, tổng ").append(vnd(b.getTotalAmount()))
                .append(".\nTrạng thái: **").append(b.getStatus().getLabel()).append("**");
        ChatReply r;
        switch (b.getStatus()) {
            case HELD -> {
                long mins = Math.max(0, java.time.Duration.between(now, b.getHoldExpiresAt()).toMinutes());
                sb.append(", còn khoảng ").append(mins).append(" phút để thanh toán. Hủy đơn đang giữ chỗ không mất phí.");
                r = ChatReply.of(sb.toString()).link("Thanh toán ngay", "/don-hang/" + b.getCode());
            }
            case PAID -> {
                if (b.isCheckedIn()) {
                    sb.append(", đã soát vé lúc ").append(b.getCheckedInAt().format(HM)).append(" ")
                            .append(b.getCheckedInAt().format(DM)).append(".");
                } else {
                    RefundQuote q = bookingService.refundQuote(b, now);
                    if (q.isAllowed()) {
                        sb.append(".\nNếu hủy bây giờ: phí **").append(q.getFeePercent()).append("%** (")
                                .append(vnd(q.getCancelFee())).append(")");
                        if (q.getNonRefundable() > 0) {
                            sb.append(", khoản không hoàn ").append(vnd(q.getNonRefundable()));
                        }
                        sb.append(", bạn được hoàn **").append(vnd(q.getRefundAmount())).append("**.");
                    } else {
                        sb.append(".\n").append(q.getMessage());
                    }
                }
                r = ChatReply.of(sb.toString());
            }
            case CANCELLED -> {
                sb.append(b.getRefundAmount() > 0 ? ", đã hoàn " + vnd(b.getRefundAmount()) : "")
                        .append(b.getCancelReason() != null ? ". Lý do: " + b.getCancelReason() : "").append(".");
                r = ChatReply.of(sb.toString());
            }
            default -> {
                sb.append(". Đơn không bị trừ tiền; bạn có thể đặt lại chuyến khác.");
                r = ChatReply.of(sb.toString());
            }
        }
        return r.intent("lookup").link("Xem chi tiết đơn", "/don-hang/" + b.getCode())
                .suggest("Vé của tôi", "Chính sách hoàn tiền");
    }

    ChatReply myBookings(User user, LocalDateTime now) {
        if (user == null) {
            return ChatReply.of("Bạn **đăng nhập** để mình xem các đơn của bạn nhé.").intent("my_bookings")
                    .link("Đăng nhập", "/dang-nhap");
        }
        List<Booking> list = bookingService.listForUser(user);
        if (list.isEmpty()) {
            return ChatReply.of("Tài khoản của bạn chưa có đơn nào. Bạn muốn đi đâu, mình tìm chuyến cho?")
                    .intent("my_bookings").suggest("Tàu Hà Nội đi Huế ngày mai", "Xe Sài Gòn đi Đà Lạt");
        }
        long upcoming = list.stream().filter(b -> b.getStatus() == BookingStatus.PAID
                && b.getDepartureTime().isAfter(now)).count();
        long held = list.stream().filter(b -> b.getStatus() == BookingStatus.HELD).count();
        ChatReply r = ChatReply.of("Bạn có **" + list.size() + " đơn**, trong đó " + upcoming + " vé sắp đi"
                + (held > 0 ? " và " + held + " đơn đang chờ thanh toán" : "") + ". Mấy đơn gần nhất:").intent("my_bookings");
        list.stream().limit(MAX_CARDS).forEach(b -> r.card(new ChatReply.Card(
                b.getCode() + " · " + b.getOrigin() + " → " + b.getDestination(),
                b.getVehicleName() + " · " + b.getDepartureTime().format(HM) + " " + b.getDepartureTime().format(DMY),
                b.getPassengerCount() + " khách · " + vnd(b.getTotalAmount()),
                b.getStatus().getLabel(), "/don-hang/" + b.getCode())));
        return r.link("Xem tất cả", "/don-hang");
    }

    // =========================================================================== LICH TU VAN

    ChatReply consultSlots(LocalDate date, LocalDateTime now) {
        LocalDate d = date;
        if (d == null) {
            d = now.toLocalDate().plusDays(1);
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.plusDays(1);
        }
        if (d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return ChatReply.of("Ngày " + d.format(DMY) + " là **Chủ nhật**, bộ phận tư vấn nghỉ. Bạn chọn ngày khác nhé.")
                    .intent("consult_slots").suggest("Lịch tư vấn thứ 2", "Lịch tư vấn ngày mai");
        }
        List<SlotView> slots = consultationService.availability(d, now);
        List<String> free = slots.stream().filter(SlotView::isAvailable)
                .map(s -> s.getTime() + " (còn " + s.getRemaining() + ")").toList();
        if (free.isEmpty()) {
            String reason = slots.stream().map(SlotView::getReason).filter(x -> x != null && !x.isBlank())
                    .findFirst().orElse("đã kín lịch");
            return ChatReply.of("Ngày " + d.format(DMY) + " không còn khung giờ trống (" + reason.toLowerCase()
                            + "). Bạn thử ngày khác nhé.")
                    .intent("consult_slots").suggest("Lịch tư vấn thứ 2 tuần sau");
        }
        String shown = String.join(", ", free.subList(0, Math.min(free.size(), 10)));
        return ChatReply.of("Ngày **" + weekday(d) + " " + d.format(DMY) + "** còn " + free.size() + " khung giờ trống: "
                        + shown + (free.size() > 10 ? "..." : "") + ".\nBạn bấm *Đặt lịch tư vấn*, chọn ngày và giờ là xong.")
                .intent("consult_slots").link("Đặt lịch tư vấn", "/tu-van");
    }

    // =========================================================================== TIM CHUYEN

    ChatReply routeFlow(ChatContext ctx, List<EntityExtractor.PlaceHit> hits, LocalDate date, TicketType type,
                        Integer pax, String order, String intentId, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        ctx.setSearching(true);
        if (hits.size() >= 2 && date == null) ctx.setDate(null); // hanh trinh moi: khong dung lai ngay cu
        applyPlaces(ctx, hits);
        if (type != null) ctx.setType(type);
        if (pax != null) ctx.setPassengers(pax);
        if (order != null) ctx.setOrder(order);
        if (date != null) {
            if (date.isBefore(today)) {
                ctx.setAwaiting("date");
                return ChatReply.of("Ngày " + date.format(DMY) + " đã qua rồi bạn ơi. Bạn muốn đi ngày nào?")
                        .intent("search").suggest("Hôm nay", "Ngày mai", "Cuối tuần này");
            }
            ctx.setDate(date);
        }
        String early = vehicleNote(ctx);
        if (ctx.getFrom() != null && ctx.getFrom().equals(ctx.getTo())) {
            ctx.setTo(null);
            ctx.setAwaiting("to");
            return ChatReply.of("Điểm đi và điểm đến đang trùng nhau (" + ctx.getFrom().name() + "). Bạn muốn đến đâu?")
                    .intent("search").suggest(popular(ctx.getFrom()));
        }
        if (ctx.getFrom() == null) {
            ctx.setAwaiting("from");
            String to = ctx.getTo() != null ? " để đến **" + ctx.getTo().name() + "**" : "";
            return ChatReply.of(early + "Bạn khởi hành từ đâu" + to + "?").intent("search").suggest(popular(ctx.getTo()));
        }
        if (ctx.getTo() == null) {
            ctx.setAwaiting("to");
            return ChatReply.of(early + "Từ **" + ctx.getFrom().name() + "** bạn muốn đi đâu?").intent("search")
                    .suggest(popular(ctx.getFrom()));
        }

        boolean infoOnly = intentId != null && Set.of("price_formula", "schedule", "compare").contains(intentId);
        if (ctx.getDate() == null && !infoOnly) {
            ctx.setAwaiting("date");
            return ChatReply.of(early + "Bạn đi **" + ctx.getFrom().name() + " → " + ctx.getTo().name() + "** vào ngày nào?")
                    .intent("search").suggest("Hôm nay", "Ngày mai", "Cuối tuần này", "Thứ 2 tuần sau");
        }
        ctx.setAwaiting(null);
        ctx.setSearching(false);

        // Xac dinh loai ve co the di
        Place from = ctx.getFrom(), to = ctx.getTo();
        boolean trainOk = from.hasTrain() && to.hasTrain();
        boolean busOk = from.hasBus() && to.hasBus();
        StringBuilder note = new StringBuilder(early);
        Set<TicketType> modes = EnumSet.noneOf(TicketType.class);
        TicketType want = ctx.getType();
        if (want == TicketType.TRAIN && !trainOk) {
            note.append(noStation(from, to)).append(busOk ? " Mình tìm **xe khách** cho bạn nhé.\n" : "\n");
            if (busOk) modes.add(TicketType.BUS);
        } else if (want == TicketType.BUS && !busOk) {
            note.append("Tuyến này hiện chưa có xe khách trên VietGo.")
                    .append(trainOk ? " Mình tìm **tàu** cho bạn nhé.\n" : "\n");
            if (trainOk) modes.add(TicketType.TRAIN);
        } else if (want != null) {
            modes.add(want);
        } else {
            if (trainOk) modes.add(TicketType.TRAIN);
            if (busOk) modes.add(TicketType.BUS);
        }
        if (modes.isEmpty()) {
            return ChatReply.of(note + "Hiện VietGo chưa có tàu hay xe cho tuyến **" + from.name() + " → " + to.name()
                            + "**.").intent("search").suggest("Các tuyến đang có");
        }

        if (infoOnly && ctx.getDate() == null) {
            return routeInfo(ctx, modes, note.toString(), intentId, now);
        }
        return searchTrips(ctx, modes, note.toString(), now);
    }

    /**
     * Khach hoi tau toi noi khong co ga (Da Lat...) hoac xe toi noi chi co ga tau trong he thong:
     * bao ngay va chuyen sang loai ve con lai, khong de khach tra loi het cau hoi roi moi biet.
     */
    private String vehicleNote(ChatContext ctx) {
        Place from = ctx.getFrom(), to = ctx.getTo();
        if (ctx.getType() == TicketType.TRAIN) {
            Place bad = from != null && !from.hasTrain() ? from : to != null && !to.hasTrain() ? to : null;
            if (bad != null) {
                ctx.setType(TicketType.BUS);
                return "**" + bad.name() + "** không nằm trên tuyến đường sắt Bắc – Nam nên không có tàu, "
                        + "mình chuyển sang tìm **xe khách** nhé.\n";
            }
        } else if (ctx.getType() == TicketType.BUS) {
            Place bad = from != null && !from.hasBus() ? from : to != null && !to.hasBus() ? to : null;
            if (bad != null) {
                ctx.setType(TicketType.TRAIN);
                return "VietGo chưa có xe khách đi/đến **" + bad.name() + "**, mình chuyển sang tìm **tàu** nhé.\n";
            }
        }
        return "";
    }

    private void applyPlaces(ChatContext ctx, List<EntityExtractor.PlaceHit> hits) {
        if (hits.isEmpty()) return;
        Place f = null, t = null;
        List<Place> free = new ArrayList<>();
        for (EntityExtractor.PlaceHit h : hits) {
            if ("from".equals(h.role()) && f == null) f = h.place();
            else if ("to".equals(h.role()) && t == null) t = h.place();
            else free.add(h.place());
        }
        boolean newRoute = hits.size() >= 2 || f != null && t != null;
        if (newRoute) {
            // cau moi neu du ca hai dau: bo ngay cu neu khach khong nhac lai
            ctx.setFrom(null);
            ctx.setTo(null);
        }
        if (f != null) ctx.setFrom(f);
        if (t != null) ctx.setTo(t);
        for (Place p : free) {
            if ("from".equals(ctx.getAwaiting()) && f == null && ctx.getFrom() == null) ctx.setFrom(p);
            else if ("to".equals(ctx.getAwaiting()) && t == null && ctx.getTo() == null) ctx.setTo(p);
            else if (ctx.getFrom() == null && f == null) ctx.setFrom(p);
            else if (ctx.getTo() == null && t == null) ctx.setTo(p);
            else if (t == null) ctx.setTo(p); // da co du hai dau: dia danh moi duoc hieu la diem den moi
        }
    }

    private String noStation(Place from, Place to) {
        Place missing = !from.hasTrain() ? from : to;
        return "**" + missing.name() + "** không nằm trên tuyến đường sắt Bắc – Nam nên không có tàu.";
    }

    ChatReply searchTrips(ChatContext ctx, Set<TicketType> modes, String note, LocalDateTime now) {
        Place from = ctx.getFrom(), to = ctx.getTo();
        LocalDate d = ctx.getDate();
        int pax = ctx.getPassengers() == null ? 1 : ctx.getPassengers();
        StringBuilder text = new StringBuilder(note);
        List<ChatReply.Card> cards = new ArrayList<>();
        List<ChatReply.Link> links = new ArrayList<>();
        int perMode = modes.size() > 1 ? 3 : MAX_CARDS;
        boolean any = false;

        if (modes.contains(TicketType.TRAIN)) {
            List<TrainTrip> trips = filterTrain(trainService.search(from.trainStation(), to.trainStation(), d), ctx, pax);
            LocalDate shownDate = d;
            if (trips.isEmpty()) {
                TrainTrip next = trainRepo.search(from.trainStation(), to.trainStation(), d.plusDays(1).atStartOfDay(),
                        d.plusDays(15).atStartOfDay()).stream().findFirst().orElse(null);
                if (next != null) {
                    shownDate = next.getDepartureTime().toLocalDate();
                    trips = filterTrain(trainService.search(from.trainStation(), to.trainStation(), shownDate), ctx, pax);
                }
            }
            if (trips.isEmpty()) {
                text.append("**Tàu:** ").append(noTrainTrips(from, to, d)).append("\n");
            } else {
                any = true;
                long min = trips.stream().mapToLong(trainService::minPrice).min().orElse(0);
                text.append("**Tàu").append(shownDate.equals(d) ? "" : " (ngày " + d.format(DM)
                                + " không còn chuyến, gần nhất là " + weekday(shownDate) + " " + shownDate.format(DM) + ")")
                        .append(":** ").append(trips.size()).append(" chuyến ").append(weekday(shownDate)).append(" ")
                        .append(shownDate.format(DM)).append(", giá từ **").append(vnd(min)).append("**")
                        .append(pax > 1 ? ", đủ chỗ cho " + pax + " người" : "").append(".\n");
                trips.stream().limit(perMode).forEach(t -> cards.add(trainCard(t)));
                links.add(new ChatReply.Link("Xem tất cả chuyến tàu", "/tau-hoa?from=" + enc(from.trainStation())
                        + "&to=" + enc(to.trainStation()) + "&date=" + shownDate.format(ISO)));
            }
        }
        if (modes.contains(TicketType.BUS)) {
            List<BusTrip> trips = filterBus(busService.search(from.busCity(), to.busCity(), d, null), ctx, pax);
            LocalDate shownDate = d;
            if (trips.isEmpty()) {
                BusTrip next = busRepo.search(from.busCity(), to.busCity(), d.plusDays(1).atStartOfDay(),
                        d.plusDays(15).atStartOfDay(), null).stream().findFirst().orElse(null);
                if (next != null) {
                    shownDate = next.getDepartureTime().toLocalDate();
                    trips = filterBus(busService.search(from.busCity(), to.busCity(), shownDate, null), ctx, pax);
                }
            }
            if (trips.isEmpty()) {
                text.append("**Xe khách:** chưa có chuyến ").append(from.name()).append(" → ").append(to.name())
                        .append(" mở bán trong 2 tuần tới.\n");
            } else {
                any = true;
                long min = trips.stream().mapToLong(busService::currentMinPrice).min().orElse(0);
                text.append("**Xe khách").append(shownDate.equals(d) ? "" : " (ngày " + d.format(DM)
                                + " không còn chuyến, gần nhất là " + weekday(shownDate) + " " + shownDate.format(DM) + ")")
                        .append(":** ").append(trips.size()).append(" chuyến ").append(weekday(shownDate)).append(" ")
                        .append(shownDate.format(DM)).append(", giá từ **").append(vnd(min)).append("**")
                        .append(pax > 1 ? ", đủ chỗ cho " + pax + " người" : "").append(".\n");
                trips.stream().limit(perMode).forEach(t -> cards.add(busCard(t)));
                links.add(new ChatReply.Link("Xem tất cả chuyến xe", "/xe-khach?from=" + enc(from.busCity())
                        + "&to=" + enc(to.busCity()) + "&date=" + shownDate.format(ISO)));
            }
        }
        if (any) text.append("Bấm vào chuyến để chọn chỗ. Giá trên là giá thấp nhất cho người lớn, đã gồm phụ phí ngày chạy.");
        ChatReply r = ChatReply.of(text.toString().trim()).intent("search");
        cards.forEach(r::card);
        links.forEach(l -> r.link(l.label(), l.url()));
        if (any) {
            r.suggest("Rẻ nhất", "Sớm nhất", "Ngày hôm sau");
            if (modes.size() == 1) {
                boolean otherOk = modes.contains(TicketType.TRAIN) ? from.hasBus() && to.hasBus()
                        : from.hasTrain() && to.hasTrain();
                if (otherOk) r.suggest(modes.contains(TicketType.TRAIN) ? "Xe khách thì sao?" : "Tàu thì sao?");
            }
            r.suggest("Chính sách hoàn tiền");
        } else {
            r.suggest("Ngày hôm sau", "Các tuyến đang có");
        }
        return r;
    }

    private String noTrainTrips(Place from, Place to, LocalDate d) {
        String a = from.trainStation(), b = to.trainStation();
        boolean sold = !trainRepo.search(a, b, LocalDateTime.now(), LocalDateTime.now().plusDays(60)).isEmpty();
        if (sold) return "chưa có chuyến " + a + " → " + b + " trong 2 tuần kể từ " + d.format(DM) + ".";
        List<String> dests = trainRepo.findActiveRoutePairs(LocalDateTime.now()).stream()
                .filter(r -> a.equals(r[0])).map(r -> (String) r[1]).distinct().toList();
        return "VietGo đang bán vé tàu theo ga đầu – ga cuối của từng đoàn tàu nên chặng " + a + " → " + b
                + " chưa bán lẻ." + (dests.isEmpty() ? "" : " Từ " + a + " hiện có tàu đi: " + String.join(", ", dests) + ".");
    }

    private List<TrainTrip> filterTrain(List<TrainTrip> list, ChatContext ctx, int pax) {
        List<TrainTrip> res = new ArrayList<>(list.stream()
                .filter(t -> trainService.availableSeats(t) >= pax)
                .filter(t -> matchesTime(t.getDepartureTime(), ctx.getOrder())).toList());
        sort(res, ctx.getOrder(), trainService::minPrice, t -> t.getDepartureTime().toLocalTime().toSecondOfDay());
        return res;
    }

    private List<BusTrip> filterBus(List<BusTrip> list, ChatContext ctx, int pax) {
        List<BusTrip> res = new ArrayList<>(list.stream()
                .filter(t -> busService.availableSeats(t) >= pax)
                .filter(t -> matchesTime(t.getDepartureTime(), ctx.getOrder())).toList());
        sort(res, ctx.getOrder(), busService::currentMinPrice, t -> t.getDepartureTime().toLocalTime().toSecondOfDay());
        return res;
    }

    private static <T> void sort(List<T> list, String order, ToLongFunction<T> price, ToLongFunction<T> time) {
        if ("price".equals(order)) list.sort(Comparator.comparingLong(price));
        else if ("late".equals(order)) list.sort(Comparator.comparingLong(time).reversed());
        else list.sort(Comparator.comparingLong(time));
    }

    private static boolean matchesTime(LocalDateTime t, String order) {
        if (order == null) return true;
        int h = t.getHour();
        return switch (order) {
            case "morning" -> h < 12;
            case "afternoon" -> h >= 12 && h < 18;
            case "evening" -> h >= 18;
            default -> true;
        };
    }

    static String orderOf(String norm) {
        if (has(norm, "re nhat", "gia re", "re hon", "tiet kiem")) return "price";
        if (has(norm, "som nhat", "chuyen som", "dau tien", "sang som")) return "early";
        if (has(norm, "muon nhat", "cuoi cung", "chuyen cuoi", "tre nhat")) return "late";
        if (has(norm, "buoi sang", "sang mai", "di sang")) return "morning";
        if (has(norm, "buoi chieu", "chieu mai", "di chieu")) return "afternoon";
        if (has(norm, "buoi toi", "toi nay", "toi mai", "ban dem", "di dem", "chuyen dem", "tau dem", "xe dem")) {
            return "evening";
        }
        return null;
    }

    private ChatReply.Card trainCard(TrainTrip t) {
        String nextDay = t.getArrivalTime().toLocalDate().isAfter(t.getDepartureTime().toLocalDate())
                ? " (+" + (t.getArrivalTime().toLocalDate().toEpochDay() - t.getDepartureTime().toLocalDate().toEpochDay())
                + " ngày)" : "";
        return new ChatReply.Card("Tàu " + t.getTrainCode() + " · " + t.getDepartureTime().format(HM) + " → "
                + t.getArrivalTime().format(HM) + nextDay,
                t.getOriginStation() + " → " + t.getDestinationStation() + " · " + t.getDurationText(),
                "Từ " + vnd(trainService.minPrice(t)) + " · còn " + trainService.availableSeats(t) + " chỗ",
                weekday(t.getDepartureTime().toLocalDate()) + " " + t.getDepartureTime().format(DM),
                "/tau-hoa/chuyen/" + t.getId());
    }

    private ChatReply.Card busCard(BusTrip t) {
        return new ChatReply.Card(t.getOperatorName() + " · " + t.getDepartureTime().format(HM) + " → "
                + t.getArrivalTime().format(HM),
                t.getBusType().getLabel() + " · " + t.getDurationText(),
                "Từ " + vnd(busService.currentMinPrice(t)) + " · còn " + busService.availableSeats(t) + " chỗ",
                weekday(t.getDepartureTime().toLocalDate()) + " " + t.getDepartureTime().format(DM),
                "/xe-khach/chuyen/" + t.getId());
    }

    /** Hoi gia / thoi gian / so sanh khi chua co ngay: dua thong tin tuyen + chuyen gan nhat. */
    ChatReply routeInfo(ChatContext ctx, Set<TicketType> modes, String note, String intentId, LocalDateTime now) {
        Place from = ctx.getFrom(), to = ctx.getTo();
        StringBuilder sb = new StringBuilder(note);
        ChatReply r;
        List<ChatReply.Card> cards = new ArrayList<>();
        if (modes.contains(TicketType.TRAIN)) {
            int km = Railway.distanceKm(from.trainStation(), to.trainStation());
            List<TrainTrip> trips = trainRepo.search(from.trainStation(), to.trainStation(), now, now.plusDays(14));
            sb.append("**Tàu ").append(from.trainStation()).append(" → ").append(to.trainStation()).append("**");
            if (km > 0) {
                long base = trainFare.distanceFare(km);
                sb.append(": cự ly khoảng **").append(com.vietgo.common.Fmt.num(km)).append(" km**");
                if (!trips.isEmpty()) sb.append(", chạy khoảng ").append(trips.get(0).getDurationText());
                sb.append(".\nGiá tham khảo người lớn (ngày thường): ngồi cứng ~")
                        .append(vnd(Money.roundThousand(base * TrainCoachType.HARD_SEAT.getClassFactor())))
                        .append(", ngồi mềm ~").append(vnd(Money.roundThousand(base * TrainCoachType.SOFT_SEAT.getClassFactor())))
                        .append(", khoang 6 ~").append(vnd(Money.roundThousand(base * TrainCoachType.SLEEPER_6.getClassFactor())))
                        .append(", khoang 4 ~").append(vnd(Money.roundThousand(base * TrainCoachType.SLEEPER_4.getClassFactor())))
                        .append(", VIP ~").append(vnd(Money.roundThousand(base * TrainCoachType.VIP_2.getClassFactor())))
                        .append(".");
            }
            if (trips.isEmpty()) sb.append(" ").append(noTrainTrips(from, to, now.toLocalDate()));
            trips.stream().limit(2).forEach(t -> cards.add(trainCard(t)));
            sb.append("\n");
        }
        if (modes.contains(TicketType.BUS)) {
            List<BusTrip> trips = busRepo.search(from.busCity(), to.busCity(), now, now.plusDays(14), null);
            int km = roadKm(from.busCity(), to.busCity());
            sb.append("**Xe khách ").append(from.name()).append(" → ").append(to.name()).append("**");
            if (km > 0) sb.append(": đường bộ khoảng **").append(com.vietgo.common.Fmt.num(km)).append(" km**");
            if (trips.isEmpty()) {
                sb.append(", chưa có chuyến mở bán trong 2 tuần tới.");
            } else {
                long min = trips.stream().mapToLong(busService::currentMinPrice).min().orElse(0);
                long max = trips.stream().mapToLong(busService::currentMinPrice).max().orElse(0);
                sb.append(", chạy khoảng ").append(trips.get(0).getDurationText()).append(", giá hiện tại từ **")
                        .append(vnd(min)).append("**").append(max > min ? " đến " + vnd(max) : "")
                        .append(" tùy loại xe.");
                trips.stream().limit(2).forEach(t -> cards.add(busCard(t)));
            }
        }
        sb.append("\nBạn cho mình ngày đi để xem chuyến cụ thể nhé.");
        ctx.setAwaiting("date");
        ctx.setSearching(true);
        r = ChatReply.of(sb.toString().trim()).intent(intentId == null ? "route_info" : intentId + "_route");
        cards.forEach(r::card);
        return r.suggest("Ngày mai", "Cuối tuần này", "Giá vé tàu tính thế nào?");
    }

    private static int roadKm(String a, String b) {
        if (!RoadNetwork.contains(a) || !RoadNetwork.contains(b)) return -1;
        List<RoadNetwork.Node> path = RoadNetwork.shortestPath(a, b);
        int km = 0;
        for (int i = 1; i < path.size(); i++) km += RoadNetwork.edgeKm(path.get(i - 1), path.get(i));
        return km;
    }

    private static String[] popular(Place except) {
        Set<String> s = new LinkedHashSet<>(List.of("Hà Nội", "Đà Nẵng", "TP. Hồ Chí Minh", "Huế", "Nha Trang", "Đà Lạt"));
        if (except != null) s.remove(except.name());
        return s.stream().limit(5).toArray(String[]::new);
    }

    static String weekday(LocalDate d) {
        return switch (d.getDayOfWeek()) {
            case MONDAY -> "T2";
            case TUESDAY -> "T3";
            case WEDNESDAY -> "T4";
            case THURSDAY -> "T5";
            case FRIDAY -> "T6";
            case SATURDAY -> "T7";
            case SUNDAY -> "CN";
        };
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
