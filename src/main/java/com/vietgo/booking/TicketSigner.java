package com.vietgo.booking;

import com.vietgo.common.BusinessException;
import com.vietgo.domain.Booking;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Ky noi dung ma QR tren ve dien tu bang HMAC-SHA256 de chong lam gia ve.
 * Noi dung QR: VIETGO|<ma don>|<loai ve>|<so khach>|<chu ky 12 ky tu hex>
 * Nhan vien soat ve quet QR (may quet cam tay hoat dong nhu ban phim) -> he thong kiem tra chu ky
 * truoc khi tra cuu don. Ai tu tao QR voi ma don doan mo se khong co chu ky dung.
 */
@Component
public class TicketSigner {

    private static final String PREFIX = "VIETGO";

    private final byte[] secret;

    public TicketSigner(@Value("${app.ticket.secret:VietGo-Ticket-Secret-2026}") String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String payload(Booking b) {
        String body = PREFIX + "|" + b.getCode() + "|" + b.getTicketType().name() + "|" + b.getPassengerCount();
        return body + "|" + sign(body);
    }

    /**
     * Doc noi dung nguoi soat ve nhap: chap nhan chuoi QR day du (kiem tra chu ky)
     * hoac ma don go tay (nhan vien doi chieu CCCD). Tra ve ma don.
     */
    public String extractCode(String input) {
        if (input == null || input.isBlank()) {
            throw new BusinessException("Vui lòng quét mã QR hoặc nhập mã đơn.");
        }
        String s = input.trim();
        if (!s.toUpperCase().startsWith(PREFIX + "|")) {
            return s.toUpperCase();
        }
        String[] parts = s.split("\\|");
        if (parts.length != 5) {
            throw new BusinessException("Mã QR không đúng định dạng vé VietGo.");
        }
        String body = String.join("|", parts[0], parts[1], parts[2], parts[3]);
        if (!MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8),
                parts[4].getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException("Chữ ký mã QR không hợp lệ – vé có dấu hiệu bị làm giả.");
        }
        return parts[1].toUpperCase();
    }

    String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] h = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h).substring(0, 12).toUpperCase();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
