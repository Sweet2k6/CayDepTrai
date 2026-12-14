package com.vietgo.repository;

import com.vietgo.domain.Booking;
import com.vietgo.domain.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    List<PaymentTransaction> findByBookingOrderByCreatedAtAsc(Booking booking);

    boolean existsByTxnCode(String txnCode);

    List<PaymentTransaction> findTop50ByOrderByCreatedAtDesc();
}
