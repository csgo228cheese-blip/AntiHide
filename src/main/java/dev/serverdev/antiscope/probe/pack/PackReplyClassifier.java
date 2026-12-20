package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.SignalKind;

/**
 * Interprets a sign reply when the shim pack is loaded.
 *
 * <p>With the pack applied, a key the server shims is present in every client language, so a
 * vanilla client answers with the shim value and a client whose own mod translation takes
 * precedence answers with the mod label. The distinction is what makes the pack useful: a raw key
 * is a translation filter, and a shim value proves the pack really was applied.</p>
 */
public final class PackReplyClassifier {

    private PackReplyClassifier() {
    }

    public static SignalKind classify(ProbeKey key, String reply, String fallback, boolean packLoaded) {
        if (reply == null) {
            return SignalKind.NO_REPLY;
        }
        String value = reply.strip();
        if (value.isEmpty()) {
            return SignalKind.BLANK;
        }
        if (value.equals(key.id()) || value.contains(key.id())) {
            // A keybind without a registered binding is echoed raw by vanilla; only a translation
            // key echoed raw is a filter.
            return key.type() == dev.serverdev.antiscope.keys.KeyType.KEYBIND
                    ? SignalKind.FALLBACK : SignalKind.RAW_KEY;
        }
        if (fallback != null && !fallback.isEmpty() && value.startsWith(fallback)) {
            return SignalKind.FALLBACK;
        }
        if (!packLoaded) {
            return SignalKind.RESOLVED;
        }
        if (value.equals(ShimStrings.valueFor(key))) {
            return SignalKind.PACK_SHIM;
        }
        return SignalKind.PACK_LABEL;
    }
}