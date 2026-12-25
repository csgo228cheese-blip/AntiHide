package dev.serverdev.antiscope.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Loads {@link AntiScopeConfig} from YAML, applies safe defaults and clamps every numeric value to
 * its documented range. Never throws on user input: an invalid value is replaced by its default
 * and reported in {@link AntiScopeConfig#warnings()}.
 */
public final class ConfigLoader {

    private ConfigLoader() {
    }

    public static AntiScopeConfig defaults() {
        return load(new org.bukkit.configuration.file.YamlConfiguration());
    }

    public static AntiScopeConfig load(FileConfiguration yaml) {
        List<String> warnings = new ArrayList<>();

        boolean enabled = yaml.getBoolean("enabled", true);

        ConfigurationSection eval = section(yaml, "evaluation");
        AntiScopeConfig.Evaluation evaluation = new AntiScopeConfig.Evaluation(
                clamp(eval.getInt("join-delay-ticks", 100), 0, 1200),
                clamp(eval.getInt("budget-millis", 2), 0, 20),
                clamp(eval.getInt("max-concurrent-players", 8), 1, 256),
                clampD(eval.getDouble("min-tps", 16.0), 0.0, 20.0),
                eval.getBoolean("skip-bedrock", true),
                lowerCase(eval.getStringList("skip-gamemodes")),
                clamp(eval.getInt("inter-batch-ticks", 4), 0, 200));

        ConfigurationSection probes = section(yaml, "probes");
        ConfigurationSection signSec = probes.getConfigurationSection("sign");
        if (signSec == null) {
            signSec = probes.createSection("sign");
        }
        WrapMode wrap = WrapMode.PERCENT_S;
        String rawWrap = signSec.getString("wrap", "PERCENT_S");
        try {
            wrap = WrapMode.valueOf(rawWrap.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException error) {
            warnings.add("probes.sign.wrap '" + rawWrap + "' is invalid; using PERCENT_S");
        }
        AntiScopeConfig.Sign sign = new AntiScopeConfig.Sign(
                signSec.getBoolean("enabled", true),
                signSec.getBoolean("on-join", true),
                clamp(signSec.getInt("keys-per-sign", 3), 1, 3),
                clamp(signSec.getInt("timeout-ticks", 120), 5, 200),
                signSec.getBoolean("retry-on-no-reply", true),
                wrap,
                nonBlank(signSec.getString("control-key", "key.forward"), "key.forward"),
                clamp(signSec.getInt("max-keys", 48), 3, 240),
                clamp(signSec.getInt("probe-y-offset", -3), -24, 24));

        ConfigurationSection anvilSec = section(probes, "anvil");
        AntiScopeConfig.Anvil anvil = new AntiScopeConfig.Anvil(
                anvilSec.getBoolean("enabled", false),
                anvilSec.getBoolean("only-when-sign-blocked", true),
                clamp(anvilSec.getInt("timeout-ticks", 40), 5, 200),
                clamp(anvilSec.getInt("max-keys", 6), 1, 27));

        ConfigurationSection packSec = section(probes, "pack");
        PackMode mode = PackMode.OFF;
        Object rawModeValue = packSec.get("mode");
        String rawMode = rawModeValue == null ? "OFF" : String.valueOf(rawModeValue);
        if (rawModeValue instanceof Boolean flag) {
            // YAML 1.1 parses bare OFF/ON as booleans.
            mode = flag ? PackMode.JOIN : PackMode.OFF;
        } else {
            try {
                mode = PackMode.valueOf(rawMode.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException error) {
                warnings.add("probes.pack.mode '" + rawMode + "' is invalid; using OFF");
            }
        }
        String bind = nonBlank(packSec.getString("bind", "0.0.0.0"), "0.0.0.0");
        PackProtection protection = PackProtection.OBFUSCATED;
        String rawProtection = packSec.getString("protection", "OBFUSCATED");
        try {
            protection = PackProtection.valueOf(rawProtection.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException error) {
            warnings.add("probes.pack.protection '" + rawProtection + "' is invalid; using OBFUSCATED");
        }
        int packPort = clamp(packSec.getInt("port", 0), 0, 65535);
        String publicUrl = nonBlank(packSec.getString("public-url", ""), "");
        if (!publicUrl.isEmpty() && !publicUrl.regionMatches(true, 0, "http://", 0, 7)
                && !publicUrl.regionMatches(true, 0, "https://", 0, 8)) {
            warnings.add("probes.pack.public-url '" + publicUrl + "' is not an http(s) URL and was ignored");
            publicUrl = "";
        }
        String serverId = nonBlank(packSec.getString("server-id", ""), "");
        if (!serverId.isEmpty()) {
            try {
                UUID.fromString(serverId);
            } catch (RuntimeException error) {
                warnings.add("probes.pack.server-id '" + serverId + "' is not a UUID and was ignored");
                serverId = "";
            }
        }
        AntiScopeConfig.Pack pack = new AntiScopeConfig.Pack(
                mode,
                packSec.getBoolean("required", true),
                bind,
                packPort,
                publicUrl,
                serverId,
                clamp(packSec.getInt("wait-timeout-ticks", 300), 20, 2400),
                packSec.getBoolean("keep-after-probe", true),
                packSec.getBoolean("silent", true),
                protection,
                packSec.getBoolean("verify-download", true));

        ConfigurationSection stealthSec = section(probes, "stealth");
        AntiScopeConfig.Stealth stealth = new AntiScopeConfig.Stealth(
                stealthSec.getBoolean("allow-without-pack", false));

        ConfigurationSection localhostSec = section(probes, "localhost");
        boolean localhostEnabled = localhostSec.getBoolean("enabled", false);
        AntiScopeConfig.Localhost localhost = new AntiScopeConfig.Localhost(
                localhostEnabled,
                clamp(localhostSec.getInt("port", 15000), 1, 65535),
                clamp(localhostSec.getInt("timeout-ticks", 100), 10, 1200));
        if (localhostEnabled && mode == PackMode.OFF && !stealth.allowWithoutPack()) {
            warnings.add("probes.localhost is enabled but probes.pack.mode is OFF: the failed pack probe"
                    + " would show a toast to the player. Enable the silent pack (probes.pack.mode) or set"
                    + " probes.stealth.allow-without-pack. The localhost probe is disabled.");
            localhost = new AntiScopeConfig.Localhost(false, localhost.port(), localhost.timeoutTicks());
        }

        AntiScopeConfig.KnownPacks knownPacks = new AntiScopeConfig.KnownPacks(
                section(probes, "known-packs").getBoolean("enabled", true));
        AntiScopeConfig.ModChannels modChannels = new AntiScopeConfig.ModChannels(
                section(probes, "mod-channels").getBoolean("enabled", true));
        ConfigurationSection brandSec = section(probes, "brand");
        AntiScopeConfig.Brand brand = new AntiScopeConfig.Brand(
                brandSec.getBoolean("enabled", true),
                brandSec.getBoolean("strict", true),
                brandSec.contains("allow")
                        ? normalizeTokens(brandSec.getStringList("allow"))
                        : dev.serverdev.antiscope.probe.passive.BrandNormalizer.DEFAULT_ALLOWED,
                brandSec.contains("cheat")
                        ? normalizeTokens(brandSec.getStringList("cheat"))
                        : dev.serverdev.antiscope.probe.passive.BrandNormalizer.DEFAULT_CHEAT);

        ConfigurationSection cacheSec = section(section(yaml, "fingerprint"), "cache");
        boolean cacheEnabled = cacheSec.getBoolean("enabled", false);
        boolean ack = cacheSec.getBoolean("acknowledge-privacy", false);
        List<AntiScopeConfig.CachePackConfig> cachePacks = new ArrayList<>();
        try {
            List<Map<?, ?>> raw = cacheSec.getMapList("packs");
            if (raw != null) {
                cachePacks.addAll(AntiScopeConfig.parsePacks(raw));
            }
        } catch (RuntimeException error) {
            warnings.add("fingerprint.cache.packs is invalid and was ignored: " + error.getMessage());
            cachePacks.clear();
        }
        if (cacheEnabled && !ack) {
            warnings.add("fingerprint.cache.enabled is true but fingerprint.cache.acknowledge-privacy is"
                    + " false: the cache fingerprint identifies a device, not a cheat client. The module is"
                    + " disabled until the privacy acknowledgement is set.");
            cacheEnabled = false;
        }
        if (cacheEnabled && mode == PackMode.OFF && !stealth.allowWithoutPack()) {
            warnings.add("fingerprint.cache is enabled but the silent pack is OFF: failed cache probes would"
                    + " show toasts. Enable probes.pack.mode or probes.stealth.allow-without-pack. The cache"
                    + " fingerprint is disabled.");
            cacheEnabled = false;
        }
        if (cacheEnabled && cachePacks.isEmpty()) {
            warnings.add("fingerprint.cache is enabled without packs: nothing to probe. The cache fingerprint"
                    + " is disabled.");
            cacheEnabled = false;
        }
        AntiScopeConfig.Cache cache = new AntiScopeConfig.Cache(
                cacheEnabled, ack, cachePacks, clamp(cacheSec.getInt("timeout-ticks", 100), 10, 1200),
                cacheSec.getBoolean("enroll", true));
        AntiScopeConfig.Fingerprint fingerprint = new AntiScopeConfig.Fingerprint(cache);

        ConfigurationSection scoringSec = section(yaml, "scoring");
        ConfigurationSection punishSec = section(scoringSec, "punish");
        AntiScopeConfig.Scoring scoring = new AntiScopeConfig.Scoring(
                scoringSec.getBoolean("alert-suspicious", true),
                clamp(scoringSec.getInt("alert-cooldown-seconds", 120), 0, 86400),
                punishSec.getBoolean("enabled", false),
                nonBlank(punishSec.getString("command", "kick %player% [AntiScope] Cheat client detected"),
                        "kick %player% [AntiScope] Cheat client detected"));

        ConfigurationSection integrationsSec = section(yaml, "integrations");
        ConfigurationSection grimSec = section(integrationsSec, "grim");
        ConfigurationSection essentialsSec = section(integrationsSec, "essentials");
        AntiScopeConfig.Integrations integrations = new AntiScopeConfig.Integrations(
                new AntiScopeConfig.Grim(
                        grimSec.getBoolean("enabled", true),
                        grimSec.getBoolean("suppress-native-alerts", false)),
                new AntiScopeConfig.Essentials(
                        essentialsSec.getBoolean("enabled", true),
                        essentialsSec.getBoolean("capture-native-bans", true)));

        ConfigurationSection alertsSec = section(yaml, "alerts");
        AntiScopeConfig.Alerts alerts = new AntiScopeConfig.Alerts(
                nonBlank(alertsSec.getString("permission", "antiscope.alerts"), "antiscope.alerts"),
                alertsSec.getBoolean("console", true));

        ConfigurationSection debugSec = section(yaml, "debug");
        AntiScopeConfig.Debug debug = new AntiScopeConfig.Debug(
                debugSec.getBoolean("log-probe-payloads", false),
                debugSec.getBoolean("dump-profiles", true));

        ConfigurationSection defenderSec = section(yaml, "defender");
        DefenderMode defenderMode = DefenderMode.KICK;
        String rawDefenderMode = defenderSec.getString("mode", "KICK");
        try {
            defenderMode = DefenderMode.valueOf(rawDefenderMode.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException error) {
            warnings.add("defender.mode '" + rawDefenderMode + "' is invalid; using KICK");
        }
        AntiScopeConfig.Defender defender = new AntiScopeConfig.Defender(
                defenderMode,
                nonBlank(defenderSec.getString("ban-duration", ""), ""),
                nonBlank(defenderSec.getString("reason",
                                "Remove anti-detection / defender mods to play on this server"),
                        "Remove anti-detection / defender mods to play on this server"),
                defenderSec.getBoolean("no-reply", true),
                defenderSec.getBoolean("pack-bypass", true));

        return new AntiScopeConfig(enabled, evaluation,
                new AntiScopeConfig.Probes(sign, anvil, pack, localhost, knownPacks, modChannels, brand, stealth),
                fingerprint, scoring, integrations, alerts, debug, defender, warnings);
    }

    private static ConfigurationSection section(FileConfiguration yaml, String path) {
        ConfigurationSection section = yaml.getConfigurationSection(path);
        return section != null ? section : yaml.createSection(path);
    }

    private static ConfigurationSection section(ConfigurationSection parent, String path) {
        ConfigurationSection section = parent.getConfigurationSection(path);
        return section != null ? section : parent.createSection(path);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clampD(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static List<String> lowerCase(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(v -> v.toUpperCase(Locale.ROOT)).toList();
    }

    private static List<String> normalizeTokens(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
    }
}