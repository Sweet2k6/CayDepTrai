package com.vietgo.booking;

import com.vietgo.common.BusinessException;
import com.vietgo.domain.Booking;
import com.vietgo.domain.TicketType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Ma QR tren ve co chu ky HMAC: sua ma don trong chuoi QR se bi phat hien. */
class TicketSignerTest {

    private final TicketSigner signer = new TicketSigner("khoa-bi-mat-test");

    private Booking booking() {
        Booking b = new Booking();
        b.setCode("TH7K2M9QX");
        b.setTicketType(TicketType.TRAIN);
        b.setPassengerCount(2);
        return b;
    }

    @Test
    void payloadHopLeDocLaiDuocMaDon() {
        String qr = signer.payload(booking());
        assertTrue(qr.startsWith("VIETGO|TH7K2M9QX|TRAIN|2|"));
        assertEquals("TH7K2M9QX", signer.extractCode(qr));
    }

    @Test
    void suaMaDonTrongQrBiTuChoi() {
        String forged = signer.payload(booking()).replace("TH7K2M9QX", "TH7K2M9QY");
        assertThrows(BusinessException.class, () -> signer.extractCode(forged));
    }

    @Test
    void nhapTayMaDonVanDuoc() {
        assertEquals("TH7K2M9QX", signer.extractCode(" th7k2m9qx "));
    }
}
