package dev.serverdev.antiscope.probe.anvil;

import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.SignalKind;

/**
 * Evaluates the {@code Name Item} packet the client sends from an anvil screen. The item in the
 * input slot has a translatable custom name; the client resolves it and sends the result back.
 */
public final class AnvilNameEvaluator {

    private AnvilNameEvaluator() {
    }

    public static SignalKind classify(ProbeKey key, String received) {
        return classify(key, received, null);
    }

    public static SignalKind classify(ProbeKey key, String received, String fallback) {
        if (received == null) {
            return SignalKind.NO_REPLY;
        }
        String value = received.strip();
        if (value.isEmpty()) {
            return SignalKind.BLANK;
        }
        if (value.equals(key.id()) || value.contains(key.id())) {
            return SignalKind.RAW_KEY;
        }
        if (fallback != null && !fallback.isEmpty() && value.startsWith(fallback)) {
            return SignalKind.FALLBACK;
        }
        return SignalKind.RESOLVED;
    }
}