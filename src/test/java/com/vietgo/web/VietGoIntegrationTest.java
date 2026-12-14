package com.vietgo.web;

import com.vietgo.booking.BookingService;
import com.vietgo.common.BusinessException;
import com.vietgo.common.RefundQuote;
import com.vietgo.domain.Booking;
import com.vietgo.domain.BookingStatus;
import com.vietgo.domain.PaymentMethod;
import com.vietgo.domain.TicketType;
import com.vietgo.domain.TrainCoach;
import com.vietgo.domain.TrainPassengerType;
import com.vietgo.domain.TrainTrip;
import com.vietgo.domain.TransactionType;
import com.vietgo.domain.User;
import com.vietgo.repository.SeatLockRepository;
import com.vietgo.repository.TrainTripRepository;
import com.vietgo.repository.UserRepository;
import com.vietgo.train.TrainPassengerForm;
import com.vietgo.train.TrainPassengerItem;
import com.vietgo.train.TrainSeatLayout;
import com.vietgo.train.TrainService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * KIEM THU TICH HOP: khoi dong toan bo ung dung (Spring context + Spring Security + JPA tren H2 che do MSSQLServer)
 * va goi qua MockMvc / service that, khong gia lap tang nao.
 */
@SpringBootTest(properties = {"app.seed.days=4", "spring.main.lazy-initialization=false"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class VietGoIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired BookingService bookingService;
    @Autowired TrainService trainService;
    @Autowired TrainTripRepository trainRepo;
    @Autowired SeatLockRepository lockRepo;
    @Autowired UserRepository userRepo;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;

    // ------------------------------------------------------------ Phan quyen (RBAC)

    @Test
    void trangCongKhaiMoChoKhachVangLai() throws Exception {
        for (String url : new String[]{"/", "/tau-hoa", "/xe-khach", "/chinh-sach", "/tro-giup", "/dang-nhap", "/dang-ky"}) {
            mvc.perform(get(url)).andExpect(status().isOk());
        }
    }

    @Test
    void khachVangLaiBiChuyenVeTrangDangNhap() throws Exception {
        mvc.perform(get("/don-hang")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/dang-nhap"));
        mvc.perform(get("/admin")).andExpect(status().is3xxRedirection());
    }

    @Test
    void dangNhapDungVaSaiMatKhau() throws Exception {
        mvc.perform(formLogin("/dang-nhap").userParameter("email").user("khachhang@vietgo.vn").password("Khach@123"))
                .andExpect(authenticated());
        mvc.perform(formLogin("/dang-nhap").userParameter("email").user("khachhang@vietgo.vn").password("SaiMatKhau1"))
                .andExpect(unauthenticated());
    }

    @Test
    @WithUserDetails("khachhang@vietgo.vn")
    void khachHangKhongVaoDuocTrangQuanTri() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/soat-ve")).andExpect(status().isForbidden());
        mvc.perform(get("/don-hang")).andExpect(status().isOk());
    }

    @Test
    @WithUserDetails("nhanvien@vietgo.vn")
    void nhanVienSoatVeDuocNhungKhongQuanLyNguoiDungHayChuyen() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isOk());
        mvc.perform(get("/admin/soat-ve")).andExpect(status().isOk());
        mvc.perform(get("/admin/don-hang")).andExpect(status().isOk());
        mvc.perform(get("/admin/tau-hoa")).andExpect(status().isOk());
        mvc.perform(get("/admin/nguoi-dung")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/tau-hoa/moi")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/don-hang/THABCDEFG/huy").with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/admin/nguoi-dung/1/mat-khau-tam").with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    @WithUserDetails("admin@vietgo.vn")
    void quanTriVienVaoDuocMoiTrangQuanTri() throws Exception {
        mvc.perform(get("/admin/nguoi-dung")).andExpect(status().isOk());
        mvc.perform(get("/admin/tau-hoa/moi")).andExpect(status().isOk());
        mvc.perform(get("/admin/hoi-dap")).andExpect(status().isOk());
        // Khach quen mat khau: quan tri vien cap mat khau tam (du manh), CSDL chi luu ban bam BCrypt
        User ha = userRepo.findByEmailIgnoreCase("thuha@vietgo.vn").orElseThrow();
        var res = mvc.perform(post("/admin/nguoi-dung/{id}/mat-khau-tam", ha.getId()).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("tempPassword"))
                .andReturn();
        String temp = (String) res.getFlashMap().get("tempPassword");
        assertTrue(temp.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).{8,64}$"), temp);
        String hash = userRepo.findById(ha.getId()).orElseThrow().getPasswordHash();
        assertTrue(encoder.matches(temp, hash));
        assertFalse(encoder.matches("Khach@123", hash));
    }

    // ------------------------------------------------------------ Form, CSRF, PRG

    @Test
    void postKhongCoCsrfBiTuChoi() throws Exception {
        mvc.perform(post("/dang-ky").param("email", "a@b.vn")).andExpect(status().isForbidden());
    }

    @Test
    void dangKyLoiThiTraLaiFormDangKyHopLeThiRedirect303() throws Exception {
        mvc.perform(post("/dang-ky").with(csrf()).param("fullName", "").param("email", "khong-hop-le"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/register"))
                .andExpect(model().attributeHasFieldErrors("form", "fullName", "email"));

        mvc.perform(post("/dang-ky").with(csrf())
                        .param("fullName", "Trần Thị Kiểm Thử").param("email", "kiemthu.tichhop@vietgo.vn")
                        .param("phone", "0912345000").param("password", "KiemThu@123")
                        .param("confirmPassword", "KiemThu@123").param("agree", "true"))
                .andExpect(status().isSeeOther());
        assertTrue(userRepo.findByEmailIgnoreCase("kiemthu.tichhop@vietgo.vn").isPresent());
    }

    @Test
    void chatbotTraLoiPhiHuyTheoChinhSach() throws Exception {
        mvc.perform(post("/api/chatbot").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hủy vé tàu trước 30 tiếng mất bao nhiêu phí?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value(org.hamcrest.Matchers.containsString("10%")));
    }

    // ------------------------------------------------------------ Nghiep vu dat ve tren CSDL that

    private TrainTrip tripAfterDays(int days) {
        LocalDateTime from = LocalDateTime.now().plusDays(days);
        return trainRepo.findUpcoming(from).stream().filter(TrainTrip::isActive).findFirst()
                .orElseThrow(() -> new IllegalStateException("Khong co chuyen tau mau"));
    }

    private String freeSeat(TrainTrip trip) {
        Set<String> taken = trainService.takenSeats(trip.getId());
        for (TrainCoach c : trip.getCoaches()) {
            for (int s = 1; s <= c.getCoachType().getCapacity(); s++) {
                String key = TrainSeatLayout.key(c.getCoachNo(), s);
                if (!taken.contains(key)) return key;
            }
        }
        throw new IllegalStateException("Het cho");
    }

    private TrainPassengerForm form(String seat, String idNumber) {
        TrainPassengerForm f = new TrainPassengerForm();
        f.setContactName("Nguyễn Văn Kiểm");
        f.setContactPhone("0912345678");
        f.setContactEmail("khachhang@vietgo.vn");
        TrainPassengerItem p = new TrainPassengerItem();
        p.setSeatKey(seat);
        p.setFullName("Nguyễn Văn Kiểm");
        p.setType(TrainPassengerType.ADULT);
        p.setBirthDate(LocalDate.of(1995, 1, 1));
        p.setIdNumber(idNumber);
        f.getPassengers().add(p);
        return f;
    }

    @Test
    @Transactional // giong open-session-in-view cua controller; cuoi test tu rollback de khong ban du lieu mau
    void vongDoiDonVeTau_giuCho_thanhToan_huy_hoanTien() {
        User user = userRepo.findByEmailIgnoreCase("khachhang@vietgo.vn").orElseThrow();
        TrainTrip trip = tripAfterDays(2);
        String seat = freeSeat(trip);
        LocalDateTime now = LocalDateTime.now();

        Booking b = bookingService.holdTrain(user, trip, form(seat, "079095000111"), now);
        assertEquals(BookingStatus.HELD, b.getStatus());
        assertEquals(now.plusMinutes(15), b.getHoldExpiresAt());
        assertTrue(trainService.takenSeats(trip.getId()).contains(seat), "Cho phai bi khoa ngay khi giu");

        bookingService.pay(b.getCode(), user, PaymentMethod.E_WALLET, now.plusMinutes(1));
        Booking paid = bookingService.getByCode(b.getCode());
        assertEquals(BookingStatus.PAID, paid.getStatus());

        RefundQuote q = bookingService.refundQuote(paid, now.plusMinutes(2));
        assertTrue(q.isAllowed());
        assertEquals(10, q.getFeePercent(), "Con tren 24 gio: phi huy 10%");

        bookingService.cancelByCustomer(b.getCode(), user, "Đổi kế hoạch", now.plusMinutes(2));
        Booking cancelled = bookingService.getByCode(b.getCode());
        assertEquals(BookingStatus.CANCELLED, cancelled.getStatus());
        assertEquals(q.getRefundAmount(), cancelled.getRefundAmount());
        assertFalse(trainService.takenSeats(trip.getId()).contains(seat), "Huy xong phai nha cho");
        assertEquals(2, bookingService.transactions(cancelled).size());
        assertTrue(bookingService.transactions(cancelled).stream()
                .anyMatch(t -> t.getType() == TransactionType.REFUND && t.getAmount() == q.getRefundAmount()));
    }

    @Test
    @Transactional // giong open-session-in-view cua controller; cuoi test tu rollback de khong ban du lieu mau
    void haiDonCungMotChoThiDonSauBiTuChoi() {
        User user = userRepo.findByEmailIgnoreCase("khachhang@vietgo.vn").orElseThrow();
        TrainTrip trip = tripAfterDays(1);
        String seat = freeSeat(trip);
        LocalDateTime now = LocalDateTime.now();
        bookingService.holdTrain(user, trip, form(seat, "079095000222"), now);
        assertThrows(BusinessException.class,
                () -> bookingService.holdTrain(user, trip, form(seat, "079095000333"), now));
        assertEquals(1, lockRepo.findTaken(TicketType.TRAIN, trip.getId(), java.util.List.of(seat)).size());
    }

    @Test
    @Transactional // giong open-session-in-view cua controller; cuoi test tu rollback de khong ban du lieu mau
    void mangThaiDonKhongChoThanhToanDonDaHetHan() {
        User user = userRepo.findByEmailIgnoreCase("khachhang@vietgo.vn").orElseThrow();
        TrainTrip trip = tripAfterDays(3);
        String seat = freeSeat(trip);
        LocalDateTime now = LocalDateTime.now();
        Booking b = bookingService.holdTrain(user, trip, form(seat, "079095000444"), now);
        bookingService.expireHolds(now.plusMinutes(16));
        assertEquals(BookingStatus.EXPIRED, bookingService.getByCode(b.getCode()).getStatus());
        assertThrows(BusinessException.class,
                () -> bookingService.pay(b.getCode(), user, PaymentMethod.BANK_CARD, now.plusMinutes(17)));
    }
}
