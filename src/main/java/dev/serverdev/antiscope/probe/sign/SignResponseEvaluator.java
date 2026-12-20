package dev.serverdev.antiscope.probe.sign;

import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the four lines of an {@code Update Sign} reply into per-key observations.
 *
 * <p>The control line is the filter detector: a vanilla client resolves it to the player's bound
 * key, a client that filters translations echoes the key id back. When the control line is
 * filtered, every line of the batch is an evasion signal regardless of what it contains.</p>
 */
public final class SignResponseEvaluator {

    private SignResponseEvaluator() {
    }

    public static List<KeyObservation> evaluate(SignBatch batch, String[] lines, String controlReply,
                                                long tick) {
        List<KeyObservation> observations = new ArrayList<>(batch.keys().size());
        boolean filtered = isFiltered(controlReply, batch);
        for (int i = 0; i < batch.keys().size(); i++) {
            ProbeKey key = batch.keys().get(i);
            String fallback = i < batch.fallbacks().size() ? batch.fallbacks().get(i) : "";
            String reply = i < lines.length ? lines[i] : null;
            SignalKind kind = filtered
                    ? SignalKind.FILTERED_CONTROL
                    : classifyReply(key, reply, fallback);
            observations.add(new KeyObservation(key, kind, reply == null ? "" : reply, tick));
        }
        return observations;
    }

    public static boolean isFiltered(String controlReply, SignBatch batch) {
        if (controlReply == null) {
            return false;
        }
        String reply = controlReply.strip();
        return !reply.isEmpty() && (reply.equalsIgnoreCase("key.forward") || reply.equalsIgnoreCase("key.jump"));
    }

    public static SignalKind classifyReply(ProbeKey key, String reply, String fallback) {
        if (reply == null) {
            return SignalKind.NO_REPLY;
        }
        String value = reply.strip();
        if (value.isEmpty()) {
            return SignalKind.BLANK;
        }
        if (value.equals(key.id())) {
            return key.type() == dev.serverdev.antiscope.keys.KeyType.KEYBIND
                    ? SignalKind.FALLBACK : SignalKind.RAW_KEY;
        }
        if (fallback != null && !fallback.isEmpty()
                && (value.equals(fallback) || value.startsWith(fallback))) {
            return SignalKind.FALLBACK;
        }
        if (value.contains(key.id())) {
            return key.type() == dev.serverdev.antiscope.keys.KeyType.KEYBIND
                    ? SignalKind.FALLBACK : SignalKind.RAW_KEY;
        }
        return SignalKind.RESOLVED;
    }
}