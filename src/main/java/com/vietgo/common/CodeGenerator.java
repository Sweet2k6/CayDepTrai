package com.vietgo.common;

import java.security.SecureRandom;

/** Sinh ma dat cho ngau nhien, de doc (bo cac ky tu de nham 0/O, 1/I). */
public final class CodeGenerator {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeGenerator() {
    }

    /** Ma giao dich: GD + yyMMdd + 6 ky tu ngau nhien, vd GD261213K7P2QA. */
    public static String transactionCode(java.time.LocalDate day) {
        StringBuilder sb = new StringBuilder("GD").append(day.format(java.time.format.DateTimeFormatter.ofPattern("yyMMdd")));
        for (int i = 0; i < 6; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    public static String next(String prefix) {
        StringBuilder sb = new StringBuilder(prefix);
        for (int i = 0; i < 7; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
