package com.vietgo.domain;

import com.vietgo.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** May trang thai don dat ve: HELD -> PAID/CANCELLED/EXPIRED, PAID -> CANCELLED. */
class BookingStatusTest {

    @Test
    void chuyenTrangThaiHopLe() {
        assertTrue(BookingStatus.HELD.canTransitionTo(BookingStatus.PAID));
        assertTrue(BookingStatus.HELD.canTransitionTo(BookingStatus.EXPIRED));
        assertTrue(BookingStatus.HELD.canTransitionTo(BookingStatus.CANCELLED));
        assertTrue(BookingStatus.PAID.canTransitionTo(BookingStatus.CANCELLED));
    }

    @Test
    void chanChuyenTrangThaiTraiQuyTac() {
        assertFalse(BookingStatus.PAID.canTransitionTo(BookingStatus.HELD));
        assertFalse(BookingStatus.PAID.canTransitionTo(BookingStatus.EXPIRED));
        assertFalse(BookingStatus.EXPIRED.canTransitionTo(BookingStatus.PAID));
        assertFalse(BookingStatus.CANCELLED.canTransitionTo(BookingStatus.PAID));
        assertTrue(BookingStatus.CANCELLED.isFinal());
        assertTrue(BookingStatus.EXPIRED.isFinal());
    }

    @Test
    void bookingTransitionToNemLoiNghiepVu() {
        Booking b = new Booking();
        b.setCode("THTEST123");
        b.setStatus(BookingStatus.HELD);
        b.transitionTo(BookingStatus.EXPIRED);
        assertEquals(BookingStatus.EXPIRED, b.getStatus());
        assertThrows(BusinessException.class, () -> b.transitionTo(BookingStatus.PAID));
    }
}
