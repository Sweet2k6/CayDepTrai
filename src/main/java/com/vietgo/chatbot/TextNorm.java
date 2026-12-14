package com.vietgo.chatbot;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Chuan hoa cau hoi tieng Viet de so khop khong phu thuoc dau, hoa thuong, dau cau:
 * "Giữ chỗ được BAO LÂU vậy???" -> "giu cho duoc bao lau vay".
 * Nguoi dung go khong dau (rat pho bien khi chat) van hieu duoc.
 */
public final class TextNorm {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NOT_WORD = Pattern.compile("[^a-z0-9/:\\-]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private TextNorm() {
    }

    public static String normalize(String text) {
        if (text == null) return "";
        String s = text.toLowerCase().replace('đ', 'd').replace('Đ', 'd');
        s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        s = s.replace("->", " den ").replace("→", " den ");
        s = NOT_WORD.matcher(s).replaceAll(" ");
        // dau gach giua hai tu (Ha Noi - Hue) coi nhu khoang trang, giu lai trong ngay 12-12
        s = s.replaceAll("(?<![0-9])-|-(?![0-9])", " ");
        return SPACES.matcher(s).replaceAll(" ").trim();
    }

    public static List<String> tokens(String normalized) {
        if (normalized.isEmpty()) return List.of();
        return Arrays.asList(normalized.split(" "));
    }

    /** Cum tu (da chuan hoa) co xuat hien tron ven trong cau (theo ranh gioi tu). */
    public static boolean containsPhrase(String normalizedText, String normalizedPhrase) {
        return (" " + normalizedText + " ").contains(" " + normalizedPhrase + " ");
    }

    /** Vi tri bat dau (theo ky tu) cua cum tu trong cau da chuan hoa, -1 neu khong co. */
    public static int indexOfPhrase(String normalizedText, String normalizedPhrase) {
        int i = (" " + normalizedText + " ").indexOf(" " + normalizedPhrase + " ");
        return i < 0 ? -1 : i;
    }

    /** Khoang cach chinh sua Levenshtein - chap nhan loi go nho (vd "da nag" ~ "da nang"). */
    public static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
