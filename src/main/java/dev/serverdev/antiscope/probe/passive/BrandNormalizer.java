package dev.serverdev.antiscope.probe.passive;

import java.util.Locale;
import java.util.Set;

/**
 * Normalises the {@code minecraft:brand} string and derives the brand-based signals.
 *
 * <p>Fabric turns {@code vanilla} into {@code fabric} and appends {@code ,fabric} to any other
 * brand; a Velocity proxy appends {@code " (Velocity)"}. Cheat clients hard-code other clients'
 * brand strings; a brand whose own channels are missing is a contradiction.</p>
 */
public final class BrandNormalizer {

    private static final Set<String> SPOOF_BRANDS = Set.of(
            "lunarclient:v2.21.33-2612",
            "lunarclient:1.20.4",
            "lunarclient:1.20.1",
            "cb");

    private BrandNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "unknown";
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return "unknown";
        }
        int velocity = value.toLowerCase(Locale.ROOT).indexOf(" (velocity)");
        if (velocity >= 0) {
            value = value.substring(0, velocity).trim();
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public static boolean spoofsVanillaWithFabric(String brand, Set<String> channels) {
        if (brand == null || channels == null) {
            return false;
        }
        String value = normalize(brand);
        if (!value.equals("vanilla") && !value.equals("minecraft")) {
            return false;
        }
        for (String channel : channels) {
            if (channel.startsWith("fabric:") || channel.startsWith("c:")) {
                return true;
            }
        }
        return false;
    }

    public static boolean isKnownClientSpoof(String brand) {
        return brand != null && SPOOF_BRANDS.contains(normalize(brand));
    }

    /** A Lunar brand without a single {@code lunar:*} channel on a client that normally registers them. */
    public static boolean channelContradiction(String brand, Set<String> channels) {
        if (brand == null) {
            return false;
        }
        String value = normalize(brand);
        if (value.startsWith("lunarclient:")) {
            return channels.stream().noneMatch(c -> c.startsWith("lunar:") || c.startsWith("lunarclient:"));
        }
        if (value.startsWith("feather")) {
            return channels.stream().noneMatch(c -> c.startsWith("feather:"));
        }
        return false;
    }
}