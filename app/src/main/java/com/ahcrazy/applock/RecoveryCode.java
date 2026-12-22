package com.ahcrazy.applock;

import java.security.SecureRandom;
import java.util.Locale;

/** One-time-displayed code (about 78 random bits) that lets the owner choose a new PIN. */
final class RecoveryCode {

    /** No 0/O, 1/I/L or U, so the code survives being written on paper. */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int LENGTH = 16;
    private static final int GROUP = 4;

    private RecoveryCode() {
    }

    static String generate() {
        SecureRandom random = new SecureRandom();
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) {
            if (i > 0 && i % GROUP == 0) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    /** Ignores case, spaces and dashes typed by the user. */
    static String normalize(String typed) {
        return typed == null ? "" : typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }
}
