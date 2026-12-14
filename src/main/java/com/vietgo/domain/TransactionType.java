package com.vietgo.domain;

/** Loai giao dich tien cua mot don: thu tien (thanh toan) hoac chi tien (hoan tien). */
public enum TransactionType {
    PAYMENT("Thanh toán"),
    REFUND("Hoàn tiền");

    private final String label;

    TransactionType(String label) { this.label = label; }

    public String getLabel() { return label; }
}
