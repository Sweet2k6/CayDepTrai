package com.vietgo.booking;

import com.vietgo.bus.BusBookingValidator;
import com.vietgo.bus.BusFareCalculator;
import com.vietgo.bus.BusPassengerForm;
import com.vietgo.bus.BusPassengerItem;
import com.vietgo.common.BusinessException;
import com.vietgo.common.CodeGenerator;
import com.vietgo.common.FareQuote;
import com.vietgo.common.FeeItem;
import com.vietgo.common.NotFoundException;
import com.vietgo.common.PassengerFare;
import com.vietgo.common.Patterns;
import com.vietgo.common.RefundQuote;
import com.vietgo.common.RoundTripRules;
import com.vietgo.domain.Booking;
import com.vietgo.domain.BookingStatus;
import com.vietgo.domain.BusTrip;
import com.vietgo.domain.PaymentMethod;
import com.vietgo.domain.PaymentTransaction;
import com.vietgo.domain.TransactionType;
import com.vietgo.domain.SeatLock;
import com.vietgo.domain.Ticket;
import com.vietgo.domain.TicketType;
import com.vietgo.domain.TrainTrip;
import com.vietgo.domain.TripLeg;
import com.vietgo.domain.User;
import com.vietgo.repository.BookingRepository;
import com.vietgo.repository.PaymentTransactionRepository;
import com.vietgo.repository.SeatLockRepository;
import com.vietgo.strategy.TicketStrategy;
import com.vietgo.strategy.TicketStrategyRegistry;
import com.vietgo.bus.BusTicketStrategy;
import com.vietgo.train.TrainTicketStrategy;
import com.vietgo.train.TrainBookingValidator;
import com.vietgo.train.TrainFareCalculator;
import com.vietgo.train.TrainPassengerForm;
import com.vietgo.train.TrainPassengerItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Nghiep vu chung cua don dat ve: giu cho, thanh toan, huy, het han, soat ve.
 * - Phan tinh gia / validation duoc uy quyen cho *FareCalculator / *BookingValidator cua tung loai ve.
 * - Cac quy tac khac nhau giua tau va xe (thoi gian giu cho, hoan huy, soat ve) lay qua Strategy Pattern
 *   (TicketStrategyRegistry), khong viet if-else theo loai ve.
 * - Trang thai don chi doi qua Booking.transitionTo() (may trang thai).
 * - Moi ham ghi du lieu chay trong @Transactional(rollbackFor = Exception.class): loi o bat ky buoc nao
 *   se rollback toan bo (don, ve, dong phi, khoa ghe, giao dich).
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    /** Thoi gian giu cho cua tung loai ve (phut). */
    public static final int TRAIN_HOLD_MINUTES = TrainTicketStrategy.HOLD_MINUTES;
    public static final int BUS_HOLD_MINUTES = BusTicketStrategy.HOLD_MINUTES;

    /** Moi tai khoan toi da 4 don dang giu cho cung luc (chong giu cho ao, chiem ghe). */
    public static final int MAX_ACTIVE_HOLDS = 4;

    private final BookingRepository bookingRepo;
    private final SeatLockRepository lockRepo;
    private final TrainFareCalculator trainFare;
    private final TrainBookingValidator trainValidator;
    private final BusFareCalculator busFare;
    private final BusBookingValidator busValidator;
    private final PaymentTransactionRepository txnRepo;
    private final TicketStrategyRegistry strategies;

    public BookingService(BookingRepository bookingRepo, SeatLockRepository lockRepo,
                          TrainFareCalculator trainFare, TrainBookingValidator trainValidator,
                          BusFareCalculator busFare, BusBookingValidator busValidator,
                          PaymentTransactionRepository txnRepo, TicketStrategyRegistry strategies) {
        this.bookingRepo = bookingRepo;
        this.lockRepo = lockRepo;
        this.trainFare = trainFare;
        this.trainValidator = trainValidator;
        this.busFare = busFare;
        this.busValidator = busValidator;
        this.txnRepo = txnRepo;
        this.strategies = strategies;
    }

    public TicketStrategy strategy(TicketType type) {
        return strategies.of(type);
    }

    // ===================================================================
    //  TINH GIA (khong ghi database)
    // ===================================================================

    public FareQuote quoteTrain(TrainTrip trip, TrainPassengerForm form, LocalDateTime now) {
        List<TrainFareCalculator.PassengerInput> inputs = new ArrayList<>();
        for (TrainPassengerItem p : form.getPassengers()) {
            inputs.add(new TrainFareCalculator.PassengerInput(p.getSeatKey(),
                    Patterns.normalizeName(p.getFullName()), p.getType()));
        }
        return trainFare.quote(trip, inputs, now);
    }

    public FareQuote quoteBus(BusTrip trip, BusPassengerForm form, long occupied) {
        List<BusFareCalculator.PassengerInput> inputs = new ArrayList<>();
        for (BusPassengerItem p : form.getPassengers()) {
            inputs.add(new BusFareCalculator.PassengerInput(p.getSeatCode(),
                    Patterns.normalizeName(p.getFullName()), p.getType()));
        }
        int luggage = form.getLuggageKg() == null ? 0 : form.getLuggageKg();
        return busFare.quote(trip, inputs, occupied, luggage, form.isDoorPickup());
    }

    // ===================================================================
    //  GIU CHO
    // ===================================================================

    /** Bang gia chieu ve cua ve khu hoi tau (da tru uu dai khu hoi). */
    public FareQuote quoteTrainReturn(TrainTrip trip, TrainPassengerForm form, LocalDateTime now) {
        return RoundTripRules.applyReturnDiscount(quoteTrain(trip, form, now));
    }

    /** Bang gia chieu ve cua ve khu hoi xe (da tru uu dai khu hoi). */
    public FareQuote quoteBusReturn(BusTrip trip, BusPassengerForm form, long occupied) {
        return RoundTripRules.applyReturnDiscount(quoteBus(trip, form, occupied));
    }

    @Transactional(rollbackFor = Exception.class)
    public Booking holdTrain(User user, TrainTrip trip, TrainPassengerForm form, LocalDateTime now) {
        checkHoldLimit(user, now, 1);
        return createTrainBooking(user, trip, form, now, false);
    }

    /**
     * Giu cho ve khu hoi tau: ca hai chieu trong CUNG MOT giao dich.
     * Neu chieu nao bi mat cho thi khong chieu nao duoc giu. Tra ve don chieu di.
     */
    @Transactional(rollbackFor = Exception.class)
    public Booking holdTrainRoundTrip(User user, TrainTrip outTrip, TrainPassengerForm outForm,
                                      TrainTrip backTrip, TrainPassengerForm backForm, LocalDateTime now) {
        RoundTripRules.checkSameSeatCount(outForm.getPassengers().size(), backForm.getPassengers().size());
        RoundTripRules.checkReturnAfterOutbound(outTrip.getArrivalTime(), backTrip.getDepartureTime());
        checkHoldLimit(user, now, 2);
        Booking out = leg("Chiều đi", () -> createTrainBooking(user, outTrip, outForm, now, false));
        Booking back = leg("Chiều về", () -> createTrainBooking(user, backTrip, backForm, now, true));
        return linkRoundTrip(out, back);
    }

    @Transactional(rollbackFor = Exception.class)
    public Booking holdBusRoundTrip(User user, BusTrip outTrip, BusPassengerForm outForm,
                                    BusTrip backTrip, BusPassengerForm backForm, LocalDateTime now) {
        RoundTripRules.checkSameSeatCount(outForm.getPassengers().size(), backForm.getPassengers().size());
        RoundTripRules.checkReturnAfterOutbound(outTrip.getArrivalTime(), backTrip.getDepartureTime());
        checkHoldLimit(user, now, 2);
        Booking out = leg("Chiều đi", () -> createBusBooking(user, outTrip, outForm, now, false));
        Booking back = leg("Chiều về", () -> createBusBooking(user, backTrip, backForm, now, true));
        return linkRoundTrip(out, back);
    }

    /** Chong giu cho ao: moi khach chi duoc giu toi da MAX_ACTIVE_HOLDS don chua thanh toan. */
    private void checkHoldLimit(User user, LocalDateTime now, int newHolds) {
        long active = bookingRepo.countActiveHolds(user, now);
        if (active + newHolds > MAX_ACTIVE_HOLDS) {
            throw new BusinessException("Bạn đang có " + active + " đơn giữ chỗ chưa thanh toán. Mỗi tài khoản chỉ giữ tối đa "
                    + MAX_ACTIVE_HOLDS + " đơn cùng lúc – vui lòng thanh toán hoặc hủy bớt đơn cũ.");
        }
    }

    /** Gan ten chieu vao thong bao loi de khach biet chieu nao gap van de. */
    private Booking leg(String name, java.util.function.Supplier<Booking> action) {
        try {
            return action.get();
        } catch (BusinessException e) {
            throw new BusinessException(name + ": " + e.getMessage());
        }
    }

    private Booking linkRoundTrip(Booking out, Booking back) {
        out.setGroupCode(out.getCode());
        out.setTripLeg(TripLeg.OUTBOUND);
        back.setGroupCode(out.getCode());
        back.setTripLeg(TripLeg.RETURN);
        back.setHoldExpiresAt(out.getHoldExpiresAt());
        log.info("Ve khu hoi {}: chieu di {} + chieu ve {} ({}d)", out.getCode(), out.getCode(), back.getCode(),
                out.getTotalAmount() + back.getTotalAmount());
        return out;
    }

    private Booking createTrainBooking(User user, TrainTrip trip, TrainPassengerForm form, LocalDateTime now,
                                       boolean returnLeg) {
        trainValidator.checkTripOpen(trip, now);
        List<String> seats = form.getPassengers().stream().map(TrainPassengerItem::getSeatKey).toList();
        trainValidator.checkSeatSelection(trip, seats,
                new HashSet<>(lockRepo.findTaken(TicketType.TRAIN, trip.getId(), seats)));
        checkIdNotOnTrainAlready(trip, form);

        FareQuote quote = returnLeg ? quoteTrainReturn(trip, form, now) : quoteTrain(trip, form, now);

        Booking b = newBooking(user, TicketType.TRAIN, form.getContactName(), form.getContactPhone(),
                form.getContactEmail(), now.plusMinutes(strategies.of(TicketType.TRAIN).holdMinutes()));
        b.setTrainTrip(trip);
        for (int i = 0; i < form.getPassengers().size(); i++) {
            TrainPassengerItem p = form.getPassengers().get(i);
            PassengerFare f = quote.getPassengers().get(i);
            Ticket t = new Ticket();
            t.setSeatKey(p.getSeatKey());
            t.setSeatLabel(f.getSeatLabel());
            t.setPassengerName(Patterns.normalizeName(p.getFullName()));
            t.setPassengerType(p.getType().name());
            t.setPassengerTypeLabel(p.getType().getLabel());
            t.setIdNumber(p.getIdNumber());
            t.setBirthDate(p.getBirthDate());
            t.setStudentCardNo(p.getStudentCardNo());
            t.setBasePrice(f.getBasePrice());
            t.setFinalPrice(f.getFinalPrice());
            b.addTicket(t);
        }
        return persistWithLocks(b, quote, seats, trip.getId());
    }

    /**
     * Thuc te nganh duong sat: moi giay to tuy than chi duoc mot cho tren mot chuyen tau.
     * Chan truong hop mot nguoi dat nhieu don de "om" cho roi ban lai.
     */
    private void checkIdNotOnTrainAlready(TrainTrip trip, TrainPassengerForm form) {
        List<String> ids = form.getPassengers().stream().map(TrainPassengerItem::getIdNumber)
                .filter(Objects::nonNull).map(String::trim).filter(x -> !x.isEmpty()).toList();
        if (ids.isEmpty()) return;
        List<String> dup = bookingRepo.findActiveIdNumbersOnTrain(trip.getId(), ids);
        if (!dup.isEmpty()) {
            throw new BusinessException("Giấy tờ " + com.vietgo.common.Patterns.maskId(dup.get(0))
                    + " đã có vé còn hiệu lực trên tàu " + trip.getTrainCode()
                    + ". Mỗi hành khách chỉ được đặt một chỗ trên một chuyến tàu.");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Booking holdBus(User user, BusTrip trip, BusPassengerForm form, LocalDateTime now) {
        checkHoldLimit(user, now, 1);
        return createBusBooking(user, trip, form, now, false);
    }

    private Booking createBusBooking(User user, BusTrip trip, BusPassengerForm form, LocalDateTime now,
                                     boolean returnLeg) {
        busValidator.checkTripOpen(trip, now);
        List<String> seats = form.getPassengers().stream().map(BusPassengerItem::getSeatCode).toList();
        busValidator.checkSeatSelection(trip, seats,
                new HashSet<>(lockRepo.findTaken(TicketType.BUS, trip.getId(), seats)));

        long occupied = lockRepo.countByTicketTypeAndTripId(TicketType.BUS, trip.getId());
        FareQuote quote = returnLeg ? quoteBusReturn(trip, form, occupied) : quoteBus(trip, form, occupied);

        Booking b = newBooking(user, TicketType.BUS, form.getContactName(), form.getContactPhone(),
                form.getContactEmail(), now.plusMinutes(strategies.of(TicketType.BUS).holdMinutes()));
        b.setBusTrip(trip);
        if (form.isDoorPickup()) {
            b.setPickupPoint("Đón tận nơi");
            b.setPickupAddress(form.getPickupAddress().trim());
        } else {
            b.setPickupPoint(form.getPickupPoint());
        }
        b.setDropoffPoint(form.getDropoffPoint());
        b.setLuggageKg(form.getLuggageKg() == null ? 0 : form.getLuggageKg());
        b.setNote(form.getNote() == null || form.getNote().isBlank() ? null : form.getNote().trim());

        for (int i = 0; i < form.getPassengers().size(); i++) {
            BusPassengerItem p = form.getPassengers().get(i);
            PassengerFare f = quote.getPassengers().get(i);
            Ticket t = new Ticket();
            t.setSeatKey(p.getSeatCode());
            t.setSeatLabel(f.getSeatLabel());
            t.setPassengerName(Patterns.normalizeName(p.getFullName()));
            t.setPassengerType(p.getType().name());
            t.setPassengerTypeLabel(p.getType().getLabel());
            t.setPhone(p.getPhone());
            t.setBasePrice(f.getBasePrice());
            t.setFinalPrice(f.getFinalPrice());
            b.addTicket(t);
        }
        return persistWithLocks(b, quote, seats, trip.getId());
    }

    private Booking newBooking(User user, TicketType type, String contactName, String phone, String email,
                               LocalDateTime holdUntil) {
        Booking b = new Booking();
        String code;
        do {
            code = CodeGenerator.next(type.getCodePrefix());
        } while (bookingRepo.existsByCode(code));
        b.setCode(code);
        b.setUser(user);
        b.setTicketType(type);
        b.setStatus(BookingStatus.HELD);
        b.setContactName(Patterns.normalizeName(contactName));
        b.setContactPhone(Patterns.normalizePhone(phone));
        b.setContactEmail(email.trim().toLowerCase());
        b.setHoldExpiresAt(holdUntil);
        return b;
    }

    /** Luu don + khoa ghe. Rang buoc UNIQUE cua bang seat_locks chan dat trung ghe dong thoi. */
    private Booking persistWithLocks(Booking b, FareQuote quote, List<String> seats, Long tripId) {
        for (FeeItem item : quote.getItems()) {
            b.addFeeLine(item.getLabel(), item.getAmount(), item.getKind());
        }
        b.setPassengerCount(seats.size());
        b.setTotalAmount(quote.getTotal());
        Booking saved = bookingRepo.saveAndFlush(b);

        List<SeatLock> locks = new ArrayList<>();
        for (String seat : seats) {
            SeatLock l = new SeatLock();
            l.setTicketType(saved.getTicketType());
            l.setTripId(tripId);
            l.setSeatKey(seat);
            l.setBookingId(saved.getId());
            locks.add(l);
        }
        lockRepo.saveAllAndFlush(locks);
        log.info("Giu cho don {} ({} cho, {}d)", saved.getCode(), seats.size(), saved.getTotalAmount());
        return saved;
    }

    // ===================================================================
    //  TRA CUU
    // ===================================================================

    @Transactional(rollbackFor = Exception.class)
    public Booking getForUser(String code, User user) {
        Booking b = bookingRepo.findByCode(code).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn đặt vé"));
        if (!user.isInternal() && !b.getUser().getId().equals(user.getId())) {
            throw new NotFoundException("Không tìm thấy đơn đặt vé");
        }
        expireIfNeeded(b, LocalDateTime.now());
        return b;
    }

    @Transactional(rollbackFor = Exception.class)
    public Booking getByCode(String code) {
        Booking b = bookingRepo.findByCode(code).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn đặt vé"));
        expireIfNeeded(b, LocalDateTime.now());
        return b;
    }

    @Transactional(readOnly = true)
    public List<Booking> listForUser(User user) {
        return bookingRepo.findByUserOrderByCreatedAtDesc(user);
    }

    // ===================================================================
    //  THANH TOAN
    // ===================================================================

    /**
     * Thanh toan. Ve khu hoi: thanh toan ca hai chieu cung luc; neu mot chieu khong hop le
     * (het han, da khoi hanh...) thi khong chieu nao duoc thanh toan.
     */
    @Transactional(rollbackFor = Exception.class)
    public Booking pay(String code, User user, PaymentMethod method, LocalDateTime now) {
        Booking b = getForUser(code, user);
        if (method == null) {
            throw new BusinessException("Vui lòng chọn phương thức thanh toán.");
        }
        List<Booking> group = roundTripGroup(b);
        for (Booking g : group) {
            String who = group.size() > 1 ? g.getTripLeg().getLabel() + " – đơn " + g.getCode() : "Đơn " + g.getCode();
            if (g.getStatus() == BookingStatus.PAID) {
                throw new BusinessException(who + " đã được thanh toán trước đó.");
            }
            if (g.getStatus() == BookingStatus.EXPIRED) {
                throw new BusinessException(who + " đã hết thời gian giữ chỗ. Vui lòng đặt lại.");
            }
            if (g.getStatus() != BookingStatus.HELD) {
                throw new BusinessException(who + " không ở trạng thái chờ thanh toán.");
            }
            if (!now.isBefore(g.getDepartureTime())) {
                throw new BusinessException(who + ": phương tiện đã khởi hành, không thể thanh toán.");
            }
        }
        for (Booking g : group) {
            g.transitionTo(BookingStatus.PAID);
            g.setPaymentMethod(method);
            g.setPaidAt(now);
            g.setHoldExpiresAt(null);
            recordTransaction(g, TransactionType.PAYMENT, method, g.getTotalAmount(), user.getEmail(),
                    "Thanh toán đơn " + g.getCode() + " qua " + method.getLabel(), now);
            log.info("Thanh toan don {} bang {}", g.getCode(), method);
        }
        return b;
    }

    /** Cac don cung ve khu hoi voi don b (chieu di truoc). Don mot chieu: chi gom b. */
    @Transactional(rollbackFor = Exception.class)
    public List<Booking> roundTripGroup(Booking b) {
        if (b.getGroupCode() == null) return List.of(b);
        List<Booking> group = bookingRepo.findByGroupCodeOrderByIdAsc(b.getGroupCode());
        LocalDateTime now = LocalDateTime.now();
        group.forEach(g -> expireIfNeeded(g, now));
        return group;
    }

    /** Tong tien can thanh toan cua ca nhom (cac don dang giu cho). */
    public long groupHeldTotal(List<Booking> group) {
        return group.stream().filter(Booking::isHeld).mapToLong(Booking::getTotalAmount).sum();
    }

    // ===================================================================
    //  HUY / HOAN TIEN
    // ===================================================================

    public RefundQuote refundQuote(Booking b, LocalDateTime now) {
        return strategies.of(b.getTicketType()).refundQuote(b, now);
    }

    /** Khach huy: don dang giu cho -> huy mien phi; don da thanh toan -> theo chinh sach tung loai ve. */
    @Transactional(rollbackFor = Exception.class)
    public Booking cancelByCustomer(String code, User user, String reason, LocalDateTime now) {
        Booking b = getForUser(code, user);
        String cleanReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (cleanReason != null && cleanReason.length() > 255) cleanReason = cleanReason.substring(0, 255);

        if (b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.EXPIRED) {
            throw new BusinessException("Đơn " + code + " đã hủy hoặc đã hết hạn giữ chỗ.");
        }
        if (b.isCheckedIn()) {
            throw new BusinessException("Vé đã được soát lên " + (b.isTrain() ? "tàu" : "xe") + ", không thể hủy.");
        }
        if (b.getStatus() == BookingStatus.HELD) {
            // Ve khu hoi dang giu cho: huy ca hai chieu (mien phi)
            String why = cleanReason == null ? "Khách hủy giữ chỗ" : cleanReason;
            for (Booking g : roundTripGroup(b)) {
                if (g.isHeld()) markCancelled(g, now, 0, 0, why, user.getEmail());
            }
            return b;
        }
        RefundQuote q = refundQuote(b, now);
        if (!q.isAllowed()) {
            throw new BusinessException(q.getMessage());
        }
        markCancelled(b, now, q.getCancelFee(), q.getRefundAmount(),
                cleanReason == null ? "Khách yêu cầu hủy vé" : cleanReason, user.getEmail());
        return b;
    }

    /** Nha van hanh huy (vd: chuyen bi huy) -> hoan 100%. */
    @Transactional(rollbackFor = Exception.class)
    public Booking cancelByAdmin(String code, String reason, LocalDateTime now) {
        return cancelByOperator(code, reason, now, "Nhà vận hành");
    }

    /** Nhan vien / quan tri huy don (vd: chuyen bi huy, khach yeu cau tai quay) -> hoan 100%. */
    @Transactional(rollbackFor = Exception.class)
    public Booking cancelByOperator(String code, String reason, LocalDateTime now, String actor) {
        Booking b = bookingRepo.findByCode(code).orElseThrow(() -> new NotFoundException("Không tìm thấy đơn"));
        if (b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.EXPIRED) {
            throw new BusinessException("Đơn " + code + " đã hủy hoặc hết hạn.");
        }
        String why = reason == null || reason.isBlank() ? "Nhà vận hành hủy đơn – hoàn 100%" : reason.trim();
        if (b.getStatus() == BookingStatus.HELD) {
            // Khong de lai mot chieu khu hoi dang giu cho mot minh
            for (Booking g : roundTripGroup(b)) {
                if (g.isHeld()) markCancelled(g, now, 0, 0, why, actor);
            }
            return b;
        }
        if (b.isCheckedIn()) {
            throw new BusinessException("Đơn " + code + " đã soát vé, khách đã lên phương tiện – không thể hủy.");
        }
        markCancelled(b, now, 0, b.getTotalAmount(), why, actor);
        return b;
    }

    /**
     * Nha van hanh HUY CHUYEN (thoi tiet xau, su co ky thuat...): ngung ban va hoan 100% moi don
     * dang giu cho / da thanh toan cua chuyen. Tra ve so don bi anh huong.
     */
    @Transactional(rollbackFor = Exception.class)
    public int cancelAllOnTrip(TicketType type, Long tripId, String reason, LocalDateTime now, String actor) {
        EnumSet<BookingStatus> live = EnumSet.of(BookingStatus.HELD, BookingStatus.PAID);
        List<Booking> list = type == TicketType.TRAIN
                ? bookingRepo.findByTrainTripAndStatusIn(tripId, live)
                : bookingRepo.findByBusTripAndStatusIn(tripId, live);
        String why = reason == null || reason.isBlank() ? "Nhà vận hành hủy chuyến – hoàn 100%" : reason.trim();
        int n = 0;
        for (Booking b : list) {
            if (b.getStatus().isFinal() || b.isCheckedIn()) continue;
            long refund = b.isPaid() ? b.getTotalAmount() : 0;
            markCancelled(b, now, 0, refund, why, actor);
            n++;
        }
        log.info("Huy chuyen {} #{}: {} don duoc hoan", type, tripId, n);
        return n;
    }

    private void markCancelled(Booking b, LocalDateTime now, long fee, long refund, String reason, String actor) {
        b.transitionTo(BookingStatus.CANCELLED);
        b.setCancelledAt(now);
        b.setCancelFee(fee);
        b.setRefundAmount(refund);
        b.setCancelReason(reason);
        b.setHoldExpiresAt(null);
        lockRepo.deleteByBookingId(b.getId());
        if (refund > 0) {
            recordTransaction(b, TransactionType.REFUND, b.getPaymentMethod(), refund, actor,
                    "Hoàn tiền hủy đơn " + b.getCode() + (fee > 0 ? " (phí hủy " + com.vietgo.common.Fmt.vnd(fee) + ")" : ""), now);
        }
        log.info("Huy don {} - phi {} - hoan {}", b.getCode(), fee, refund);
    }

    // ===================================================================
    //  GIAO DICH (TransDetails)
    // ===================================================================

    private void recordTransaction(Booking b, TransactionType type, PaymentMethod method, long amount,
                                   String actor, String note, LocalDateTime now) {
        PaymentTransaction t = new PaymentTransaction();
        String code;
        do {
            code = CodeGenerator.transactionCode(now.toLocalDate());
        } while (txnRepo.existsByTxnCode(code));
        t.setTxnCode(code);
        t.setBooking(b);
        t.setType(type);
        t.setMethod(method);
        t.setAmount(amount);
        t.setPerformedBy(actor);
        t.setNote(note);
        t.setCreatedAt(now);
        txnRepo.save(t);
    }

    @Transactional(readOnly = true)
    public List<PaymentTransaction> transactions(Booking b) {
        return txnRepo.findByBookingOrderByCreatedAtAsc(b);
    }

    // ===================================================================
    //  SOAT VE (nhan vien)
    // ===================================================================

    /** Tra cuu don de soat ve (khong doi du lieu, chi kiem tra quyen xem). */
    @Transactional(rollbackFor = Exception.class)
    public Booking findForCheckIn(String code) {
        return getByCode(code);
    }

    /** Ly do khong the soat ve luc now, hoac null neu hop le. */
    public String checkInProblem(Booking b, LocalDateTime now) {
        TicketStrategy st = strategies.of(b.getTicketType());
        if (b.isCheckedIn()) {
            return "Vé đã được soát lúc " + b.getCheckedInAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM"))
                    + " bởi " + b.getCheckedInBy() + ". Không cho lên lần hai.";
        }
        switch (b.getStatus()) {
            case HELD: return "Đơn chưa thanh toán – không phải vé hợp lệ.";
            case CANCELLED: return "Vé đã hủy" + (b.getRefundAmount() > 0 ? " và đã hoàn tiền" : "") + ".";
            case EXPIRED: return "Đơn đã hết hạn giữ chỗ, không phải vé hợp lệ.";
            default: break;
        }
        LocalDateTime dep = b.getDepartureTime();
        if (now.isBefore(dep.minusHours(st.checkInOpenHours()))) {
            return "Chưa đến giờ soát vé: mở từ " + dep.minusHours(st.checkInOpenHours())
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")) + ".";
        }
        if (now.isAfter(dep.plusMinutes(st.checkInCloseAfterMinutes()))) {
            return "Phương tiện đã khởi hành quá " + st.checkInCloseAfterMinutes() + " phút, vé không còn giá trị soát.";
        }
        return null;
    }

    @Transactional(rollbackFor = Exception.class)
    public Booking checkIn(String code, User staff, LocalDateTime now) {
        Booking b = getByCode(code);
        String problem = checkInProblem(b, now);
        if (problem != null) throw new BusinessException(problem);
        b.setCheckedInAt(now);
        b.setCheckedInBy(staff.getFullName());
        log.info("Soat ve don {} boi {}", b.getCode(), staff.getEmail());
        return b;
    }

    // ===================================================================
    //  HET HAN GIU CHO
    // ===================================================================

    private void expireIfNeeded(Booking b, LocalDateTime now) {
        if (b.getStatus() == BookingStatus.HELD && b.getHoldExpiresAt() != null && !now.isBefore(b.getHoldExpiresAt())) {
            b.transitionTo(BookingStatus.EXPIRED);
            lockRepo.deleteByBookingId(b.getId());
            log.info("Don {} het han giu cho", b.getCode());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public int expireHolds(LocalDateTime now) {
        List<Booking> list = bookingRepo.findByStatusAndHoldExpiresAtBefore(BookingStatus.HELD, now);
        list.forEach(b -> expireIfNeeded(b, now));
        return list.size();
    }
}
