package com.vietgo.common;

import com.vietgo.domain.FeeLine;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Quy tac chung cua ve khu hoi (ap dung cho ca tau hoa va xe khach):
 *  - Chieu ve duoc giam {@value #RETURN_DISCOUNT_PERCENT}% tren gia tung ve (khong giam phi dich vu).
 *  - Ngay ve khong truoc ngay di; chuyen ve phai khoi hanh sau gio den cua chuyen di.
 *  - Chieu ve phai dat dung so cho nhu chieu di (cung mot nhom hanh khach).
 */
public final class RoundTripRules {

    public static final int RETURN_DISCOUNT_PERCENT = 5;

    private RoundTripRules() {
    }

    /** Tra ve bang gia moi cua chieu ve sau khi tru uu dai khu hoi. */
    public static FareQuote applyReturnDiscount(FareQuote quote) {
        List<PassengerFare> fares = new ArrayList<>();
        long totalDiscount = 0;
        for (PassengerFare f : quote.getPassengers()) {
            long d = Money.percentOf(f.getFinalPrice(), RETURN_DISCOUNT_PERCENT);
            totalDiscount += d;
            fares.add(new PassengerFare(f.getSeatKey(), f.getSeatLabel(), f.getPassengerName(),
                    f.getPassengerTypeLabel(), f.getBasePrice(), f.getSurcharge(),
                    f.getDiscount() + d, f.getFinalPrice() - d));
        }
        if (totalDiscount == 0) return quote;

        List<FeeItem> items = new ArrayList<>(quote.getItems());
        items.add(new FeeItem("Ưu đãi vé khứ hồi – chiều về (−" + RETURN_DISCOUNT_PERCENT + "%)",
                -totalDiscount, FeeLine.DISCOUNT, "Áp dụng trên giá vé, không áp dụng cho phí dịch vụ"));
        return new FareQuote(fares, items, quote.getTotal() - totalDiscount);
    }

    public static void checkReturnDate(LocalDate departDate, LocalDate returnDate) {
        if (returnDate.isBefore(departDate)) {
            throw new BusinessException("Ngày về không được trước ngày đi.");
        }
    }

    public static void checkReturnAfterOutbound(LocalDateTime outboundArrival, LocalDateTime returnDeparture) {
        if (!returnDeparture.isAfter(outboundArrival)) {
            throw new BusinessException("Chuyến về phải khởi hành sau giờ đến của chuyến đi ("
                    + outboundArrival.format(DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")) + "). Vui lòng chọn chuyến muộn hơn.");
        }
    }

    public static void checkSameSeatCount(int outboundSeats, int returnSeats) {
        if (outboundSeats != returnSeats) {
            throw new BusinessException("Chiều về cần chọn đúng " + outboundSeats
                    + " chỗ, bằng số hành khách của chiều đi.");
        }
    }
}
