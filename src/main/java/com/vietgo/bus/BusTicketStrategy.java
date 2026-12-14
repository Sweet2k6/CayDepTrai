package com.vietgo.bus;

import com.vietgo.common.Fmt;
import com.vietgo.common.RefundQuote;
import com.vietgo.domain.Booking;
import com.vietgo.domain.TicketType;
import com.vietgo.strategy.TicketStrategy;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Chien luoc nghiep vu rieng cua VE XE KHACH. */
@Component
public class BusTicketStrategy implements TicketStrategy {

    public static final int HOLD_MINUTES = 10;

    private final BusRefundPolicy refundPolicy;

    public BusTicketStrategy(BusRefundPolicy refundPolicy) {
        this.refundPolicy = refundPolicy;
    }

    @Override
    public TicketType type() {
        return TicketType.BUS;
    }

    @Override
    public int holdMinutes() {
        return HOLD_MINUTES;
    }

    @Override
    public int salesCloseMinutes() {
        return BusBookingValidator.SALES_CLOSE_MINUTES;
    }

    @Override
    public int maxSeatsPerBooking() {
        return BusBookingValidator.MAX_SEATS;
    }

    /** Xe khach co xe trung chuyen don tan noi nen mo soat ve som hon. */
    @Override
    public int checkInCloseAfterMinutes() {
        return 10;
    }

    @Override
    public RefundQuote refundQuote(Booking booking, LocalDateTime now) {
        return refundPolicy.quote(booking, now);
    }

    @Override
    public List<String> policyHighlights() {
        return List.of(
                "Giá động theo tỷ lệ lấp đầy: dưới " + BusFareCalculator.OCCUPANCY_MID + "% giữ giá gốc, "
                        + BusFareCalculator.OCCUPANCY_MID + "–" + (BusFareCalculator.OCCUPANCY_HIGH - 1) + "% +"
                        + BusFareCalculator.OCCUPANCY_MID_PERCENT + "%, từ " + BusFareCalculator.OCCUPANCY_HIGH + "% +"
                        + BusFareCalculator.OCCUPANCY_HIGH_PERCENT + "%.",
                "Giường/phòng tầng dưới +10%, hàng ghế VIP Limousine +15%.",
                "Phụ phí Lễ Tết +" + BusFareCalculator.HOLIDAY_SURCHARGE_PERCENT + "%, cuối tuần +"
                        + BusFareCalculator.WEEKEND_SURCHARGE_PERCENT + "%; trẻ em 5 – 11 tuổi giảm 30%; nhóm từ "
                        + BusFareCalculator.GROUP_MIN_SIZE + " khách giảm thêm " + BusFareCalculator.GROUP_DISCOUNT_PERCENT + "%.",
                "Hành lý miễn phí " + BusFareCalculator.FREE_LUGGAGE_KG + " kg/khách, vượt mức "
                        + Fmt.vnd(BusFareCalculator.LUGGAGE_FEE_PER_KG) + "/kg, tối đa " + BusFareCalculator.MAX_LUGGAGE_KG
                        + " kg/khách; đón tận nơi " + Fmt.vnd(BusFareCalculator.DOOR_PICKUP_FEE) + "/đơn.",
                "Giữ chỗ " + HOLD_MINUTES + " phút; đóng bán trước giờ xuất bến " + salesCloseMinutes() + " phút; tối đa "
                        + maxSeatsPerBooking() + " ghế/đơn.",
                "Hủy vé: trước " + BusRefundPolicy.FULL_WINDOW_HOURS + " giờ phí " + BusRefundPolicy.FEE_EARLY_PERCENT
                        + "%, từ " + BusRefundPolicy.MIN_WINDOW_HOURS + " đến dưới " + BusRefundPolicy.FULL_WINDOW_HOURS
                        + " giờ phí " + BusRefundPolicy.FEE_LATE_PERCENT + "%, dưới " + BusRefundPolicy.MIN_WINDOW_HOURS
                        + " giờ không nhận hủy; phí đón tận nơi không hoàn.");
    }
}
