package dev.serverdev.antihide.config;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable, validated configuration of AntiHide (see {@code config.yml} for the documentation of
 * every key). Records are grouped exactly like the YAML sections.
 */
public record AntiHideConfig(
        boolean enabled,
        Evaluation evaluation,
        Probes probes,
        Fingerprint fingerprint,
        Scoring scoring,
        Integrations integrations,
        Alerts alerts,
        Debug debug,
        List<String> warnings) {

    public AntiHideConfig {
        warnings = List.copyOf(warnings);
    }

    public record Evaluation(
            int joinDelayTicks,
            int budgetMillis,
            int maxConcurrentPlayers,
            double minTps,
            boolean skipBedrock,
            List<String> skipGamemodes,
            int interBatchTicks) {
    }

    public record Probes(Sign sign, Anvil anvil, Pack pack, Localhost localhost, KnownPacks knownPacks,
                         Brand brand, Stealth stealth) {
    }

    public record Sign(
            boolean enabled,
            int keysPerSign,
            int timeoutTicks,
            boolean retryOnNoReply,
            WrapMode wrap,
            String controlKey,
            int maxKeys,
            int probeYOffset) {
    }

    public record Anvil(boolean enabled, boolean onlyWhenSignBlocked, int timeoutTicks, int maxKeys) {
    }

    public record Pack(PackMode mode, boolean required, String bind, int port, String publicUrl,
                       int waitTimeoutTicks, boolean keepAfterProbe, boolean silent, PackProtection protection) {
    }

    public record Localhost(boolean enabled, int port, int timeoutTicks) {
    }

    public record KnownPacks(boolean enabled) {
    }

    public record Brand(boolean enabled) {
    }

    public record Stealth(boolean allowWithoutPack) {
    }

    public record Fingerprint(Cache cache) {
    }

    public record Cache(boolean enabled, boolean acknowledgePrivacy, List<CachePackConfig> packs, int timeoutTicks,
                         boolean enroll) {
        public Cache {
            packs = List.copyOf(packs);
        }
    }

    public record CachePackConfig(UUID id, String sha1, String url) {
    }

    public record Scoring(boolean alertSuspicious, int alertCooldownSeconds, boolean punishEnabled, String punishCommand) {
    }

    public record Integrations(Grim grim, Essentials essentials) {
    }

    public record Essentials(boolean enabled, boolean captureNativeBans, boolean banOnPunish,
                             String banDuration) {
    }

    public record Grim(boolean enabled, boolean suppressNativeAlerts) {
    }

    public record Alerts(String permission, boolean console) {
    }

    public record Debug(boolean logProbePayloads, boolean dumpProfiles) {
    }

    /** Serialises a loaded pack list from YAML maps; exposed for the config loader only. */
    static List<CachePackConfig> parsePacks(List<Map<?, ?>> raw) {
        return raw.stream()
                .map(entry -> new CachePackConfig(
                        UUID.fromString(String.valueOf(entry.get("uuid"))),
                        String.valueOf(entry.get("sha1")),
                        String.valueOf(entry.get("url"))))
                .toList();
    }
}