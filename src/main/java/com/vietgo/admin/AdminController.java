package com.vietgo.admin;

import com.vietgo.auth.CurrentUser;
import com.vietgo.auth.UserService;
import com.vietgo.booking.BookingService;
import com.vietgo.consultation.ConsultationService;
import com.vietgo.domain.Booking;
import com.vietgo.domain.BookingStatus;
import com.vietgo.domain.Consultation;
import com.vietgo.domain.ConsultationStatus;
import com.vietgo.domain.Role;
import com.vietgo.domain.TicketType;
import com.vietgo.repository.BookingRepository;
import com.vietgo.repository.BusTripRepository;
import com.vietgo.repository.ConsultationRepository;
import com.vietgo.repository.TrainTripRepository;
import com.vietgo.repository.UserRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Trang quan tri: tong quan, don dat ve, lich tu van, nguoi dung. */
@Controller
@RequestMapping("/admin")
public class AdminController {

    private final BookingRepository bookingRepo;
    private final ConsultationRepository consultRepo;
    private final UserRepository userRepo;
    private final TrainTripRepository trainRepo;
    private final BusTripRepository busRepo;
    private final BookingService bookingService;
    private final ConsultationService consultationService;
    private final UserService userService;
    private final CurrentUser currentUser;
    private final com.vietgo.booking.TicketSigner signer;
    private final com.vietgo.chatbot.ChatLogRepository chatLogRepo;

    public AdminController(BookingRepository bookingRepo, ConsultationRepository consultRepo, UserRepository userRepo,
                           TrainTripRepository trainRepo, BusTripRepository busRepo, BookingService bookingService,
                           ConsultationService consultationService, UserService userService, CurrentUser currentUser,
                           com.vietgo.booking.TicketSigner signer, com.vietgo.chatbot.ChatLogRepository chatLogRepo) {
        this.bookingRepo = bookingRepo;
        this.consultRepo = consultRepo;
        this.userRepo = userRepo;
        this.trainRepo = trainRepo;
        this.busRepo = busRepo;
        this.bookingService = bookingService;
        this.consultationService = consultationService;
        this.userService = userService;
        this.currentUser = currentUser;
        this.signer = signer;
        this.chatLogRepo = chatLogRepo;
    }

    @GetMapping
    public String dashboard(Model model) {
        List<Booking> paid = bookingRepo.findAllPaid();
        long trainRevenue = paid.stream().filter(Booking::isTrain)
                .mapToLong(b -> b.getTotalAmount() - b.getRefundAmount()).sum();
        long busRevenue = paid.stream().filter(Booking::isBus)
                .mapToLong(b -> b.getTotalAmount() - b.getRefundAmount()).sum();

        LocalDate today = LocalDate.now();
        DateTimeFormatter f = DateTimeFormatter.ofPattern("dd/MM", Locale.forLanguageTag("vi"));
        List<DayRevenue> days = new ArrayList<>();
        long maxDay = 1;
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            long tr = 0, bu = 0;
            for (Booking b : paid) {
                if (b.getPaidAt().toLocalDate().equals(d)) {
                    long net = b.getTotalAmount() - b.getRefundAmount();
                    if (b.isTrain()) tr += net; else bu += net;
                }
            }
            days.add(new DayRevenue(d.format(f), tr, bu));
            maxDay = Math.max(maxDay, tr + bu);
        }

        model.addAttribute("trainRevenue", trainRevenue);
        model.addAttribute("busRevenue", busRevenue);
        model.addAttribute("totalRevenue", trainRevenue + busRevenue);
        model.addAttribute("days", days);
        model.addAttribute("maxDay", maxDay);
        model.addAttribute("paidCount", bookingRepo.countByStatus(BookingStatus.PAID));
        model.addAttribute("heldCount", bookingRepo.countByStatus(BookingStatus.HELD));
        model.addAttribute("cancelledCount", bookingRepo.countByStatus(BookingStatus.CANCELLED));
        model.addAttribute("expiredCount", bookingRepo.countByStatus(BookingStatus.EXPIRED));
        model.addAttribute("trainPaid", bookingRepo.countByTicketTypeAndStatus(TicketType.TRAIN, BookingStatus.PAID));
        model.addAttribute("busPaid", bookingRepo.countByTicketTypeAndStatus(TicketType.BUS, BookingStatus.PAID));
        model.addAttribute("pendingConsult", consultRepo.countByStatus(ConsultationStatus.PENDING));
        model.addAttribute("userCount", userRepo.countByRole(Role.USER));
        model.addAttribute("trainTrips", trainRepo.findUpcoming(LocalDateTime.now()).size());
        model.addAttribute("busTrips", busRepo.findUpcoming(LocalDateTime.now()).size());
        model.addAttribute("recent", bookingRepo.findAllByOrderByCreatedAtDesc().stream().limit(8).toList());
        model.addAttribute("upcomingConsult", consultRepo.findAllByOrderByAppointmentTimeDesc().stream()
                .filter(c -> c.getStatus().isActive() && c.isUpcoming())
                .sorted((a, b) -> a.getAppointmentTime().compareTo(b.getAppointmentTime()))
                .limit(6).toList());
        LocalDateTime startOfDay = today.atStartOfDay();
        model.addAttribute("checkedInToday", bookingRepo.countByCheckedInAtAfter(startOfDay));
        model.addAttribute("unansweredChat", chatLogRepo.countByMatchedFalseAndCreatedAtAfter(startOfDay.minusDays(7)));
        model.addAttribute("section", "dashboard");
        return "admin/dashboard";
    }

    // ---------------- Don dat ve ----------------

    @GetMapping("/don-hang")
    public String bookings(@RequestParam(required = false) TicketType type,
                           @RequestParam(required = false) BookingStatus status,
                           @RequestParam(required = false) String q,
                           Model model) {
        String query = q == null ? "" : q.trim().toLowerCase();
        List<Booking> list = bookingRepo.findAllByOrderByCreatedAtDesc().stream()
                .filter(b -> type == null || b.getTicketType() == type)
                .filter(b -> status == null || b.getStatus() == status)
                .filter(b -> query.isEmpty()
                        || b.getCode().toLowerCase().contains(query)
                        || b.getContactName().toLowerCase().contains(query)
                        || b.getContactPhone().contains(query))
                .toList();
        model.addAttribute("bookings", list);
        model.addAttribute("type", type);
        model.addAttribute("status", status);
        model.addAttribute("q", q);
        model.addAttribute("statuses", BookingStatus.values());
        model.addAttribute("section", "bookings");
        return "admin/bookings";
    }

    @PostMapping("/don-hang/{code}/huy")
    public String cancelBooking(@PathVariable String code, @RequestParam(required = false) String reason,
                                RedirectAttributes ra) {
        Booking b = bookingService.cancelByOperator(code, reason, LocalDateTime.now(), currentUser.require().getEmail());
        ra.addFlashAttribute("success", "Đã hủy đơn " + code
                + (b.getRefundAmount() > 0 ? " và hoàn 100% cho khách." : "."));
        return "redirect:/admin/don-hang";
    }

    // ---------------- Soat ve (nhan vien tai cua ga / ben xe) ----------------

    /**
     * Nhan vien quet ma QR tren ve (may quet cam tay go chuoi vao o nhap + Enter) hoac go ma don.
     * He thong kiem tra chu ky QR, trang thai don va khung gio soat ve roi cho phep xac nhan len tau/xe.
     */
    @GetMapping("/soat-ve")
    public String checkInPage(@RequestParam(required = false) String q, Model model) {
        LocalDateTime now = LocalDateTime.now();
        if (q != null && !q.isBlank()) {
            try {
                String code = signer.extractCode(q);
                Booking b = bookingService.findForCheckIn(code);
                model.addAttribute("b", b);
                model.addAttribute("problem", bookingService.checkInProblem(b, now));
                model.addAttribute("code", code);
            } catch (com.vietgo.common.BusinessException | com.vietgo.common.NotFoundException e) {
                model.addAttribute("lookupError", e.getMessage());
            }
        }
        model.addAttribute("q", q);
        model.addAttribute("recentCheckIns", bookingRepo.findTop20ByCheckedInAtAfterOrderByCheckedInAtDesc(
                LocalDate.now().atStartOfDay()));
        model.addAttribute("section", "checkin");
        return "admin/checkin";
    }

    @PostMapping("/soat-ve/{code}")
    public String checkIn(@PathVariable String code, RedirectAttributes ra) {
        Booking b = bookingService.checkIn(code, currentUser.require(), LocalDateTime.now());
        ra.addFlashAttribute("success", "Đã soát vé đơn " + b.getCode() + " – " + b.getPassengerCount()
                + " khách lên " + (b.isTrain() ? "tàu " + b.getTrainTrip().getTrainCode() : "xe") + ".");
        return "redirect:/admin/soat-ve?q=" + b.getCode();
    }

    // ---------------- Hoi dap chatbot ----------------

    @GetMapping("/hoi-dap")
    public String chatLogs(@RequestParam(required = false, defaultValue = "false") boolean unanswered, Model model) {
        model.addAttribute("logs", unanswered
                ? chatLogRepo.findTop200ByMatchedFalseOrderByCreatedAtDesc()
                : chatLogRepo.findTop200ByOrderByCreatedAtDesc());
        model.addAttribute("unanswered", unanswered);
        model.addAttribute("total", chatLogRepo.count());
        model.addAttribute("missCount", chatLogRepo.countByMatchedFalse());
        model.addAttribute("topIntents", chatLogRepo.countByIntent());
        model.addAttribute("section", "chat");
        return "admin/chat-logs";
    }

    // ---------------- Lich tu van ----------------

    @GetMapping("/tu-van")
    public String consultations(@RequestParam(required = false) ConsultationStatus status, Model model) {
        List<Consultation> list = consultationService.listAll().stream()
                .filter(c -> status == null || c.getStatus() == status).toList();
        model.addAttribute("items", list);
        model.addAttribute("status", status);
        model.addAttribute("statuses", ConsultationStatus.values());
        model.addAttribute("section", "consultations");
        return "admin/consultations";
    }

    @PostMapping("/tu-van/{id}")
    public String updateConsultation(@PathVariable Long id, @RequestParam(required = false) ConsultationStatus status,
                                     @RequestParam(required = false) String adminNote, RedirectAttributes ra) {
        consultationService.updateByAdmin(id, status, adminNote);
        ra.addFlashAttribute("success", "Đã cập nhật lịch hẹn #" + id + ".");
        return "redirect:/admin/tu-van";
    }

    // ---------------- Nguoi dung ----------------

    @GetMapping("/nguoi-dung")
    public String users(Model model) {
        model.addAttribute("users", userRepo.findAllByOrderByCreatedAtDesc());
        model.addAttribute("staffForm", new StaffForm());
        model.addAttribute("section", "users");
        return "admin/users";
    }

    @PostMapping("/nguoi-dung/{id}/vai-tro")
    public String changeRole(@PathVariable Long id, @RequestParam Role role, RedirectAttributes ra) {
        var u = userService.changeRole(id, role, currentUser.require());
        ra.addFlashAttribute("success", "Đã chuyển " + u.getEmail() + " sang vai trò " + u.getRole().getLabel() + ".");
        return "redirect:/admin/nguoi-dung";
    }

    @PostMapping("/nguoi-dung/nhan-vien")
    public String createStaff(@jakarta.validation.Valid @org.springframework.web.bind.annotation.ModelAttribute("staffForm") StaffForm form,
                              org.springframework.validation.BindingResult result, Model model, RedirectAttributes ra) {
        if (!result.hasErrors()) userService.createStaff(form, result);
        if (result.hasErrors()) {
            form.setPassword(null);
            model.addAttribute("users", userRepo.findAllByOrderByCreatedAtDesc());
            model.addAttribute("section", "users");
            model.addAttribute("openStaffForm", true);
            return "admin/users";
        }
        ra.addFlashAttribute("success", "Đã tạo tài khoản nhân viên " + form.getEmail().trim().toLowerCase() + ".");
        return "redirect:/admin/nguoi-dung";
    }

    @PostMapping("/nguoi-dung/{id}/mat-khau-tam")
    public String resetPassword(@PathVariable Long id, RedirectAttributes ra) {
        String temp = userService.resetPassword(id, currentUser.require());
        ra.addFlashAttribute("tempPassword", temp);
        ra.addFlashAttribute("tempPasswordFor", userRepo.findById(id).map(u -> u.getEmail()).orElse(""));
        return "redirect:/admin/nguoi-dung";
    }

    @PostMapping("/nguoi-dung/{id}/khoa")
    public String toggleUser(@PathVariable Long id, RedirectAttributes ra) {
        userService.toggleEnabled(id, currentUser.require());
        ra.addFlashAttribute("success", "Đã cập nhật trạng thái tài khoản.");
        return "redirect:/admin/nguoi-dung";
    }
}
