package com.vietgo.train;

import com.vietgo.common.Fmt;
import com.vietgo.common.RefundQuote;
import com.vietgo.domain.Booking;
import com.vietgo.domain.TicketType;
import com.vietgo.strategy.TicketStrategy;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Chien luoc nghiep vu rieng cua VE TAU HOA. */
@Component
public class TrainTicketStrategy implements TicketStrategy {

    public static final int HOLD_MINUTES = 15;

    private final TrainRefundPolicy refundPolicy;

    public TrainTicketStrategy(TrainRefundPolicy refundPolicy) {
        this.refundPolicy = refundPolicy;
    }

    @Override
    public TicketType type() {
        return TicketType.TRAIN;
    }

    @Override
    public int holdMinutes() {
        return HOLD_MINUTES;
    }

    @Override
    public int salesCloseMinutes() {
        return TrainBookingValidator.SALES_CLOSE_MINUTES;
    }

    @Override
    public int maxSeatsPerBooking() {
        return TrainBookingValidator.MAX_PASSENGERS;
    }

    @Override
    public RefundQuote refundQuote(Booking booking, LocalDateTime now) {
        return refundPolicy.quote(booking, now);
    }

    @Override
    public List<String> policyHighlights() {
        return List.of(
                "Giá lũy tiến theo cự ly: " + TrainFareCalculator.TIER1_RATE + "đ/km cho " + TrainFareCalculator.TIER1_KM
                        + " km đầu, " + TrainFareCalculator.TIER2_RATE + "đ/km đến km " + Fmt.num(TrainFareCalculator.TIER2_KM)
                        + ", " + TrainFareCalculator.TIER3_RATE + "đ/km sau đó; nhân hệ số hạng toa và tầng giường.",
                "Phụ phí Lễ Tết +" + TrainFareCalculator.HOLIDAY_SURCHARGE_PERCENT + "%, cuối tuần (thứ Sáu – Chủ nhật) +"
                        + TrainFareCalculator.WEEKEND_SURCHARGE_PERCENT + "%.",
                "Giảm giá: trẻ em 6 – dưới 10 tuổi 25%, học sinh – sinh viên 10%, người từ 60 tuổi 15%; đặt trước từ "
                        + TrainFareCalculator.EARLY_BOOKING_DAYS + " ngày giảm thêm " + TrainFareCalculator.EARLY_BOOKING_PERCENT + "%.",
                "Bảo hiểm hành khách " + Fmt.vnd(TrainFareCalculator.INSURANCE_PER_PASSENGER) + "/khách, không hoàn khi hủy.",
                "Giữ chỗ " + HOLD_MINUTES + " phút; đóng bán trước giờ chạy " + salesCloseMinutes() + " phút; tối đa "
                        + maxSeatsPerBooking() + " vé/đơn.",
                "Hủy vé: trước " + TrainRefundPolicy.FULL_WINDOW_HOURS + " giờ phí " + TrainRefundPolicy.FEE_EARLY_PERCENT
                        + "%, từ " + TrainRefundPolicy.MIN_WINDOW_HOURS + " đến dưới " + TrainRefundPolicy.FULL_WINDOW_HOURS
                        + " giờ phí " + TrainRefundPolicy.FEE_LATE_PERCENT + "%, dưới " + TrainRefundPolicy.MIN_WINDOW_HOURS
                        + " giờ không nhận hủy; phí tối thiểu " + Fmt.vnd(TrainRefundPolicy.MIN_FEE_PER_TICKET) + "/vé.");
    }
}
