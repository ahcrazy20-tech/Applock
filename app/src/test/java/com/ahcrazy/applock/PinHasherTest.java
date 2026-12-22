package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Tests for PBKDF2 hashing, legacy SHA-256 verification, migration flags, and PIN rules. */
public class PinHasherTest {

    @Test
    public void hashUsesVersionedPbkdf2Format() {
        String salt = PinHasher.newSalt();
        String hash = PinHasher.hash("1234", salt);
        assertNotNull(hash);
        assertTrue(hash.startsWith(PinHasher.PBKDF2_PREFIX + PinHasher.DEFAULT_ITERATIONS + "$"));
        assertFalse(PinHasher.needsRehash(hash));
    }

    @Test
    public void samePinAndSaltGiveTheSameHash() {
        String salt = PinHasher.newSalt();
        assertEquals(PinHasher.hashPbkdf2("1234", salt, 1000),
                PinHasher.hashPbkdf2("1234", salt, 1000));
    }

    @Test
    public void differentSaltGivesADifferentHash() {
        assertNotEquals(PinHasher.hashPbkdf2("1234", PinHasher.newSalt(), 1000),
                PinHasher.hashPbkdf2("1234", PinHasher.newSalt(), 1000));
    }

    @Test
    public void verifyAcceptsRightPinAndRejectsOthers() {
        String salt = PinHasher.newSalt();
        String hash = PinHasher.hash("4321", salt);
        assertNotNull(hash);
        assertTrue(PinHasher.verify("4321", salt, hash));
        assertFalse(PinHasher.verify("1234", salt, hash));
        assertFalse(PinHasher.verify("4321", PinHasher.newSalt(), hash));
        assertFalse(PinHasher.verify(null, salt, hash));
        assertFalse(PinHasher.verify("4321", salt, null));
    }

    @Test
    public void legacySha256HashVerifiesAndIsFlaggedForRehash() {
        String salt = PinHasher.newSalt();
        String legacy = PinHasher.hashLegacySha256("9876", salt);
        assertNotNull(legacy);
        assertTrue(PinHasher.verify("9876", salt, legacy));
        assertFalse(PinHasher.verify("1111", salt, legacy));
        assertTrue(PinHasher.needsRehash(legacy));
    }

    @Test
    public void lowerIterationPbkdf2IsFlaggedForRehash() {
        String salt = PinHasher.newSalt();
        String weak = PinHasher.hashPbkdf2("5678", salt, 1000);
        assertNotNull(weak);
        assertTrue(PinHasher.verify("5678", salt, weak));
        assertTrue(PinHasher.needsRehash(weak));
    }

    @Test
    public void pinMustBeFourToTwelveAsciiDigits() {
        assertFalse(PinHasher.isValidPin(null));
        assertFalse(PinHasher.isValidPin("123"));
        assertTrue(PinHasher.isValidPin("1234"));
        assertTrue(PinHasher.isValidPin("123456789012"));
        assertFalse(PinHasher.isValidPin("1234567890123"));
        assertFalse(PinHasher.isValidPin("12a4"));
    }

    @Test
    public void flagsPinsThatAreGuessedFirst() {
        for (String weak : new String[]{"0000", "1234", "98765", "12"}) {
            assertTrue(weak, PinHasher.isWeakPin(weak));
        }
        for (String fine : new String[]{"2580", "1224", "1357"}) {
            assertFalse(fine, PinHasher.isWeakPin(fine));
        }
    }
}
