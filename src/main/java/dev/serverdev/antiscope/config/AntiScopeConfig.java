package dev.serverdev.antiscope.config;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable, validated configuration of AntiScope (see {@code config.yml} for the documentation of
 * every key). Records are grouped exactly like the YAML sections.
 */
public record AntiScopeConfig(
        boolean enabled,
        Evaluation evaluation,
        Probes probes,
        Fingerprint fingerprint,
        Scoring scoring,
        Integrations integrations,
        Alerts alerts,
        Debug debug,
        Defender defender,
        List<String> warnings) {

    public AntiScopeConfig {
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
                         ModChannels modChannels, Brand brand, Stealth stealth) {
    }

    public record Sign(
            boolean enabled,
            boolean onJoin,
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
                       String serverId, int waitTimeoutTicks, boolean keepAfterProbe, boolean silent,
                       PackProtection protection, boolean verifyDownload) {
    }

    public record Localhost(boolean enabled, int port, int timeoutTicks) {
    }

    public record KnownPacks(boolean enabled) {
    }

    public record ModChannels(boolean enabled) {
    }

    public record Brand(boolean enabled, boolean strict, List<String> allow, List<String> cheat) {
        public Brand {
            allow = List.copyOf(allow == null ? List.of() : allow);
            cheat = List.copyOf(cheat == null ? List.of() : cheat);
        }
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

    public record Essentials(boolean enabled, boolean captureNativeBans) {
    }

    public record Grim(boolean enabled, boolean suppressNativeAlerts) {
    }

    public record Alerts(String permission, boolean console) {
    }

    public record Debug(boolean logProbePayloads, boolean dumpProfiles) {
    }

    public record Defender(DefenderMode mode, String banDuration, String reason,
                           boolean noReply, boolean packBypass) {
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