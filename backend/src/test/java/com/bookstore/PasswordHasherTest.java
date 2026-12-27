package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.security.PasswordHasher;
import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    @Test
    void hashesWithLegacyCompatiblePbKdf2Format() {
        String hash = PasswordHasher.hash("s3cret!");
        assertTrue(hash.startsWith("pbkdf2$120000$"));
        assertEquals(4, hash.split("\\$").length);
        assertTrue(hash.length() <= 255, "fits user.password varchar(255)");
        assertFalse(hash.contains("s3cret!"));
        assertTrue(PasswordHasher.verify("s3cret!", hash));
        assertFalse(PasswordHasher.verify("wrong", hash));
        assertFalse(PasswordHasher.isLegacy(hash));
        assertNotEquals(hash, PasswordHasher.hash("s3cret!"), "random salt per hash");
    }

    @Test
    void verifiesDemoSeedHash() {
        String demoHash = "pbkdf2$120000$ZGVtby1zYWx0LTIwMjYhIQ==$CQGAmHOI/LXFSnyxhHjY8qUGDDkx6s567tg0NT2LZU4=";
        assertTrue(PasswordHasher.verify("demo123456", demoHash));
        assertFalse(PasswordHasher.verify("wrong-password", demoHash));
    }

    @Test
    void legacyPlaintextStillVerifiesForAutoUpgrade() {
        assertTrue(PasswordHasher.isLegacy("oldplain"));
        assertTrue(PasswordHasher.verify("oldplain", "oldplain"));
        assertFalse(PasswordHasher.verify("nope", "oldplain"));
        assertFalse(PasswordHasher.verify(null, "oldplain"));
        assertFalse(PasswordHasher.verify("x", null));
        assertFalse(PasswordHasher.verify("x", "pbkdf2$garbage"));
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash(""));
    }
}
