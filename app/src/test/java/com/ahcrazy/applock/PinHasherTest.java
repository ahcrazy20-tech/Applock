package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Tests for the settings PIN hashing and validation rules. */
public class PinHasherTest {

    @Test
    public void samePinAndSaltGiveTheSameHash() {
        String salt = PinHasher.newSalt();
        assertEquals(PinHasher.hash("1234", salt), PinHasher.hash("1234", salt));
    }

    @Test
    public void differentSaltGivesADifferentHash() {
        assertNotEquals(PinHasher.hash("1234", PinHasher.newSalt()),
                PinHasher.hash("1234", PinHasher.newSalt()));
    }

    @Test
    public void verifyAcceptsTheRightPinAndRejectsOthers() {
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
    public void pinMustBeFourToTwelveDigits() {
        assertFalse(PinHasher.isValidPin(null));
        assertFalse(PinHasher.isValidPin("123"));
        assertTrue(PinHasher.isValidPin("1234"));
        assertTrue(PinHasher.isValidPin("123456789012"));
        assertFalse(PinHasher.isValidPin("1234567890123"));
        assertFalse(PinHasher.isValidPin("12a4"));
    }
}
