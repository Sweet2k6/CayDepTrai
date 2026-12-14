package com.vietgo.chatbot;

import com.vietgo.bus.BusRefundPolicy;
import com.vietgo.bus.BusTicketStrategy;
import com.vietgo.domain.TicketType;
import com.vietgo.strategy.TicketStrategyRegistry;
import com.vietgo.train.TrainRefundPolicy;
import com.vietgo.train.TrainTicketStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Kiem thu bo hieu ngon ngu cua chatbot: chuan hoa, dia danh, ngay, y dinh. */
class ChatbotNluTest {

    /** Chu nhat 13/12/2026. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    private final KnowledgeBase kb = new KnowledgeBase(new TicketStrategyRegistry(List.of(
            new TrainTicketStrategy(new TrainRefundPolicy()), new BusTicketStrategy(new BusRefundPolicy()))));

    @Test
    void normalizeBoDauVaKyTuThua() {
        assertEquals("giu cho duoc bao lau vay", TextNorm.normalize("Giữ chỗ được BAO LÂU vậy???"));
        assertEquals("ha noi hue", TextNorm.normalize("Hà Nội - Huế"));
        assertEquals("di 12/12", TextNorm.normalize("đi 12/12"));
        assertEquals("ha noi den hue", TextNorm.normalize("Hà Nội -> Huế"));
    }

    @Test
    void nhanDienDiaDanhVaVaiTro() {
        var hits = EntityExtractor.places(TextNorm.normalize("Tôi muốn đi từ Sài Gòn ra Hà Nội"));
        assertEquals(2, hits.size());
        assertEquals("TP. Hồ Chí Minh", hits.get(0).place().name());
        assertEquals("from", hits.get(0).role());
        assertEquals("Hà Nội", hits.get(1).place().name());
        assertEquals("to", hits.get(1).role());
    }

    @Test
    void veTauKhongBiHieuNhamLaVe() {
        var hits = EntityExtractor.places(TextNorm.normalize("vé tàu Hà Nội Huế"));
        assertEquals(2, hits.size());
        assertNull(hits.get(0).role(), "'vé tàu Hà Nội' khong phai 'về Hà Nội'");
    }

    @Test
    void aliasDaiDuocUuTienVaChapNhanGoSai() {
        var hits = EntityExtractor.places("xe vinh ha long");
        assertEquals(1, hits.size());
        assertEquals("Hạ Long", hits.get(0).place().name());
        assertEquals("Đà Nẵng", EntityExtractor.places("tau di da nag").get(0).place().name());
        assertEquals("Quy Nhơn (Diêu Trì)", EntityExtractor.places("ga dieu tri").get(0).place().trainStation());
    }

    @Test
    void daLatKhongCoGaTau() {
        Place dl = EntityExtractor.byName("Đà Lạt").orElseThrow();
        assertFalse(dl.hasTrain());
        assertTrue(dl.hasBus());
    }

    @ParameterizedTest
    @CsvSource({
            "hom nay, 2026-12-13",
            "ngay mai, 2026-12-14",
            "mai di hue, 2026-12-14",
            "ngay kia, 2026-12-15",
            "thu 7, 2026-12-19",
            "thu 2 tuan sau, 2026-12-14",
            "thu 6 tuan sau, 2026-12-18",
            "cuoi tuan, 2026-12-13",
            "20/12, 2026-12-20",
            "5/1, 2027-01-05",
            "ngay 25 thang 12, 2026-12-25",
            "3 ngay nua, 2026-12-16"
    })
    void docNgayDi(String text, String expected) {
        assertEquals(LocalDate.parse(expected), EntityExtractor.date(text, TODAY));
    }

    @Test
    void xeMaiLinhKhongPhaiNgayMai() {
        assertNull(EntityExtractor.date("xe mai linh", TODAY));
    }

    @Test
    void soKhachMaDonVaLoaiVe() {
        assertEquals(3, EntityExtractor.passengers("dat 3 ve tau"));
        assertEquals(2, EntityExtractor.passengers("cho hai nguoi"));
        assertEquals("TH7K2M9QX", EntityExtractor.bookingCode("kiem tra giup don th7k2m9qx voi"));
        assertNull(EntityExtractor.bookingCode("toi muon dat ve"));
        assertEquals(TicketType.TRAIN, EntityExtractor.ticketType("ve tau ha noi"));
        assertEquals(TicketType.BUS, EntityExtractor.ticketType("xe khach di da lat"));
        assertNull(EntityExtractor.ticketType("di hue"));
    }

    @ParameterizedTest
    @CsvSource({
            "Giữ chỗ được bao lâu?, hold_time",
            "Hủy vé tàu có mất phí không, refund",
            "hủy vé tàu trước 10 tiếng mất bao nhiêu phí?, refund",
            "vé tàu Hà Nội Huế giá bao nhiêu, price_formula",
            "tiền hoàn bao lâu thì về tài khoản, refund_time",
            "trẻ em 8 tuổi đi tàu giảm bao nhiêu, child",
            "sinh viên có được giảm giá không, student",
            "hành lý xe khách được bao nhiêu kg, luggage",
            "quên mật khẩu, forgot_password",
            "có bán vé máy bay không, unsupported",
            "thanh toán bằng momo được không, payment_methods",
            "đổi ngày đi được không, change_ticket",
            "vé khứ hồi có giảm không, round_trip",
            "xin chào, greeting",
            "cảm ơn nhé, thanks",
            "số hotline là gì, contact",
            "đăng ký tài khoản thế nào, register",
            "có đón tận nhà không, door_pickup",
            "mang chó lên xe được không, pets"
    })
    void nhanDienYDinh(String question, String intent) {
        var m = kb.best(TextNorm.normalize(question));
        assertTrue(m.isPresent(), "Khong hieu: " + question);
        assertEquals(intent, m.get().intent().id(), question);
    }

    @Test
    void cauTraLoiLayTuHangSoNghiepVu() {
        String text = kb.byId("hold_time").orElseThrow().answer()
                .apply(new KnowledgeBase.Ask("", null, false)).getText();
        assertTrue(text.contains(TrainTicketStrategy.HOLD_MINUTES + " phút"));
        assertTrue(text.contains(BusTicketStrategy.HOLD_MINUTES + " phút"));
    }

    @Test
    void tinhPhiHuyTheoSoGioKhachNoi() {
        String s = KnowledgeBase.refundByHours(new KnowledgeBase.Ask("huy ve tau truoc 10 tieng", TicketType.TRAIN, false));
        assertTrue(s.contains("phí " + TrainRefundPolicy.FEE_LATE_PERCENT + "%"), s);
        s = KnowledgeBase.refundByHours(new KnowledgeBase.Ask("huy ve xe truoc 1 tieng", TicketType.BUS, false));
        assertTrue(s.contains("không được hủy"), s);
    }

    @Test
    void cacKhoangCachChinhSua() {
        assertEquals(1, TextNorm.levenshtein("da nag", "da nang"));
        assertEquals(0, TextNorm.levenshtein("hue", "hue"));
    }
}
