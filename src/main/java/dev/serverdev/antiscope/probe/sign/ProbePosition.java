package dev.serverdev.antiscope.probe.sign;

import java.util.function.IntPredicate;

/**
 * Pure vertical position selection for the phantom sign: the player's own column, near the
 * configured offset, never inside the player and never inside a block entity.
 */
public final class ProbePosition {

    private static final int MAX_SCAN = 24;

    private ProbePosition() {
    }

    /**
     * @param freeAt returns true when the column cell at that Y may host the phantom sign (air and
     *               no block entity)
     */
    public static int chooseY(int feetY, int minY, int maxY, int preferredOffset, IntPredicate freeAt) {
        int high = Math.max(minY, maxY - 1);
        int start = clamp(feetY + preferredOffset, minY, high);
        if (isForbidden(start, feetY)) {
            start = clamp(preferredOffset >= 0 ? feetY + 2 : feetY - 1, minY, high);
        }
        for (int distance = 0; distance <= MAX_SCAN; distance++) {
            int below = start - distance;
            if (below >= minY && !isForbidden(below, feetY) && freeAt.test(below)) {
                return below;
            }
            int above = start + distance;
            if (above <= high && above != below && !isForbidden(above, feetY) && freeAt.test(above)) {
                return above;
            }
        }
        return start;
    }

    private static boolean isForbidden(int y, int feetY) {
        return y == feetY || y == feetY + 1;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}