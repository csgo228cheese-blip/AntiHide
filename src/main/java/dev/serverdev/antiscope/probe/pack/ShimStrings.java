package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.keys.ProbeKey;

import java.util.Locale;

/**
 * The values the probe pack defines for the probed keys. They are deliberately short and
 * recognisable, so a reply can be classified without knowing which pack version the client loaded.
 */
public final class ShimStrings {

    private ShimStrings() {
    }

    public static String valueFor(ProbeKey key) {
        String mod = key.mod().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
        String hash = Integer.toHexString(key.id().hashCode()).toUpperCase(Locale.ROOT);
        return "AH_" + mod + "_" + hash;
    }
}