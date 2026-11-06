package com.vietgo.bus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Ban nhap dat ve xe luu trong session giua cac buoc.
 * Ve khu hoi: chieu di co returnDate; khi sang chieu ve, ban nhap moi giu chieu di trong outbound.
 */
public class BusBookingDraft {

    public static final String SESSION_KEY = "BUS_DRAFT";

    private Long tripId;
    private List<String> seatCodes = new ArrayList<>();
    private BusPassengerForm form;

    /** Ngay ve (chieu di cua ve khu hoi). */
    private LocalDate returnDate;
    /** Ban nhap chieu di da hoan tat (chi co o chieu ve). */
    private BusBookingDraft outbound;

    public Long getTripId() {
        return tripId;
    }

    public void setTripId(Long tripId) {
        this.tripId = tripId;
    }

    public List<String> getSeatCodes() {
        return seatCodes;
    }

    public void setSeatCodes(List<String> seatCodes) {
        this.seatCodes = seatCodes;
    }

    public BusPassengerForm getForm() {
        return form;
    }

    public void setForm(BusPassengerForm form) {
        this.form = form;
    }

    public LocalDate getReturnDate() {
        return returnDate;
    }

    public void setReturnDate(LocalDate returnDate) {
        this.returnDate = returnDate;
    }

    public BusBookingDraft getOutbound() {
        return outbound;
    }

    public void setOutbound(BusBookingDraft outbound) {
        this.outbound = outbound;
    }

    /** Dang dat chieu di cua ve khu hoi. */
    public boolean isRoundTripOutbound() {
        return returnDate != null && outbound == null;
    }

    /** Dang dat chieu ve cua ve khu hoi. */
    public boolean isReturnLeg() {
        return outbound != null;
    }
}
