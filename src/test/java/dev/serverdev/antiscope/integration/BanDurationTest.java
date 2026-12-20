package dev.serverdev.antiscope.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BanDurationTest {

    @Test
    void parsesSingleAndCompoundUnits() {
        assertEquals(30L * 86_400_000L, BanDuration.parseMillis("30d"));
        assertEquals(2L * 3_600_000L + 30L * 60_000L, BanDuration.parseMillis("2h30m"));
        assertEquals(7L * 86_400_000L, BanDuration.parseMillis("1w"));
        assertEquals(45_000L, BanDuration.parseMillis("45s"));
    }

    @Test
    void emptyAndPermanentArePermanent() {
        assertEquals(0L, BanDuration.parseMillis(""));
        assertEquals(0L, BanDuration.parseMillis(null));
        assertEquals(0L, BanDuration.parseMillis("permanent"));
    }

    @Test
    void rejectsGarbage() {
        assertEquals(-1L, BanDuration.parseMillis("soon"));
        assertEquals(-1L, BanDuration.parseMillis("1x"));
        assertEquals(-1L, BanDuration.parseMillis("10d later"));
        assertFalse(BanDuration.isValid("nope"));
        assertTrue(BanDuration.isValid("10m"));
        assertTrue(BanDuration.isValid(""));
    }
}