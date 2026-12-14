package com.vietgo.chatbot;

import com.vietgo.domain.TicketType;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trich xuat thuc the tu cau da chuan hoa (TextNorm): dia danh + vai tro di/den, ngay di,
 * so hanh khach, loai ve, ma don hang.
 * Cach lam dua tren tu dien va luat (rule-based), khong dung mo hinh ngon ngu ben ngoai
 * nen chay offline, ket qua du doan duoc va kiem thu duoc bang unit test.
 */
public final class EntityExtractor {

    /** Mot lan nhac toi dia danh: vi tri token bat dau, so token, vai tro ("from"/"to"/null). */
    public record PlaceHit(Place place, int start, int length, String role) {
    }

    private static final List<Place> PLACES = List.of(
            place("Hà Nội", "Hà Nội", "Hà Nội", "ha noi", "hn", "hanoi", "thu do"),
            place("Hải Phòng", null, "Hải Phòng", "hai phong"),
            place("Hạ Long", null, "Hạ Long", "ha long", "vinh ha long", "quang ninh", "halong"),
            place("Sa Pa", null, "Sa Pa", "sa pa", "sapa"),
            place("Ninh Bình", "Ninh Bình", "Ninh Bình", "ninh binh", "trang an"),
            place("Thanh Hóa", "Thanh Hóa", null, "thanh hoa", "sam son"),
            place("Vinh", "Vinh", "Vinh", "vinh", "nghe an", "tp vinh", "thanh pho vinh"),
            place("Đồng Hới", "Đồng Hới", null, "dong hoi", "quang binh", "phong nha"),
            place("Huế", "Huế", "Huế", "hue", "co do hue", "thua thien hue"),
            place("Đà Nẵng", "Đà Nẵng", "Đà Nẵng", "da nang", "danang"),
            place("Hội An", null, "Hội An", "hoi an", "pho co hoi an"),
            place("Quảng Ngãi", "Quảng Ngãi", null, "quang ngai"),
            place("Quy Nhơn", "Quy Nhơn (Diêu Trì)", "Quy Nhơn", "quy nhon", "dieu tri", "binh dinh", "ga dieu tri"),
            place("Nha Trang", "Nha Trang", "Nha Trang", "nha trang", "khanh hoa"),
            place("Đà Lạt", null, "Đà Lạt", "da lat", "dalat", "lam dong"),
            place("Buôn Ma Thuột", null, "Buôn Ma Thuột", "buon ma thuot", "buon me thuot", "bmt", "dak lak",
                    "daklak"),
            place("Phan Thiết", "Phan Thiết", "Phan Thiết", "phan thiet", "mui ne", "binh thuan"),
            place("Vũng Tàu", null, "Vũng Tàu", "vung tau", "ba ria vung tau"),
            place("TP. Hồ Chí Minh", "Sài Gòn", "TP. Hồ Chí Minh", "sai gon", "saigon", "sg", "tp hcm", "tphcm",
                    "hcm", "ho chi minh", "tp ho chi minh", "thanh pho ho chi minh", "ga sai gon", "hcmc"),
            place("Cần Thơ", null, "Cần Thơ", "can tho", "tay do"));

    /** Tu dung ngay truoc dia danh cho biet do la diem di. */
    private static final Set<String> FROM_WORDS = Set.of("tu", "khoi hanh", "xuat phat", "o", "dang o");
    /** Tu dung ngay truoc dia danh cho biet do la diem den. */
    private static final Set<String> TO_WORDS = Set.of("den", "toi", "ve", "ra", "vao", "sang", "di", "len",
            "xuong", "di den");
    /** Tu dem co the chen giua gioi tu va dia danh: "tu ga Ha Noi", "den thanh pho Hue". */
    private static final Set<String> FILLERS = Set.of("ga", "ben", "ben xe", "tp", "thanh pho", "tinh", "xe",
            "tau", "pho");

    private static final Map<String, DayOfWeek> WEEKDAYS = Map.ofEntries(
            Map.entry("thu 2", DayOfWeek.MONDAY), Map.entry("thu hai", DayOfWeek.MONDAY),
            Map.entry("t2", DayOfWeek.MONDAY),
            Map.entry("thu 3", DayOfWeek.TUESDAY), Map.entry("thu ba", DayOfWeek.TUESDAY),
            Map.entry("t3", DayOfWeek.TUESDAY),
            Map.entry("thu 4", DayOfWeek.WEDNESDAY), Map.entry("thu tu", DayOfWeek.WEDNESDAY),
            Map.entry("t4", DayOfWeek.WEDNESDAY),
            Map.entry("thu 5", DayOfWeek.THURSDAY), Map.entry("thu nam", DayOfWeek.THURSDAY),
            Map.entry("t5", DayOfWeek.THURSDAY),
            Map.entry("thu 6", DayOfWeek.FRIDAY), Map.entry("thu sau", DayOfWeek.FRIDAY),
            Map.entry("t6", DayOfWeek.FRIDAY),
            Map.entry("thu 7", DayOfWeek.SATURDAY), Map.entry("thu bay", DayOfWeek.SATURDAY),
            Map.entry("t7", DayOfWeek.SATURDAY),
            Map.entry("chu nhat", DayOfWeek.SUNDAY), Map.entry("cn", DayOfWeek.SUNDAY));

    private static final Pattern DMY = Pattern.compile("(?<![0-9])(\\d{1,2})[/\\-](\\d{1,2})(?:[/\\-](\\d{2,4}))?(?![0-9])");
    private static final Pattern NGAY_THANG = Pattern.compile("ngay (\\d{1,2}) thang (\\d{1,2})(?: nam (\\d{4}))?");
    private static final Pattern NGAY_N = Pattern.compile("(?:^| )ngay (\\d{1,2})(?: |$)");
    private static final Pattern N_DAYS_LATER = Pattern.compile("(\\d{1,2}) ngay (?:nua|toi|sau)");
    private static final Pattern PASSENGERS = Pattern.compile(
            "(?<![0-9/])(\\d{1,2}) (nguoi|khach|ve|cho|ghe|giuong|hanh khach|ban|thanh vien|nguoi lon|be|tre)(?: |$)");
    private static final Map<String, Integer> NUMBER_WORDS = Map.of("mot", 1, "hai", 2, "ba", 3, "bon", 4,
            "nam", 5, "sau", 6, "bay", 7, "tam", 8);
    private static final Pattern PASSENGER_WORDS = Pattern.compile(
            "(?:^| )(hai|ba|bon|nam|sau|bay|tam) (nguoi|khach|ve|cho|ghe|giuong)(?: |$)");
    private static final Pattern CODE = Pattern.compile("\\b((?:TH|XK)[A-Z2-9]{7})\\b");

    private EntityExtractor() {
    }

    private static Place place(String name, String station, String city, String... aliases) {
        return new Place(name, station, city, List.of(aliases));
    }

    public static List<Place> allPlaces() {
        return PLACES;
    }

    public static Optional<Place> byName(String name) {
        if (name == null) return Optional.empty();
        return PLACES.stream()
                .filter(p -> name.equals(p.name()) || name.equals(p.trainStation()) || name.equals(p.busCity()))
                .findFirst();
    }

    // ------------------------------------------------------------------ dia danh

    /**
     * Tim cac dia danh trong cau, uu tien alias dai (vd "vinh ha long" thang "vinh"),
     * khong cho hai alias chong lan len nhau; chap nhan go sai 1 ky tu voi ten dai >= 6 ky tu.
     */
    public static List<PlaceHit> places(String norm) {
        List<String> tok = TextNorm.tokens(norm);
        boolean[] used = new boolean[tok.size()];
        List<PlaceHit> hits = new ArrayList<>();

        record Alias(Place place, String[] words) {
        }
        List<Alias> aliases = new ArrayList<>();
        for (Place p : PLACES) for (String a : p.aliases()) aliases.add(new Alias(p, a.split(" ")));
        aliases.sort(Comparator.comparingInt((Alias a) -> -a.words().length)
                .thenComparingInt(a -> -String.join(" ", a.words()).length()));

        for (int pass = 0; pass < 2; pass++) { // pass 0: khop dung, pass 1: khop gan dung
            for (Alias a : aliases) {
                int n = a.words().length;
                String target = String.join(" ", a.words());
                for (int i = 0; i + n <= tok.size(); i++) {
                    if (anyUsed(used, i, n)) continue;
                    String window = String.join(" ", tok.subList(i, i + n));
                    boolean ok = pass == 0 ? window.equals(target)
                            : target.length() >= 6 && Math.abs(window.length() - target.length()) <= 1
                            && TextNorm.levenshtein(window, target) <= 1;
                    if (ok) {
                        for (int k = i; k < i + n; k++) used[k] = true;
                        hits.add(new PlaceHit(a.place(), i, n, null));
                    }
                }
            }
        }
        hits.sort(Comparator.comparingInt(PlaceHit::start));
        // bo trung lap (cung mot noi nhac 2 lan lien tiep)
        List<PlaceHit> unique = new ArrayList<>();
        for (PlaceHit h : hits) {
            if (!unique.isEmpty() && unique.get(unique.size() - 1).place().equals(h.place())) continue;
            unique.add(h);
        }
        return assignRoles(tok, unique);
    }

    private static boolean anyUsed(boolean[] used, int from, int n) {
        for (int k = from; k < from + n; k++) if (used[k]) return true;
        return false;
    }

    private static List<PlaceHit> assignRoles(List<String> tok, List<PlaceHit> hits) {
        List<PlaceHit> res = new ArrayList<>();
        for (PlaceHit h : hits) {
            res.add(new PlaceHit(h.place(), h.start(), h.length(), roleBefore(tok, h.start())));
        }
        return res;
    }

    /** Doc nguoc toi da 3 token truoc dia danh de tim gioi tu chi huong (bo qua tu dem). */
    private static String roleBefore(List<String> tok, int start) {
        int i = start - 1;
        int skipped = 0;
        boolean skippedVehicle = false;
        while (i >= 0 && skipped <= 2) {
            String one = tok.get(i);
            String two = i >= 1 ? tok.get(i - 1) + " " + one : null;
            if (two != null && FROM_WORDS.contains(two)) return "from";
            if (two != null && TO_WORDS.contains(two)) return "to";
            if (FROM_WORDS.contains(one)) return "from";
            // "ve tau Ha Noi": "ve" o day la "vé" (tam ve) chu khong phai "về"
            if (one.equals("ve") && skippedVehicle) return null;
            if (TO_WORDS.contains(one)) return "to";
            if (two != null && FILLERS.contains(two)) {
                i -= 2;
            } else if (FILLERS.contains(one)) {
                if (one.equals("tau") || one.equals("xe")) skippedVehicle = true;
                i -= 1;
            } else {
                return null;
            }
            skipped++;
        }
        return null;
    }

    // ------------------------------------------------------------------ ngay di

    /** Doc ngay di tu cau; tra ve null neu cau khong nhac toi ngay. */
    public static LocalDate date(String norm, LocalDate today) {
        String s = " " + norm + " ";
        Matcher m = NGAY_THANG.matcher(norm);
        if (m.find()) return build(today, m.group(1), m.group(2), m.group(3));
        m = DMY.matcher(norm);
        if (m.find()) {
            LocalDate d = build(today, m.group(1), m.group(2), m.group(3));
            if (d != null) return d;
        }
        if (s.contains(" hom nay ") || s.contains(" toi nay ") || s.contains(" chieu nay ")
                || s.contains(" sang nay ") || s.contains(" trua nay ") || s.contains(" bay gio ")) {
            return today;
        }
        if (s.contains(" ngay kia ") || s.contains(" ngay mot ") || s.contains(" mot kia ")) return today.plusDays(2);
        if (s.contains(" ngay mai ") || s.contains(" mai ") && !s.contains(" mai linh ") && !s.contains(" mai chau ")
                && !s.contains(" ngay mai kia ")) {
            return today.plusDays(1);
        }
        m = N_DAYS_LATER.matcher(norm);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n <= 60) return today.plusDays(n);
        }
        boolean nextWeek = s.contains(" tuan sau ") || s.contains(" tuan toi ");
        if (s.contains(" cuoi tuan ")) {
            LocalDate sat = today.getDayOfWeek() == DayOfWeek.SATURDAY ? today
                    : today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY));
            if (today.getDayOfWeek() == DayOfWeek.SUNDAY && !nextWeek) return today;
            return nextWeek ? sat.plusWeeks(1) : sat;
        }
        for (Map.Entry<String, DayOfWeek> e : WEEKDAYS.entrySet()) {
            if (s.contains(" " + e.getKey() + " ")) {
                LocalDate d = today.getDayOfWeek() == e.getValue() ? today
                        : today.with(TemporalAdjusters.next(e.getValue()));
                if (nextWeek) {
                    // "thu 6 tuan sau" = thu 6 cua tuan ke tiep
                    LocalDate mondayNext = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
                    d = mondayNext.with(TemporalAdjusters.nextOrSame(e.getValue()));
                }
                return d;
            }
        }
        if (nextWeek) return today.plusDays(7);
        m = NGAY_N.matcher(norm);
        if (m.find()) {
            int day = Integer.parseInt(m.group(1));
            if (day >= 1 && day <= 31) {
                LocalDate d = safeDate(today.getYear(), today.getMonthValue(), day);
                if (d == null || d.isBefore(today)) {
                    LocalDate nm = today.plusMonths(1);
                    d = safeDate(nm.getYear(), nm.getMonthValue(), day);
                }
                return d;
            }
        }
        return null;
    }

    private static LocalDate build(LocalDate today, String dd, String mm, String yy) {
        int day = Integer.parseInt(dd);
        int month = Integer.parseInt(mm);
        if (month < 1 || month > 12 || day < 1 || day > 31) return null;
        if (yy != null) {
            int y = Integer.parseInt(yy);
            if (y < 100) y += 2000;
            return safeDate(y, month, day);
        }
        LocalDate d = safeDate(today.getYear(), month, day);
        if (d != null && d.isBefore(today)) d = safeDate(today.getYear() + 1, month, day);
        return d;
    }

    private static LocalDate safeDate(int y, int m, int d) {
        try {
            return LocalDate.of(y, m, d);
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ khac

    /** So hanh khach ("2 nguoi", "ba ve"); null neu khong nhac toi. */
    public static Integer passengers(String norm) {
        Matcher m = PASSENGERS.matcher(norm);
        if (m.find()) return Integer.parseInt(m.group(1));
        m = PASSENGER_WORDS.matcher(norm);
        if (m.find()) return NUMBER_WORDS.get(m.group(1));
        return null;
    }

    /** Loai ve khach nhac toi: tau hoa / xe khach; null neu khong ro. */
    public static TicketType ticketType(String norm) {
        boolean train = has(norm, "tau hoa", "tau", "duong sat", "ve tau", "toa", "khoang", "giuong tau",
                "ngoi mem", "ngoi cung", "se1", "se3", "se5", "se7", "tn1", "tau thong nhat");
        boolean bus = has(norm, "xe khach", "xe", "o to", "oto", "bus", "limousine", "nha xe", "xe giuong nam",
                "cabin", "ben xe", "phong nam", "xe ghe", "xe limo", "limo");
        if (train == bus) return null;
        return train ? TicketType.TRAIN : TicketType.BUS;
    }

    /** Ma don VietGo: TH (tau) hoac XK (xe) + 7 ky tu. */
    public static String bookingCode(String raw) {
        if (raw == null) return null;
        Matcher m = CODE.matcher(raw.toUpperCase());
        return m.find() ? m.group(1) : null;
    }

    /** Cau co chua it nhat mot cum tu (theo ranh gioi tu). */
    public static boolean has(String norm, String... phrases) {
        for (String p : phrases) if (TextNorm.containsPhrase(norm, p)) return true;
        return false;
    }
}
