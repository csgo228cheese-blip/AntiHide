package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.serverdev.antiscope.keys.ProbeKey;

import java.util.List;

/**
 * One phantom-sign batch in flight: its position, keys, nonce, per-key fallbacks and deadline.
 * A reply only counts when both the position and the nonce line match.
 */
public record SignBatch(Vector3i pos, List<ProbeKey> keys, String nonce, List<String> fallbacks,
                        long deadlineTick) {

    public SignBatch {
        keys = List.copyOf(keys);
        fallbacks = List.copyOf(fallbacks);
    }

    public boolean matches(Vector3i pos, String[] lines) {
        if (pos == null || lines == null || lines.length <= keys.size()) {
            return false;
        }
        if (!pos.equals(this.pos)) {
            return false;
        }
        // The nonce follows the probe keys; with fewer than three keys it is not the fourth line.
        String last = lines[keys.size()];
        return last != null && last.strip().equals(nonce);
    }

    public SignBatch withDeadline(long newDeadline) {
        return new SignBatch(pos, keys, nonce, fallbacks, newDeadline);
    }
}