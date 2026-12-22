package com.ahcrazy.applock;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Pure (Android-free) PIN hashing helpers so the settings/unlock PIN is never stored in clear text
 * and the rules can be unit tested on the JVM.
 *
 * New hashes use versioned PBKDF2WithHmacSHA256 ({@code pbkdf2_sha256$<iterations>$<hex>}).
 * Legacy single-pass SHA-256 hashes remain verifiable so existing users migrate transparently on
 * their next successful PIN verification.
 */
public final class PinHasher {

    static final int MIN_LENGTH = 4;
    static final int MAX_LENGTH = 12;

    public static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    public static final String PBKDF2_PREFIX = "pbkdf2_sha256$";
    public static final int DEFAULT_ITERATIONS = 120_000;
    private static final int KEY_LENGTH_BITS = 256;

    private PinHasher() {
    }

    /** Random 128-bit salt, hex encoded, stored next to the hash. */
    public static String newSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return toHex(salt);
    }

    /**
     * Hashes {@code pin} with {@code salt} using PBKDF2WithHmacSHA256 ({@value #DEFAULT_ITERATIONS}
     * iterations). Returns {@code null} when inputs are null or the algorithm is unavailable.
     */
    public static String hash(String pin, String salt) {
        return hashPbkdf2(pin, salt, DEFAULT_ITERATIONS);
    }

    /** Versioned PBKDF2WithHmacSHA256 hash with explicit iteration count (for testing/migration). */
    public static String hashPbkdf2(String pin, String salt, int iterations) {
        if (pin == null || salt == null || iterations <= 0) {
            return null;
        }
        char[] chars = pin.toCharArray();
        byte[] saltBytes = salt.getBytes(StandardCharsets.UTF_8);
        PBEKeySpec spec = new PBEKeySpec(chars, saltBytes, iterations, KEY_LENGTH_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
            byte[] derived = factory.generateSecret(spec).getEncoded();
            return PBKDF2_PREFIX + iterations + "$" + toHex(derived);
        } catch (GeneralSecurityException e) {
            return null;
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * Legacy single-pass SHA-256 hash. Kept solely to verify and transparently migrate older
     * stored hashes.
     */
    static String hashLegacySha256(String pin, String salt) {
        if (pin == null || salt == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            return toHex(digest.digest(pin.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    /**
     * Verifies {@code pin} against either a versioned PBKDF2 hash or a legacy SHA-256 hash using
     * constant-time comparison.
     */
    public static boolean verify(String pin, String salt, String expectedHash) {
        if (pin == null || salt == null || expectedHash == null) {
            return false;
        }
        if (expectedHash.startsWith(PBKDF2_PREFIX)) {
            int iterations = parsePbkdf2Iterations(expectedHash);
            if (iterations <= 0) {
                return false;
            }
            String actual = hashPbkdf2(pin, salt, iterations);
            return actual != null && constantTimeEquals(actual, expectedHash);
        }
        // Fallback: legacy single-pass SHA-256 hex digest.
        String legacyActual = hashLegacySha256(pin, salt);
        return legacyActual != null && constantTimeEquals(legacyActual, expectedHash);
    }

    /**
     * True when {@code storedHash} should be transparently upgraded to the current PBKDF2 format
     * and iteration count (e.g. legacy SHA-256 or lower iteration count).
     */
    public static boolean needsRehash(String storedHash) {
        if (storedHash == null || !storedHash.startsWith(PBKDF2_PREFIX)) {
            return true;
        }
        int iterations = parsePbkdf2Iterations(storedHash);
        return iterations < DEFAULT_ITERATIONS;
    }

    private static int parsePbkdf2Iterations(String storedHash) {
        int prefixLen = PBKDF2_PREFIX.length();
        int sep = storedHash.indexOf('$', prefixLen);
        if (sep <= prefixLen || sep >= storedHash.length() - 1) {
            return -1;
        }
        try {
            return Integer.parseInt(storedHash.substring(prefixLen, sep));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The PIN must be 4-12 ASCII digits. */
    public static boolean isValidPin(String pin) {
        if (pin == null) {
            return false;
        }
        int length = pin.length();
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /** True for PINs people guess first: one repeated digit, or a straight run such as 1234. */
    public static boolean isWeakPin(String pin) {
        if (!isValidPin(pin)) {
            return true;
        }
        int step = pin.charAt(1) - pin.charAt(0);
        if (step < -1 || step > 1) {
            return false;
        }
        for (int i = 2; i < pin.length(); i++) {
            if (pin.charAt(i) - pin.charAt(i - 1) != step) {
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
