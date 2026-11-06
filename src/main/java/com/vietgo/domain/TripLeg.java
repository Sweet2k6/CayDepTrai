package com.vietgo.domain;

/** Chieu cua mot don trong ve khu hoi (don mot chieu de null). */
public enum TripLeg {
    OUTBOUND("Chiều đi"),
    RETURN("Chiều về");

    private final String label;

    TripLeg(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
