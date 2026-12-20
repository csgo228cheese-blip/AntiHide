package dev.serverdev.antiscope.probe.sign;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ProbePositionTest {

    @Test
    void prefersConfiguredOffsetWhenFree() {
        int y = ProbePosition.chooseY(64, 0, 200, -3, yCandidate -> true);

        assertEquals(61, y);
    }

    @Test
    void walksAwayFromFeetUntilFree() {
        Set<Integer> free = Set.of(58);

        int y = ProbePosition.chooseY(64, 0, 200, -3, free::contains);

        assertEquals(58, y);
    }

    @Test
    void neverUsesFeetOrHead() {
        int y = ProbePosition.chooseY(64, 0, 200, 0, candidate -> true);

        assertNotEquals(64, y);
        assertNotEquals(65, y);
    }

    @Test
    void clampsToWorldHeight() {
        assertEquals(0, ProbePosition.chooseY(1, 0, 200, -10, candidate -> true));
        assertEquals(199, ProbePosition.chooseY(190, 0, 200, 10, candidate -> true));
    }

    @Test
    void fallsBackToClampedOffsetWhenNothingIsFree() {
        int y = ProbePosition.chooseY(64, 0, 200, -3, candidate -> false);

        assertEquals(61, y);
    }

    @Test
    void prefersBelowBeforeAbove() {
        Set<Integer> free = Set.of(61, 67);

        assertEquals(61, ProbePosition.chooseY(64, 0, 200, -3, free::contains));
    }
}