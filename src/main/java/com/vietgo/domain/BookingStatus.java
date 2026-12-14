package com.vietgo.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Trang thai don dat ve - may trang thai (State Machine) mot chieu:
 *
 *   HELD (giu cho) --thanh toan--> PAID --huy/hoan--> CANCELLED
 *        |--het han giu cho------> EXPIRED
 *        |--khach / nhan vien huy-> CANCELLED
 *
 * CANCELLED va EXPIRED la trang thai ket thuc, khong the chuyen tiep.
 */
public enum BookingStatus {
    HELD("Đang giữ chỗ", "held"),
    PAID("Đã thanh toán", "paid"),
    CANCELLED("Đã hủy", "cancelled"),
    EXPIRED("Hết hạn giữ chỗ", "expired");

    private final String label;
    private final String css;

    BookingStatus(String label, String css) {
        this.label = label;
        this.css = css;
    }

    public String getLabel() { return label; }
    public String getCss() { return css; }

    /** Cac trang thai duoc phep chuyen toi tu trang thai hien tai. */
    public Set<BookingStatus> nextStates() {
        return switch (this) {
            case HELD -> EnumSet.of(PAID, CANCELLED, EXPIRED);
            case PAID -> EnumSet.of(CANCELLED);
            case CANCELLED, EXPIRED -> EnumSet.noneOf(BookingStatus.class);
        };
    }

    public boolean canTransitionTo(BookingStatus next) {
        return next != null && nextStates().contains(next);
    }

    public boolean isFinal() {
        return nextStates().isEmpty();
    }
}
