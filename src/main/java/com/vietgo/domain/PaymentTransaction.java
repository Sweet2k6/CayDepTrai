package com.vietgo.domain;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * Nhat ky giao dich tien (TransDetails): moi lan thanh toan / hoan tien sinh mot dong.
 * Dung de doi soat voi cong thanh toan va tinh doanh thu theo ngay ghi nhan.
 * Cong thanh toan trong do an la mo phong: he thong khong luu so the, chi luu ma giao dich.
 */
@Entity
@Table(name = "payment_transactions", indexes = @Index(name = "ix_txn_booking", columnList = "booking_id"))
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Ma giao dich duy nhat, vd GD261213A7K9P2. */
    @Column(name = "txn_code", nullable = false, unique = true, length = 20)
    private String txnCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Enumerated(EnumType.STRING)
    @Column(name = "txn_type", nullable = false, length = 10)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private PaymentMethod method;

    /** So tien (VND), luon duong; chieu tien xac dinh bang type. */
    @Column(nullable = false)
    private long amount;

    @Column(length = 255)
    private String note;

    /** Nguoi thuc hien: email khach hoac nhan vien. */
    @Column(name = "performed_by", length = 120)
    private String performedBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTxnCode() { return txnCode; }
    public void setTxnCode(String txnCode) { this.txnCode = txnCode; }
    public Booking getBooking() { return booking; }
    public void setBooking(Booking booking) { this.booking = booking; }
    public TransactionType getType() { return type; }
    public void setType(TransactionType type) { this.type = type; }
    public PaymentMethod getMethod() { return method; }
    public void setMethod(PaymentMethod method) { this.method = method; }
    public long getAmount() { return amount; }
    public void setAmount(long amount) { this.amount = amount; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getPerformedBy() { return performedBy; }
    public void setPerformedBy(String performedBy) { this.performedBy = performedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public boolean isRefund() { return type == TransactionType.REFUND; }
}
