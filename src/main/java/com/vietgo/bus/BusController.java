package com.vietgo.bus;

import com.vietgo.auth.CurrentUser;
import com.vietgo.booking.BookingService;
import com.vietgo.common.BusinessException;
import com.vietgo.common.FareQuote;
import com.vietgo.common.RoundTripRules;
import com.vietgo.domain.Booking;
import com.vietgo.domain.BusPassengerType;
import com.vietgo.domain.BusTrip;
import com.vietgo.domain.BusType;
import com.vietgo.domain.User;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * QUY TRINH DAT VE XE KHACH (4 buoc):
 *  1. Tim chuyen theo noi di - noi den - ngay di, loc theo loai xe.
 *  2. Chon ghe tren so do xe (giuong 2 tang / ghe ngoi / limousine), gia dong theo ty le lap day.
 *  3. Chon diem don (hoac don tan noi), diem tra, khai bao hanh ly, nhap hanh khach.
 *  4. Xem bang tinh gia -> Giu cho 10 phut -> Thanh toan.
 *
 * VE KHU HOI (?ve=yyyy-MM-dd): lam buoc 1-3 cho chieu di, he thong chuyen sang tim chuyen ve
 * (?chieu=ve), lam buoc 1-3 cho chieu ve (hanh khach dien san), roi xac nhan + giu cho ca hai chieu.
 */
@Controller
@RequestMapping("/xe-khach")
public class BusController {

    /** Gia tri tham so ?chieu= cho buoc chon chuyen ve. */
    static final String RETURN_LEG = "ve";

    private final BusService busService;
    private final BusBookingValidator validator;
    private final BookingService bookingService;
    private final CurrentUser currentUser;
    private final RoutePlanner routePlanner;

    public BusController(BusService busService, BusBookingValidator validator, BookingService bookingService,
                         CurrentUser currentUser, RoutePlanner routePlanner) {
        this.busService = busService;
        this.validator = validator;
        this.bookingService = bookingService;
        this.currentUser = currentUser;
        this.routePlanner = routePlanner;
    }

    // ---------------- Buoc 1 ----------------

    @GetMapping
    public String search(@RequestParam(required = false) String from,
                         @RequestParam(required = false) String to,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         @RequestParam(required = false) BusType busType,
                         @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                         @RequestParam(name = "chieu", required = false) String leg,
                         HttpSession session, Model model, RedirectAttributes ra) {
        LocalDate today = LocalDate.now();

        boolean returnStage = RETURN_LEG.equals(leg);
        BusBookingDraft outDraft = null;
        BusTrip outTrip = null;
        if (returnStage) {
            outDraft = outboundOf(session);
            if (outDraft == null) return noDraft(ra);
            outTrip = busService.getTrip(outDraft.getTripId());
            returnDate = outDraft.getReturnDate();
        }

        model.addAttribute("cities", BusService.CITIES);
        model.addAttribute("busTypes", BusType.values());
        model.addAttribute("today", today);
        model.addAttribute("maxDate", today.plusDays(60));
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("busType", busType);
        model.addAttribute("date", date == null ? today.plusDays(1) : date);
        fillRoundTripModel(model, returnStage, returnDate, outDraft, outTrip);

        boolean searched = from != null && to != null && date != null;
        model.addAttribute("searched", searched);
        if (!searched) return "bus/search";
        if (from.equals(to)) {
            model.addAttribute("searchError", "Nơi đi và nơi đến phải khác nhau.");
            return "bus/search";
        }
        if (date.isBefore(today)) {
            model.addAttribute("searchError", "Ngày đi không được trước hôm nay.");
            return "bus/search";
        }
        if (!returnStage && returnDate != null) {
            try {
                RoundTripRules.checkReturnDate(date, returnDate);
            } catch (BusinessException e) {
                model.addAttribute("searchError", e.getMessage());
                return "bus/search";
            }
        }

        List<BusTrip> trips = busService.search(from, to, date, busType);
        Map<Long, Long> available = new HashMap<>();
        Map<Long, Long> minPrice = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Boolean> closed = new HashMap<>();
        Map<Long, Boolean> tooEarly = new HashMap<>();
        Map<Long, RoutePlan> plans = new HashMap<>();
        for (BusTrip t : trips) {
            available.put(t.getId(), busService.availableSeats(t));
            minPrice.put(t.getId(), busService.currentMinPrice(t));
            closed.put(t.getId(), now.isAfter(t.getDepartureTime().minusMinutes(BusBookingValidator.SALES_CLOSE_MINUTES)));
            tooEarly.put(t.getId(), outTrip != null && !t.getDepartureTime().isAfter(outTrip.getArrivalTime()));
            plans.put(t.getId(), routePlanner.forBus(t));
        }
        model.addAttribute("trips", trips);
        model.addAttribute("available", available);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("closed", closed);
        model.addAttribute("tooEarly", tooEarly);
        model.addAttribute("plans", plans);

        List<LocalDate> days = new ArrayList<>();
        for (int i = -3; i <= 3; i++) {
            LocalDate d = date.plusDays(i);
            if (!d.isBefore(today) && !d.isAfter(today.plusDays(60))) days.add(d);
        }
        model.addAttribute("days", days);
        if (trips.isEmpty()) model.addAttribute("routes", busService.activeRoutes());
        return "bus/search";
    }

    // ---------------- Buoc 2 ----------------

    @GetMapping("/chuyen/{id}")
    public String trip(@PathVariable Long id,
                       @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                       @RequestParam(name = "chieu", required = false) String leg,
                       HttpSession session, Model model) {
        BusTrip trip = busService.getTrip(id);
        boolean open = true;
        String closedReason = null;
        try {
            validator.checkTripOpen(trip, LocalDateTime.now());
        } catch (BusinessException e) {
            open = false;
            closedReason = e.getMessage();
        }

        BusBookingDraft outDraft = RETURN_LEG.equals(leg) ? outboundOf(session) : null;
        BusTrip outTrip = outDraft == null ? null : busService.getTrip(outDraft.getTripId());
        int maxSeats = BusBookingValidator.MAX_SEATS;
        if (outDraft != null) {
            returnDate = outDraft.getReturnDate();
            maxSeats = outDraft.getSeatCodes().size();
            if (open && !trip.getDepartureTime().isAfter(outTrip.getArrivalTime())) {
                open = false;
                closedReason = "Chuyến này khởi hành trước khi chuyến đi của bạn đến nơi. Vui lòng chọn chuyến về muộn hơn.";
            }
        }
        fillRoundTripModel(model, outDraft != null, returnDate, outDraft, outTrip);

        long occupied = busService.occupied(trip);
        RoutePlan plan = routePlanner.forBus(trip);
        model.addAttribute("trip", trip);
        model.addAttribute("plan", plan);
        model.addAttribute("routeJson", routePlanner.toJson(plan));
        model.addAttribute("decks", busService.buildDeckViews(trip));
        model.addAttribute("occupied", occupied);
        model.addAttribute("occupancy", trip.getCapacity() == 0 ? 0 : occupied * 100 / trip.getCapacity());
        model.addAttribute("open", open);
        model.addAttribute("closedReason", closedReason);
        model.addAttribute("maxSeats", maxSeats);
        model.addAttribute("holdMinutes", BookingService.BUS_HOLD_MINUTES);
        return "bus/trip";
    }

    @PostMapping("/dat-ve/chon-ghe")
    public String chooseSeats(@RequestParam Long tripId,
                              @RequestParam(name = "seats", required = false) List<String> seats,
                              @RequestParam(name = "ve", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate returnDate,
                              @RequestParam(name = "chieu", required = false) String leg,
                              HttpSession session, RedirectAttributes ra) {
        BusTrip trip = busService.getTrip(tripId);
        boolean returnStage = RETURN_LEG.equals(leg);
        BusBookingDraft outDraft = returnStage ? outboundOf(session) : null;
        if (returnStage && outDraft == null) return noDraft(ra);
        try {
            validator.checkTripOpen(trip, LocalDateTime.now());
            validator.checkSeatSelection(trip, seats, busService.takenSeats(tripId));
            if (outDraft != null) {
                RoundTripRules.checkSameSeatCount(outDraft.getSeatCodes().size(), seats.size());
                RoundTripRules.checkReturnAfterOutbound(busService.getTrip(outDraft.getTripId()).getArrivalTime(),
                        trip.getDepartureTime());
            } else if (returnDate != null) {
                RoundTripRules.checkReturnDate(trip.getDepartureTime().toLocalDate(), returnDate);
            }
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/xe-khach/chuyen/" + tripId + legQuery(returnStage, returnDate);
        }
        BusBookingDraft draft = new BusBookingDraft();
        draft.setTripId(tripId);
        draft.setSeatCodes(new ArrayList<>(seats));
        if (outDraft != null) {
            draft.setOutbound(outDraft);
        } else {
            draft.setReturnDate(returnDate);
        }
        session.setAttribute(BusBookingDraft.SESSION_KEY, draft);
        return "redirect:/xe-khach/dat-ve/hanh-khach";
    }

    // ---------------- Buoc 3 ----------------

    @GetMapping("/dat-ve/hanh-khach")
    public String passengers(HttpSession session, Model model, RedirectAttributes ra) {
        BusBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        BusTrip trip = busService.getTrip(draft.getTripId());

        BusPassengerForm form = draft.getForm();
        if (form == null) {
            if (draft.isReturnLeg()) {
                // Chieu ve: dien san hanh khach tu chieu di
                form = draft.getOutbound().getForm().copyForReturn();
            } else {
                User u = currentUser.require();
                form = new BusPassengerForm();
                form.setContactName(u.getFullName());
                form.setContactPhone(u.getPhone());
                form.setContactEmail(u.getEmail());
                for (int i = 0; i < draft.getSeatCodes().size(); i++) {
                    BusPassengerItem p = new BusPassengerItem();
                    if (i == 0) {
                        p.setFullName(u.getFullName());
                    }
                    form.getPassengers().add(p);
                }
            }
            List<String> pickups = trip.getPickupPointList();
            List<String> drops = trip.getDropoffPointList();
            if (!pickups.isEmpty()) form.setPickupPoint(pickups.get(0));
            if (!drops.isEmpty()) form.setDropoffPoint(drops.get(drops.size() - 1));
        }
        applySeats(trip, draft, form);
        fillModel(model, trip, form, draft);
        return "bus/passengers";
    }

    @PostMapping("/dat-ve/hanh-khach")
    public String submitPassengers(@Valid @ModelAttribute("form") BusPassengerForm form, BindingResult result,
                                   HttpSession session, Model model, RedirectAttributes ra) {
        BusBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        BusTrip trip = busService.getTrip(draft.getTripId());
        if (form.getPassengers().size() != draft.getSeatCodes().size()) {
            ra.addFlashAttribute("error", "Dữ liệu hành khách không khớp với số ghế đã chọn. Vui lòng nhập lại.");
            return "redirect:/xe-khach/dat-ve/hanh-khach";
        }
        applySeats(trip, draft, form);
        validator.validateDetails(trip, form, result);
        if (result.hasErrors()) {
            fillModel(model, trip, form, draft);
            return "bus/passengers";
        }
        draft.setForm(form);
        if (draft.isRoundTripOutbound()) {
            ra.addFlashAttribute("success", "Đã lưu chiều đi. Giờ hãy chọn chuyến về ngày "
                    + draft.getReturnDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ".");
            return "redirect:" + returnSearchUrl(trip, draft.getReturnDate());
        }
        return "redirect:/xe-khach/dat-ve/xac-nhan";
    }

    // ---------------- Buoc 4 ----------------

    @GetMapping("/dat-ve/xac-nhan")
    public String confirm(HttpSession session, Model model, RedirectAttributes ra) {
        BusBookingDraft draft = draft(session);
        if (draft == null) return noDraft(ra);
        if (draft.getForm() == null) return "redirect:/xe-khach/dat-ve/hanh-khach";
        BusTrip trip = busService.getTrip(draft.getTripId());
        if (draft.isRoundTripOutbound()) {
            return "redirect:" + returnSearchUrl(trip, draft.getReturnDate());
        }
        long occupied = busService.occupied(trip);
        model.addAttribute("trip", trip);
        model.addAttribute("form", draft.getForm());
        model.addAttribute("holdMinutes", BookingService.BUS_HOLD_MINUTES);
        model.addAttribute("step", 4);
        model.addAttribute("roundTrip", draft.isReturnLeg());
        if (draft.isReturnLeg()) {
            BusBookingDraft out = draft.getOutbound();
            BusTrip outTrip = busService.getTrip(out.getTripId());
            FareQuote outQuote = bookingService.quoteBus(outTrip, out.getForm(), busService.occupied(outTrip));
            FareQuote backQuote = bookingService.quoteBusReturn(trip, draft.getForm(), occupied);
            model.addAttribute("outTrip", outTrip);
            model.addAttribute("outForm", out.getForm());
            model.addAttribute("outQuote", outQuote);
            model.addAttribute("quote", backQuote);
            model.addAttribute("grandTotal", outQuote.getTotal() + backQuote.getTotal());
            model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
        } else {
            model.addAttribute("quote", bookingService.quoteBus(trip, draft.getForm(), occupied));
        }
        return "bus/confirm";
    }

    @PostMapping("/dat-ve/giu-cho")
    public String hold(HttpSession session, RedirectAttributes ra) {
        BusBookingDraft draft = draft(session);
        if (draft == null || draft.getForm() == null || draft.isRoundTripOutbound()) return noDraft(ra);
        BusTrip trip = busService.getTrip(draft.getTripId());
        Booking b;
        if (draft.isReturnLeg()) {
            BusBookingDraft out = draft.getOutbound();
            b = bookingService.holdBusRoundTrip(currentUser.require(), busService.getTrip(out.getTripId()),
                    out.getForm(), trip, draft.getForm(), LocalDateTime.now());
        } else {
            b = bookingService.holdBus(currentUser.require(), trip, draft.getForm(), LocalDateTime.now());
        }
        session.removeAttribute(BusBookingDraft.SESSION_KEY);
        ra.addFlashAttribute("success", (draft.isReturnLeg() ? "Đã giữ chỗ vé khứ hồi (cả 2 chiều)!" : "Đã giữ chỗ thành công!")
                + " Vui lòng thanh toán trong " + BookingService.BUS_HOLD_MINUTES + " phút để xuất vé.");
        return "redirect:/don-hang/" + b.getCode();
    }

    /** Bo chieu ve, chi dat chieu di. */
    @PostMapping("/dat-ve/mot-chieu")
    public String oneWayOnly(HttpSession session, RedirectAttributes ra) {
        BusBookingDraft out = outboundOf(session);
        if (out == null) return noDraft(ra);
        out.setReturnDate(null);
        session.setAttribute(BusBookingDraft.SESSION_KEY, out);
        ra.addFlashAttribute("success", "Đã chuyển sang vé một chiều.");
        return "redirect:/xe-khach/dat-ve/xac-nhan";
    }

    @GetMapping("/dat-ve/huy-nhap")
    public String discardDraft(HttpSession session) {
        BusBookingDraft draft = draft(session);
        session.removeAttribute(BusBookingDraft.SESSION_KEY);
        return draft == null ? "redirect:/xe-khach" : "redirect:/xe-khach/chuyen/" + draft.getTripId();
    }

    // ---------------- Helpers ----------------

    private BusBookingDraft draft(HttpSession session) {
        Object o = session.getAttribute(BusBookingDraft.SESSION_KEY);
        return o instanceof BusBookingDraft d ? d : null;
    }

    /** Chieu di (da khai hanh khach) cua ve khu hoi dang dat, hoac null. */
    private BusBookingDraft outboundOf(HttpSession session) {
        BusBookingDraft d = draft(session);
        if (d == null) return null;
        if (d.isReturnLeg()) return d.getOutbound();
        if (d.isRoundTripOutbound() && d.getForm() != null) return d;
        return null;
    }

    private String noDraft(RedirectAttributes ra) {
        ra.addFlashAttribute("error", "Phiên đặt vé đã hết hạn. Vui lòng chọn lại chuyến xe.");
        return "redirect:/xe-khach";
    }

    private static String returnSearchUrl(BusTrip outTrip, LocalDate returnDate) {
        return UriComponentsBuilder.fromPath("/xe-khach")
                .queryParam("from", outTrip.getDestinationCity())
                .queryParam("to", outTrip.getOriginCity())
                .queryParam("date", returnDate)
                .queryParam("chieu", RETURN_LEG)
                .encode().toUriString();
    }

    private static String legQuery(boolean returnStage, LocalDate returnDate) {
        if (returnStage) return "?chieu=" + RETURN_LEG;
        return returnDate == null ? "" : "?ve=" + returnDate;
    }

    private void fillRoundTripModel(Model model, boolean returnStage, LocalDate returnDate,
                                    BusBookingDraft outDraft, BusTrip outTrip) {
        String query = legQuery(returnStage, returnDate);
        model.addAttribute("returnStage", returnStage);
        model.addAttribute("returnDate", returnDate);
        model.addAttribute("roundTrip", returnStage || returnDate != null);
        model.addAttribute("legQuery", query);
        model.addAttribute("legParams", query.isEmpty() ? "" : "&" + query.substring(1));
        model.addAttribute("outTrip", outTrip);
        model.addAttribute("requiredSeats", outDraft == null ? 0 : outDraft.getSeatCodes().size());
        model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
    }

    private void applySeats(BusTrip trip, BusBookingDraft draft, BusPassengerForm form) {
        for (int i = 0; i < form.getPassengers().size() && i < draft.getSeatCodes().size(); i++) {
            String code = draft.getSeatCodes().get(i);
            form.getPassengers().get(i).setSeatCode(code);
            form.getPassengers().get(i).setSeatLabel(BusSeatLayout.label(trip.getBusType(), code));
        }
    }

    private void fillModel(Model model, BusTrip trip, BusPassengerForm form, BusBookingDraft draft) {
        model.addAttribute("trip", trip);
        model.addAttribute("form", form);
        model.addAttribute("passengerTypes", BusPassengerType.values());
        model.addAttribute("currentYear", LocalDate.now().getYear());
        model.addAttribute("doorPickup", BusFareCalculator.DOOR_PICKUP);
        model.addAttribute("step", 3);
        model.addAttribute("returnLeg", draft.isReturnLeg());
        model.addAttribute("roundTripOutbound", draft.isRoundTripOutbound());
        model.addAttribute("returnDate", draft.isReturnLeg() ? draft.getOutbound().getReturnDate() : draft.getReturnDate());
        model.addAttribute("outTrip", draft.isReturnLeg() ? busService.getTrip(draft.getOutbound().getTripId()) : null);
        model.addAttribute("discountPercent", RoundTripRules.RETURN_DISCOUNT_PERCENT);
    }
}
