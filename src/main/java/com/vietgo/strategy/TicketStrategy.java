package com.vietgo.strategy;

import com.vietgo.common.RefundQuote;
import com.vietgo.domain.Booking;
import com.vietgo.domain.TicketType;

import java.time.LocalDateTime;
import java.util.List;

/**
 * STRATEGY PATTERN cho tung loai phuong tien.
 *
 * BookingService (Context) khong viet "if tau ... else xe ..." cho cac quy tac khac nhau giua hai loai ve,
 * ma hoi TicketStrategyRegistry lay dung chien luoc theo TicketType roi goi qua interface nay.
 * Them loai ve moi (may bay, tau thuy) chi can them mot lop implements TicketStrategy
 * va danh dau @Component - khong sua code cu (nguyen ly Open/Closed).
 *
 * Phan tinh gia va kiem tra ho so hanh khach co du lieu dau vao khac nhau (toa/khoang vs ghe/diem don)
 * nen van nam trong *FareCalculator / *BookingValidator; strategy uy quyen cho cac lop do.
 */
public interface TicketStrategy {

    /** Loai ve ma chien luoc phu trach. */
    TicketType type();

    /** Thoi gian giu cho truoc khi phai thanh toan (phut). */
    int holdMinutes();

    /** Dong ban ve truoc gio khoi hanh bao nhieu phut. */
    int salesCloseMinutes();

    /** So cho toi da trong mot don. */
    int maxSeatsPerBooking();

    /** Mo soat ve truoc gio khoi hanh bao nhieu gio. */
    default int checkInOpenHours() {
        return 6;
    }

    /** Sau gio khoi hanh bao nhieu phut thi khong soat ve nua (phuong tien da chay). */
    default int checkInCloseAfterMinutes() {
        return 15;
    }

    /** Tinh phi huy va so tien hoan theo chinh sach rieng cua loai ve. */
    RefundQuote refundQuote(Booking booking, LocalDateTime now);

    /** Tom tat chinh sach (dung cho trang chinh sach va chatbot), sinh tu hang so trong code. */
    List<String> policyHighlights();
}
