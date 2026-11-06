package com.vietgo.train;

import com.vietgo.auth.CurrentUser;
import com.vietgo.booking.BookingService;
import com.vietgo.common.BusinessException;
import com.vietgo.common.FareQuote;
import com.vietgo.common.RoundTripRules;
import com.vietgo.domain.Booking;
import com.vietgo.domain.TrainCoachType;
import com.vietgo.domain.TrainPassengerType;
import com.vietgo.domain.TrainTrip;
import com.vietgo.domain.User;
import com.vietgo.repository.TrainTripRepository;
import com.vietgo.route.RoutePlan;
import com.vietgo.route.RoutePlanner;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * QUY TRINH DAT VE TAU HOA (4 buoc):
 *  1. Tim chuyen tau theo ga di - ga den - ngay di.
 *  2. Chon toa va cho tren so do (co nut goi y cho lien nhau), toi da 6 cho.
 *  3. Nhap thong tin tung hanh khach (doi tuong, ngay sinh, CCCD, the HS-SV) va nguoi lien he.
 *  4. Xem bang tinh gia chi tiet -> Giu cho 15 phut -> Thanh toan (tai trang don hang).
 *
 * VE KHU HOI (?ve=yyyy-MM-dd): lam buoc 1-3 cho chieu di, he thong chuyen sang tim chuyen ve
 * (?chieu=ve), lam buoc 1-3 cho chieu ve (hanh khach dien san), roi xac nhan + giu cho ca hai chieu.
 */
@Controller
@RequestMapping("/tau-hoa")
public class TrainController {

    /** Gia tri tham so ?chieu= cho buoc chon chuyen ve. */
    static final String RETURN_LEG = "ve";

    private final TrainService trainService;
    private final TrainTripRepository tripRepo;
    private final TrainBookingValidator validator;
    private final BookingService bookingService;
    private final CurrentUser currentUser;
    private final RoutePlanner routePlanner;

    public TrainController(TrainService trainService, TrainTripRepository tripRepo, TrainBookingValidator validator,
                           BookingService bookingService, CurrentUser currentUser, RoutePlanner routePlanner) {
        this.trainService = trainService;
        this.tripRepo = tripRepo;
        this.validator = validator;
        this.bookingService = bookingService;
        this.currentUser = currentUser;
        this.routePlanner = routePlanner;
    }

    // ---------------- Buoc 1: tim chuyen ----------------

    @GetMapping
    public String search(@RequestParam(required = false) String from,
                         @RequestParam(required = false) String to,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                         @RequestParam(name = "chieu", required = false) String leg,
                         HttpSession session, Model model, RedirectAttributes ra) {
        LocalDate today = LocalDate.now();

        // Buoc chon chuyen ve: can co chieu di da hoan tat trong session
        boolean returnStage = RETURN_LEG.equals(leg);
        TrainBookingDraft outDraft = null;
        TrainTrip outTrip = null;
        if (returnStage) {
            outDraft = outboundOf(session);
            if (outDraft == null) return noDraft(ra);
            outTrip = trainService.getTrip(outDraft.getTripId());
            returnDate = outDraft.getReturnDate();
        }

        model.addAttribute("stations", TrainService.STATIONS);
        model.addAttribute("today", today);
        model.addAttribute("maxDate", today.plusDays(60));
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("date", date == null ? today.plusDays(1) : date);
        fillRoundTripModel(model, returnStage, returnDate, outDraft, outTrip);

        boolean searched = from != null && to != null && date != null;
        model.addAttribute("searched", searched);
        if (!searched) {
            return "train/search";
        }
        if (from.equals(to)) {
            model.addAttribute("searchError", "Ga đi và ga đến phải khác nhau.");
            return "train/search";
        }
        if (date.isBefore(today)) {
            model.addAttribute("searchError", "Ngày đi không được trước hôm nay.");
            return "train/search";
        }
        if (!returnStage && returnDate != null) {
            try {
                RoundTripRules.checkReturnDate(date, returnDate);
            } catch (BusinessException e) {
                model.addAttribute("searchError", e.getMessage());
                return "train/search";
            }
        }

        List<TrainTrip> trips = trainService.search(from, to, date);
        Map<Long, Long> available = new HashMap<>();
        Map<Long, Long> minPrice = new HashMap<>();
        Map<Long, Boolean> closed = new HashMap<>();
        Map<Long, Boolean> tooEarly = new HashMap<>();
        Map<Long, List<ClassOption>> classes = new HashMap<>();
        Map<Long, RoutePlan> plans = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        for (TrainTrip t : trips) {
            Set<String> taken = trainService.takenSeats(t.getId());
            List<ClassOption> options = trainService.classOptions(t, taken);
            available.put(t.getId(), (long) t.getCapacity() - taken.size());
            minPrice.put(t.getId(), options.stream().filter(o -> !o.isSoldOut()).mapToLong(ClassOption::getMinPrice)
                    .min().orElse(trainService.minPrice(t)));
            closed.put(t.getId(), now.isAfter(t.getDepartureTime().minusMinutes(TrainBookingValidator.SALES_CLOSE_MINUTES)));
            tooEarly.put(t.getId(), outTrip != null && !t.getDepartureTime().isAfter(outTrip.getArrivalTime()));
            classes.put(t.getId(), options);
            plans.put(t.getId(), routePlanner.forTrain(t));
        }
        model.addAttribute("trips", trips);
        model.addAttribute("available", available);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("closed", closed);
        model.addAttribute("tooEarly", tooEarly);
        model.addAttribute("classes", classes);
        model.addAttribute("plans", plans);
        model.addAttribute("filterTypes", trips.stream().flatMap(t -> t.getCoachTypes().stream())
                .distinct().sorted().toList());

        List<LocalDate> days = new ArrayList<>();
        for (int i = -3; i <= 3; i++) {
            LocalDate d = date.plusDays(i);
            if (!d.isBefore(today) && !d.isAfter(today.plusDays(60))) days.add(d);
        }
        model.addAttribute("days", days);
        if (trips.isEmpty()) {
            model.addAttribute("routes", trainService.activeRoutes());
        }
        return "train/search";
    }

    // ---------------- Buoc 2: so do cho ----------------

    @GetMapping("/chuyen/{id}")
    public String trip(@PathVariable Long id,
                       @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                       @RequestParam(name = "chieu", required = false) String leg,
                       HttpSession session, Model model) {
        TrainTrip trip = trainService.getTrip(id);
        boolean open = true;
        String closedReason = null;
        try {
            validator.checkTripOpen(trip, LocalDateTime.now());
        } catch (BusinessException e) {
            open = false;
            closedReason = e.getMessage();
        }

        TrainBookingDraft outDraft = RETURN_LEG.equals(leg) ? outboundOf(session) : null;
        TrainTrip outTrip = outDraft == null ? null : trainService.getTrip(outDraft.getTripId());
        int maxSeats = TrainBookingValidator.MAX_PASSENGERS;
        if (outDraft != null) {
            returnDate = outDraft.getReturnDate();
            maxSeats = outDraft.getSeatKeys().size();
            if (open && !trip.getDepartureTime().isAfter(outTrip.getArrivalTime())) {
                open = false;
                closedReason = "Chuyến này khởi hành trước khi chuyến đi của bạn đến nơi. Vui lòng chọn chuyến về muộn hơn.";
            }
        }
        fillRoundTripModel(model, outDraft != null, returnDate, outDraft, outTrip);

        RoutePlan plan = routePlanner.forTrain(trip);
        model.addAttribute("trip", trip);
        model.addAttribute("coaches", trainService.buildCoachViews(trip));
        model.addAttribute("classOptions", trainService.classOptions(trip, trainService.takenSeats(trip.getId())));
        model.addAttribute("plan", plan);
        model.addAttribute("routeJson", routePlanner.toJson(plan));
        model.addAttribute("open", open);
        model.addAttribute("closedReason", closedReason);
        model.addAttribute("maxSeats", maxSeats);
        model.addAttribute("holdMinutes", BookingService.TRAIN_HOLD_MINUTES);
        model.addAttribute("coachTypes", TrainCoachType.values());
        return "train/trip";
    }

    /** API goi y cho ngoi lien nhau (thuat toan cua so truot). */
    @GetMapping("/chuyen/{id}/goi-y")
    @ResponseBody
    public Map<String, Object> suggest(@PathVariable Long id,
                                       @RequestParam(required = false) TrainCoachType type,
                                       @RequestParam(defaultValue = "1") int n) {
        TrainTrip trip = trainService.getTrip(id);
        int count = Math.max(1, Math.min(n, TrainBookingValidator.MAX_PASSENGERS));
        List<String> seats = trainService.suggestSeats(trip, type, count);
        Map<String, Object> res = new HashMap<>();
        res.put("seats", seats);
        res.put("found", !seats.isEmpty());
        return res;
    }

    @PostMapping("/dat-ve/chon-ghe")
    public String chooseSeats(@RequestParam Long tripId,
                              @RequestParam(name = "seats", required = false) List<String> seats,
                              @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                              @RequestParam(name = "chieu", required = false) String leg,
                              HttpSession session, RedirectAttributes ra) {
        TrainTrip trip = trainService.getTrip(tripId);
        boolean returnStage = RETURN_LEG.equals(leg);
        TrainBookingDraft outDraft = returnStage ? outboundOf(session) : null;
        if (returnStage && outDraft == null) return noDraft(ra);
        try {
            validator.checkTripOpen(trip, LocalDateTime.now());
            validator.checkSeatSelection(trip, seats, trainService.takenSeats(tripId));
            if (outDraft != null) {
                RoundTripRules.checkSameSeatCount(outDraft.getSeatKeys().size(), seats.size());
                RoundTripRules.checkReturnAfterOutbound(trainService.getTrip(outDraft.getTripId()).getArrivalTime(),
                        trip.getDepartureTime());
            } else if (returnDate != null) {
                RoundTripRules.checkReturnDate(trip.getDepartureTime().toLocalDate(), returnDate);
            }
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/tau-hoa/chuyen/" + tripId + legQuery(returnStage, returnDate);
        }
        TrainBookingDraft draft = new TrainBookingDraft();
        draft.setTripId(tripId);
        draft.setSeatKeys(new ArrayList<>(seats));
        if (outDraft != null) {
            draft.setOutbound(outDraft);
        } else {
            draft.setReturnDate(returnDate);
        }
        session.setAttribute(TrainBookingDraft.SESSION_KEY, draft);
        return "redirect:/tau-hoa/dat-ve/hanh-khach";
    }

    // ---------------- Buoc 3: thong tin hanh khach ----------------

    @GetMapping("/dat-ve/hanh-khach")
    public String passengers(HttpSession session, Model model, RedirectAttributes ra) {
        TrainBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        TrainTrip trip = trainService.getTrip(draft.getTripId());

        TrainPassengerForm form = draft.getForm();
        if (form == null && draft.isReturnLeg()) {
            // Chieu ve: dien san hanh khach tu chieu di
            form = draft.getOutbound().getForm().copyForReturn();
        }
        if (form == null) {
            User u = currentUser.require();
            form = new TrainPassengerForm();
            form.setContactName(u.getFullName());
            form.setContactPhone(u.getPhone());
            form.setContactEmail(u.getEmail());
            for (int i = 0; i < draft.getSeatKeys().size(); i++) {
                TrainPassengerItem p = new TrainPassengerItem();
                if (i == 0) p.setFullName(u.getFullName());
                form.getPassengers().add(p);
            }
        }
        applySeats(trip, draft, form);
        fillPassengerModel(model, trip, form, draft);
        return "train/passengers";
    }

    @PostMapping("/dat-ve/hanh-khach")
    public String submitPassengers(@Valid @ModelAttribute("form") TrainPassengerForm form, BindingResult result,
                                   HttpSession session, Model model, RedirectAttributes ra) {
        TrainBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        TrainTrip trip = trainService.getTrip(draft.getTripId());

        if (form.getPassengers().size() != draft.getSeatKeys().size()) {
            ra.addFlashAttribute("error", "Dữ liệu hành khách không khớp với số chỗ đã chọn. Vui lòng nhập lại.");
            return "redirect:/tau-hoa/dat-ve/hanh-khach";
        }
        applySeats(trip, draft, form);
        validator.validatePassengers(trip, form, result);
        if (result.hasErrors()) {
            fillPassengerModel(model, trip, form, draft);
            return "train/passengers";
        }
        draft.setForm(form);
        if (draft.isRoundTripOutbound()) {
            ra.addFlashAttribute("success", "Đã lưu chiều đi. Giờ hãy chọn chuyến về ngày "
                    + draft.getReturnDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ".");
            return "redirect:" + returnSearchUrl(trip, draft.getReturnDate());
        }
        return "redirect:/tau-hoa/dat-ve/xac-nhan";
    }

    // ---------------- Buoc 4: xac nhan & giu cho ----------------

    @GetMapping("/dat-ve/xac-nhan")
    public String confirm(HttpSession session, Model model, RedirectAttributes ra) {
        TrainBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        if (draft.getForm() == null) return "redirect:/tau-hoa/dat-ve/hanh-khach";
        TrainTrip trip = trainService.getTrip(draft.getTripId());
        if (draft.isRoundTripOutbound()) {
            // Chua chon chuyen ve
            return "redirect:" + returnSearchUrl(trip, draft.getReturnDate());
        }
        LocalDateTime now = LocalDateTime.now();
        model.addAttribute("trip", trip);
        model.addAttribute("form", draft.getForm());
        model.addAttribute("holdMinutes", BookingService.TRAIN_HOLD_MINUTES);
        model.addAttribute("step", 4);
        model.addAttribute("roundTrip", draft.isReturnLeg());
        if (draft.isReturnLeg()) {
            TrainBookingDraft out = draft.getOutbound();
            TrainTrip outTrip = trainService.getTrip(out.getTripId());
            FareQuote outQuote = bookingService.quoteTrain(outTrip, out.getForm(), now);
            FareQuote backQuote = bookingService.quoteTrainReturn(trip, draft.getForm(), now);
            model.addAttribute("outTrip", outTrip);
            model.addAttribute("outForm", out.getForm());
            model.addAttribute("outQuote", outQuote);
            model.addAttribute("quote", backQuote);
            model.addAttribute("grandTotal", outQuote.getTotal() + backQuote.getTotal());
            model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
        } else {
            model.addAttribute("quote", bookingService.quoteTrain(trip, draft.getForm(), now));
        }
        return "train/confirm";
    }

    @PostMapping("/dat-ve/giu-cho")
    public String hold(HttpSession session, RedirectAttributes ra) {
        TrainBookingDraft draft = draft(session);
        if (draft == null || draft.getForm() == null || draft.isRoundTripOutbound()) return noDraft(ra);
        TrainTrip trip = trainService.getTrip(draft.getTripId());
        Booking b;
        if (draft.isReturnLeg()) {
            TrainBookingDraft out = draft.getOutbound();
            b = bookingService.holdTrainRoundTrip(currentUser.require(), trainService.getTrip(out.getTripId()),
                    out.getForm(), trip, draft.getForm(), LocalDateTime.now());
        } else {
            b = bookingService.holdTrain(currentUser.require(), trip, draft.getForm(), LocalDateTime.now());
        }
        session.removeAttribute(TrainBookingDraft.SESSION_KEY);
        ra.addFlashAttribute("success", (draft.isReturnLeg() ? "Đã giữ chỗ vé khứ hồi (cả 2 chiều)!" : "Đã giữ chỗ thành công!")
                + " Vui lòng thanh toán trong " + BookingService.TRAIN_HOLD_MINUTES + " phút để xuất vé.");
        return "redirect:/don-hang/" + b.getCode();
    }

    /** Bo chieu ve, chi dat chieu di. */
    @PostMapping("/dat-ve/mot-chieu")
    public String oneWayOnly(HttpSession session, RedirectAttributes ra) {
        TrainBookingDraft out = outboundOf(session);
        if (out == null) return noDraft(ra);
        out.setReturnDate(null);
        session.setAttribute(TrainBookingDraft.SESSION_KEY, out);
        ra.addFlashAttribute("success", "Đã chuyển sang vé một chiều.");
        return "redirect:/tau-hoa/dat-ve/xac-nhan";
    }

    @GetMapping("/dat-ve/huy-nhap")
    public String discardDraft(HttpSession session) {
        TrainBookingDraft draft = draft(session);
        session.removeAttribute(TrainBookingDraft.SESSION_KEY);
        return draft == null ? "redirect:/tau-hoa" : "redirect:/tau-hoa/chuyen/" + draft.getTripId();
    }

    // ---------------- Helpers ----------------

    private TrainBookingDraft draft(HttpSession session) {
        Object o = session.getAttribute(TrainBookingDraft.SESSION_KEY);
        return o instanceof TrainBookingDraft d ? d : null;
    }

    /** Chieu di (da khai hanh khach) cua ve khu hoi dang dat, hoac null. */
    private TrainBookingDraft outboundOf(HttpSession session) {
        TrainBookingDraft d = draft(session);
        if (d == null) return null;
        if (d.isReturnLeg()) return d.getOutbound();
        if (d.isRoundTripOutbound() && d.getForm() != null) return d;
        return null;
    }

    private String noDraft(RedirectAttributes ra) {
        ra.addFlashAttribute("error", "Phiên đặt vé đã hết hạn. Vui lòng chọn lại chuyến tàu.");
        return "redirect:/tau-hoa";
    }

    private static String returnSearchUrl(TrainTrip outTrip, LocalDate returnDate) {
        return UriComponentsBuilder.fromPath("/tau-hoa")
                .queryParam("from", outTrip.getDestinationStation())
                .queryParam("to", outTrip.getOriginStation())
                .queryParam("date", returnDate)
                .queryParam("chieu", RETURN_LEG)
                .encode().toUriString();
    }

    /** Tham so giu trang thai khu hoi tren URL (?ve=... hoac ?chieu=ve). */
    private static String legQuery(boolean returnStage, LocalDate returnDate) {
        if (returnStage) return "?chieu=" + RETURN_LEG;
        return returnDate == null ? "" : "?ve=" + returnDate;
    }

    private void fillRoundTripModel(Model model, boolean returnStage, LocalDate returnDate,
                                    TrainBookingDraft outDraft, TrainTrip outTrip) {
        String query = legQuery(returnStage, returnDate);
        model.addAttribute("returnStage", returnStage);
        model.addAttribute("returnDate", returnDate);
        model.addAttribute("roundTrip", returnStage || returnDate != null);
        model.addAttribute("legQuery", query);
        model.addAttribute("legParams", query.isEmpty() ? "" : "&" + query.substring(1));
        model.addAttribute("outTrip", outTrip);
        model.addAttribute("requiredSeats", outDraft == null ? 0 : outDraft.getSeatKeys().size());
        model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
    }

    /** Gan ma ghe tu session (khong tin du lieu an tu trinh duyet). */
    private void applySeats(TrainTrip trip, TrainBookingDraft draft, TrainPassengerForm form) {
        for (int i = 0; i < form.getPassengers().size() && i < draft.getSeatKeys().size(); i++) {
            String key = draft.getSeatKeys().get(i);
            form.getPassengers().get(i).setSeatKey(key);
            form.getPassengers().get(i).setSeatLabel(TrainSeatLayout.label(trip, key));
        }
    }

    private void fillPassengerModel(Model model, TrainTrip trip, TrainPassengerForm form, TrainBookingDraft draft) {
        model.addAttribute("trip", trip);
        model.addAttribute("form", form);
        model.addAttribute("passengerTypes", TrainPassengerType.values());
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("step", 3);
        model.addAttribute("returnLeg", draft.isReturnLeg());
        model.addAttribute("roundTripOutbound", draft.isRoundTripOutbound());
        model.addAttribute("returnDate", draft.isReturnLeg() ? draft.getOutbound().getReturnDate() : draft.getReturnDate());
        model.addAttribute("outTrip", draft.isReturnLeg() ? trainService.getTrip(draft.getOutbound().getTripId()) : null);
        model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
    }
}
