package com.vietgo.common;

import com.vietgo.domain.FeeLine;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiem thu quy tac ve khu hoi: giam 5% chieu ve, rang buoc ngay/gio va so cho. */
class RoundTripRulesTest {

    private static FareQuote quote(long... finalPrices) {
        List<PassengerFare> fares = new ArrayList<>();
        List<FeeItem> items = new ArrayList<>();
        long sum = 0;
        for (int i = 0; i < finalPrices.length; i++) {
            fares.add(new PassengerFare("S" + i, "Chỗ " + i, "Khách " + i, "Người lớn",
                    finalPrices[i], 0, 0, finalPrices[i]));
            sum += finalPrices[i];
        }
        items.add(new FeeItem("Giá vé gốc", sum, FeeLine.BASE, null));
        // phi dich vu (bao hiem / hanh ly) khong duoc giam
        items.add(new FeeItem("Bảo hiểm", 2_000, FeeLine.SERVICE, null));
        return new FareQuote(fares, items, sum + 2_000);
    }

    @Test
    void returnDiscountIsFivePercentOfEachTicketRoundedToThousand() {
        FareQuote q = RoundTripRules.applyReturnDiscount(quote(645_000, 783_000));

        // 5% cua 645.000 = 32.250 -> 32.000 ; 5% cua 783.000 = 39.150 -> 39.000
        assertEquals(613_000, q.getPassengers().get(0).getFinalPrice());
        assertEquals(744_000, q.getPassengers().get(1).getFinalPrice());
        assertEquals(32_000, q.getPassengers().get(0).getDiscount());
        assertEquals(645_000 + 783_000 + 2_000 - 71_000, q.getTotal());
    }

    @Test
    void returnDiscountAddsOneDiscountLineAndKeepsServiceFees() {
        FareQuote q = RoundTripRules.applyReturnDiscount(quote(500_000));

        FeeItem last = q.getItems().get(q.getItems().size() - 1);
        assertEquals(FeeLine.DISCOUNT, last.getKind());
        assertEquals(-25_000, last.getAmount());
        assertTrue(last.getLabel().contains("khứ hồi"));
        assertEquals(2_000, q.sumOf(FeeLine.SERVICE));
    }

    @Test
    void zeroPriceTicketsAddNoDiscountLine() {
        FareQuote original = quote(0);
        assertSame(original, RoundTripRules.applyReturnDiscount(original));
    }

    @Test
    void returnDateMustNotBeBeforeDepartureDate() {
        LocalDate d = LocalDate.of(2027, 3, 9);
        assertDoesNotThrow(() -> RoundTripRules.checkReturnDate(d, d));
        assertDoesNotThrow(() -> RoundTripRules.checkReturnDate(d, d.plusDays(3)));
        assertThrows(BusinessException.class, () -> RoundTripRules.checkReturnDate(d, d.minusDays(1)));
    }

    @Test
    void returnTripMustLeaveAfterOutboundArrives() {
        LocalDateTime arrive = LocalDateTime.of(2027, 3, 10, 11, 55);
        assertDoesNotThrow(() -> RoundTripRules.checkReturnAfterOutbound(arrive, arrive.plusMinutes(1)));
        assertThrows(BusinessException.class, () -> RoundTripRules.checkReturnAfterOutbound(arrive, arrive));
        assertThrows(BusinessException.class, () -> RoundTripRules.checkReturnAfterOutbound(arrive, arrive.minusHours(2)));
    }

    @Test
    void returnLegMustHaveSameSeatCount() {
        assertDoesNotThrow(() -> RoundTripRules.checkSameSeatCount(3, 3));
        BusinessException e = assertThrows(BusinessException.class, () -> RoundTripRules.checkSameSeatCount(3, 2));
        assertTrue(e.getMessage().contains("3"));
    }
}
