package com.ahcrazy.applock;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * Pure (Android-free) PIN hashing helpers so the settings PIN is never stored in clear text and the
 * rules can be unit tested on the JVM.
 */
public final class PinHasher {

    private static final int MIN_LENGTH = 4;
    private static final int MAX_LENGTH = 12;

    private PinHasher() {
    }

    /** Random salt, hex encoded, stored next to the hash. */
    public static String newSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return toHex(salt);
    }

    /** SHA-256 over salt + PIN, hex encoded. Returns null when hashing is unavailable. */
    public static String hash(String pin, String salt) {
        if (pin == null || salt == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes("UTF-8"));
            return toHex(digest.digest(pin.getBytes("UTF-8")));
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
            return null;
        }
    }

    public static boolean verify(String pin, String salt, String expectedHash) {
        if (pin == null || salt == null || expectedHash == null) {
            return false;
        }
        String actual = hash(pin, salt);
        return actual != null && constantTimeEquals(actual, expectedHash);
    }

    /** The PIN must be 4-12 digits. */
    public static boolean isValidPin(String pin) {
        if (pin == null) {
            return false;
        }
        int length = pin.length();
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (!Character.isDigit(pin.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(Character.forDigit((b >> 4) & 0xF, 16));
            builder.append(Character.forDigit(b & 0xF, 16));
        }
        return builder.toString();
    }
}
