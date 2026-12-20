package dev.serverdev.antiscope.probe;

import dev.serverdev.antiscope.keys.ProbeKey;

/**
 * One observed reaction of the client to one probe key.
 *
 * <p>{@link #strength()} decides which observation survives when the same key is probed twice:
 * a resolved translation is never overwritten by a later fallback, while a detected filter
 * overrides everything.</p>
 */
public record KeyObservation(ProbeKey key, SignalKind kind, String reply, long tick) {

    public KeyObservation {
        if (reply == null) {
            reply = "";
        }
    }
}