package com.vietgo.train;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Ban nhap dat ve tau luu trong session giua cac buoc.
 * Ve khu hoi: chieu di co returnDate; khi sang chieu ve, ban nhap moi giu chieu di trong outbound.
 */
public class TrainBookingDraft {

    public static final String SESSION_KEY = "TRAIN_DRAFT";

    private Long tripId;
    private List<String> seatKeys = new ArrayList<>();
    private TrainPassengerForm form;

    /** Ngay ve (chieu di cua ve khu hoi). */
    private LocalDate returnDate;
    /** Ban nhap chieu di da hoan tat (chi co o chieu ve). */
    private TrainBookingDraft outbound;

    public Long getTripId() {
        return tripId;
    }

    public void setTripId(Long tripId) {
        this.tripId = tripId;
    }

    public List<String> getSeatKeys() {
        return seatKeys;
    }

    public void setSeatKeys(List<String> seatKeys) {
        this.seatKeys = seatKeys;
    }

    public TrainPassengerForm getForm() {
        return form;
    }

    public void setForm(TrainPassengerForm form) {
        this.form = form;
    }

    public LocalDate getReturnDate() {
        return returnDate;
    }

    public void setReturnDate(LocalDate returnDate) {
        this.returnDate = returnDate;
    }

    public TrainBookingDraft getOutbound() {
        return outbound;
    }

    public void setOutbound(TrainBookingDraft outbound) {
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
