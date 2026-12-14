package com.vietgo.repository;

import com.vietgo.domain.Booking;
import com.vietgo.domain.BookingStatus;
import com.vietgo.domain.TicketType;
import com.vietgo.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByCode(String code);

    boolean existsByCode(String code);

    /** Cac don cung nhom khu hoi (chieu di truoc, chieu ve sau). */
    List<Booking> findByGroupCodeOrderByIdAsc(String groupCode);

    List<Booking> findByUserOrderByCreatedAtDesc(User user);

    List<Booking> findByStatusAndHoldExpiresAtBefore(BookingStatus status, LocalDateTime time);

    List<Booking> findAllByOrderByCreatedAtDesc();

    long countByStatus(BookingStatus status);

    List<Booking> findTop20ByCheckedInAtAfterOrderByCheckedInAtDesc(LocalDateTime after);

    long countByCheckedInAtAfter(LocalDateTime after);

    long countByTicketTypeAndStatus(TicketType type, BookingStatus status);

    long countByTrainTripId(Long tripId);

    long countByBusTripId(Long tripId);

    @Query("select b from Booking b where b.paidAt is not null and b.paidAt >= :from")
    List<Booking> findPaidSince(@Param("from") LocalDateTime from);

    @Query("select b from Booking b where b.paidAt is not null")
    List<Booking> findAllPaid();

    /** So don dang giu cho (chua thanh toan, chua het han) cua mot khach - chong giu cho ao. */
    @Query("select count(b) from Booking b where b.user = :user and b.status = com.vietgo.domain.BookingStatus.HELD "
            + "and b.holdExpiresAt > :now")
    long countActiveHolds(@Param("user") User user, @Param("now") LocalDateTime now);

    /** Giay to tuy than da co ve con hieu luc tren cung chuyen tau (1 nguoi chi 1 cho / chuyen). */
    @Query("select t.idNumber from Ticket t where t.booking.trainTrip.id = :tripId and t.idNumber in :ids "
            + "and t.booking.status in (com.vietgo.domain.BookingStatus.HELD, com.vietgo.domain.BookingStatus.PAID)")
    List<String> findActiveIdNumbersOnTrain(@Param("tripId") Long tripId, @Param("ids") Collection<String> ids);

    @Query("select b from Booking b where b.trainTrip.id = :tripId and b.status in :statuses")
    List<Booking> findByTrainTripAndStatusIn(@Param("tripId") Long tripId,
                                            @Param("statuses") Collection<BookingStatus> statuses);

    @Query("select b from Booking b where b.busTrip.id = :tripId and b.status in :statuses")
    List<Booking> findByBusTripAndStatusIn(@Param("tripId") Long tripId,
                                          @Param("statuses") Collection<BookingStatus> statuses);
}
