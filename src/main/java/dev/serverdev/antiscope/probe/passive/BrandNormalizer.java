package dev.serverdev.antiscope.probe.passive;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normalises the {@code minecraft:brand} string and derives the brand-based signals.
 *
 * <p>Fabric turns {@code vanilla} into {@code fabric} and appends {@code ,fabric} to any other
 * brand; a Velocity proxy appends {@code " (Velocity)"}. Vanilla and mod loaders (Fabric, Forge,
 * NeoForge, Quilt, ...) are expected brands. Anything else that presents itself as a client
 * brand ("CumClient", "Wurst", ...) is an immediate critical signal.</p>
 */
public final class BrandNormalizer {

    /** Brands that normal clients send: vanilla, mod loaders and well-known legitimate clients. */
    public static final List<String> DEFAULT_ALLOWED = List.of(
            "vanilla", "minecraft", "fabric", "fabricloader", "quilt", "forge", "fml",
            "neoforge", "liteloader", "rift", "optifine", "babric", "ornithe", "legacyfabric",
            "lunarclient", "feather", "featherclient", "badlion", "badlionclient", "badlion client",
            "labymod", "labymod3", "labymod4", "tlauncher", "eaglercraft", "eaglercraftx");

    /** Words that identify a known cheat client brand; checked before the allowed list. */
    public static final List<String> DEFAULT_CHEAT = List.of(
            "cumclient", "wurst", "meteor", "meteor-client", "impact", "impactclient",
            "future", "futureclient", "aristois", "gamesense", "intercept", "kronos",
            "vape", "vapeclient", "entropy", "drip", "dripclient", "rise", "novoline",
            "exhibition", "astolfo", "salhack", "seppuku", "rusherhack", "bleachhack",
            "liquidbounce", "sigma", "nodus", "konas", "pyro", "phobos", "kami", "inertia",
            "skillclient", "cheatbreaker", "cheat", "cheatclient", "hack", "hacked", "hackclient",
            "cb");

    private static final Set<String> SPOOF_BRANDS = Set.of(
            "lunarclient:v2.21.33-2612",
            "lunarclient:1.20.4",
            "lunarclient:1.20.1",
            "cb");

    public enum BrandVerdict {
        /** No brand was received (or a non-strict policy ignores unknown brands). */
        ABSENT(false),
        /** Vanilla, a mod loader or a known legitimate client. */
        EXPECTED(false),
        /** A word from the cheat brand list is present. */
        KNOWN_CHEAT(true),
        /** A non-empty brand that is not vanilla/a loader/known client. */
        UNEXPECTED(true);

        private final boolean critical;

        BrandVerdict(boolean critical) {
            this.critical = critical;
        }

        public boolean critical() {
            return critical;
        }
    }

    private BrandNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "unknown";
        }
        String value = stripControl(raw).trim();
        if (value.isEmpty()) {
            return "unknown";
        }
        int velocity = value.toLowerCase(Locale.ROOT).indexOf(" (velocity)");
        if (velocity >= 0) {
            value = value.substring(0, velocity).trim();
        }
        if (value.isEmpty()) {
            return "unknown";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    /** Printable form of a client-supplied brand for chat/profile output. */
    public static String display(String raw) {
        if (raw == null) {
            return "unknown";
        }
        String value = stripControl(raw).trim();
        if (value.isEmpty()) {
            return "unknown";
        }
        return value.length() > 64 ? value.substring(0, 64) + "…" : value;
    }

    /**
     * Classifies a client brand. Cheat words win over the allowed list, so a brand such as
     * {@code lunarclient:cheat} or {@code forge, cheatclient} is still flagged. Comma-separated
     * components (for example {@code fml,forge}) are checked one by one.
     */
    public static BrandVerdict verdict(String rawBrand, boolean strict, List<String> allowed,
                                       List<String> cheat) {
        String value = normalize(rawBrand);
        if ("unknown".equals(value)) {
            return BrandVerdict.ABSENT;
        }
        if (matchesCheat(value, cheat)) {
            return BrandVerdict.KNOWN_CHEAT;
        }
        if (matchesAllowed(value, allowed)) {
            return BrandVerdict.EXPECTED;
        }
        return strict ? BrandVerdict.UNEXPECTED : BrandVerdict.ABSENT;
    }

    private static boolean matchesCheat(String value, List<String> cheat) {
        if (cheat == null) {
            return false;
        }
        for (String raw : cheat) {
            String word = normalize(raw);
            if ("unknown".equals(word)) {
                continue;
            }
            if (containsStandalone(value, word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsStandalone(String value, String word) {
        int from = 0;
        while (true) {
            int index = value.indexOf(word, from);
            if (index < 0) {
                return false;
            }
            int end = index + word.length();
            boolean left = index == 0 || !Character.isLetterOrDigit(value.charAt(index - 1));
            boolean right = end >= value.length() || !Character.isLetterOrDigit(value.charAt(end));
            if (left && right) {
                return true;
            }
            from = index + 1;
        }
    }

    private static boolean matchesAllowed(String value, List<String> allowed) {
        if (allowed == null || allowed.isEmpty()) {
            return false;
        }
        boolean any = false;
        for (String part : value.split(",")) {
            String component = part.trim();
            if (component.isEmpty()) {
                continue;
            }
            any = true;
            if (!isAllowedComponent(component, allowed)) {
                return false;
            }
        }
        return any;
    }

    private static boolean isAllowedComponent(String component, List<String> allowed) {
        for (String raw : allowed) {
            if (raw == null) {
                continue;
            }
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) {
                continue;
            }
            if (component.equals(token) || component.startsWith(token + ":")) {
                return true;
            }
            if (component.startsWith(token + " ")) {
                String suffix = component.substring(token.length() + 1).trim();
                if (!suffix.isEmpty() && Character.isDigit(suffix.charAt(0))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String stripControl(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                continue;
            }
            out.append(c);
        }
        return out.toString();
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
