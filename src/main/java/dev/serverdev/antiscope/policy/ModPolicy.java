package dev.serverdev.antiscope.policy;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Server-side mod lists: a strict whitelist (any detected mod outside the list is a violation) and
 * a blacklist (specific mods with their own action, reason and optional ban duration).
 *
 * <p>Immutable: edits (from commands) return a new instance, and {@link #save(File)} persists the
 * current state to {@code mods.yml}.</p>
 */
public final class ModPolicy {

    public enum Action {
        ALERT,
        KICK,
        BAN;

        public static Action parse(String value, Action fallback) {
            if (value == null) {
                return fallback;
            }
            try {
                return Action.valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException error) {
                return fallback;
            }
        }
    }

    public record BlacklistEntry(String mod, String reason, Action action, String duration) {
        public BlacklistEntry {
            mod = normalize(mod);
            reason = reason == null || reason.isBlank() ? "Blacklisted mod" : reason;
            action = action == null ? Action.ALERT : action;
            duration = duration == null ? "" : duration.trim();
        }
    }

    public record Violation(String mod, Action action, String reason, String duration, boolean whitelist) {
    }

    public record Decision(List<Violation> violations) {
        public Decision {
            violations = List.copyOf(violations);
        }

        public boolean hasViolation() {
            return !violations.isEmpty();
        }

        public Action highestAction() {
            Action highest = Action.ALERT;
            for (Violation violation : violations) {
                if (violation.action().ordinal() > highest.ordinal()) {
                    highest = violation.action();
                }
            }
            return highest;
        }

        public Violation highestViolation() {
            Violation best = null;
            for (Violation violation : violations) {
                if (best == null || violation.action().ordinal() > best.action().ordinal()) {
                    best = violation;
                }
            }
            return best;
        }
    }

    private final boolean whitelistEnabled;
    private final Action whitelistAction;
    private final String whitelistReason;
    private final Set<String> whitelist;
    private final Map<String, BlacklistEntry> blacklist;

    private ModPolicy(boolean whitelistEnabled, Action whitelistAction, String whitelistReason,
                      Set<String> whitelist, Map<String, BlacklistEntry> blacklist) {
        this.whitelistEnabled = whitelistEnabled;
        this.whitelistAction = whitelistAction;
        this.whitelistReason = whitelistReason;
        this.whitelist = Set.copyOf(whitelist);
        this.blacklist = Map.copyOf(blacklist);
    }

    public static ModPolicy empty() {
        return new ModPolicy(false, Action.ALERT, "Unlisted mod detected", Set.of(), Map.of());
    }

    public static ModPolicy load(FileConfiguration yaml) {
        ConfigurationSection wl = yaml.getConfigurationSection("whitelist");
        boolean enabled = wl != null && wl.getBoolean("enabled", false);
        Action action = wl == null ? Action.ALERT : Action.parse(wl.getString("action"), Action.ALERT);
        String reason = wl == null || wl.getString("reason") == null || wl.getString("reason").isBlank()
                ? "Unlisted mod detected" : wl.getString("reason");
        Set<String> allowed = new LinkedHashSet<>();
        if (wl != null) {
            for (String value : wl.getStringList("allowed")) {
                if (value != null && !value.isBlank()) {
                    allowed.add(normalize(value));
                }
            }
        }
        Map<String, BlacklistEntry> blacklist = new LinkedHashMap<>();
        for (Map<?, ?> raw : yaml.getMapList("blacklist")) {
            String mod = normalize(String.valueOf(raw.get("mod") == null ? "" : raw.get("mod")));
            if (mod.isEmpty()) {
                continue;
            }
            blacklist.put(mod, new BlacklistEntry(
                    mod,
                    raw.get("reason") == null ? null : String.valueOf(raw.get("reason")),
                    Action.parse(raw.get("action") == null ? null : String.valueOf(raw.get("action")), Action.ALERT),
                    raw.get("duration") == null ? "" : String.valueOf(raw.get("duration"))));
        }
        return new ModPolicy(enabled, action, reason, allowed, blacklist);
    }

    public boolean whitelistEnabled() {
        return whitelistEnabled;
    }

    public Action whitelistAction() {
        return whitelistAction;
    }

    public String whitelistReason() {
        return whitelistReason;
    }

    public Set<String> whitelist() {
        return whitelist;
    }

    public Collection<BlacklistEntry> blacklist() {
        return blacklist.values();
    }

    public boolean isWhitelisted(String mod) {
        return whitelist.contains(normalize(mod));
    }

    public BlacklistEntry blacklistEntry(String mod) {
        return blacklist.get(normalize(mod));
    }

    /** True when the mod is explicitly allowed or explicitly banned. */
    public boolean mentions(String mod) {
        String id = normalize(mod);
        return whitelist.contains(id) || blacklist.containsKey(id);
    }

    /** Evaluates the detected mods (already filtered of whitelisted ones by the caller). */
    public Decision evaluate(Collection<String> detectedMods) {
        List<Violation> violations = new ArrayList<>();
        for (String mod : detectedMods) {
            String id = normalize(mod);
            BlacklistEntry entry = blacklist.get(id);
            if (entry != null) {
                violations.add(new Violation(id, entry.action(), entry.reason(), entry.duration(), false));
            } else if (whitelistEnabled && !whitelist.contains(id)) {
                violations.add(new Violation(id, whitelistAction, whitelistReason, "", true));
            }
        }
        return new Decision(violations);
    }

    public ModPolicy withWhitelistEnabled(boolean enabled) {
        return new ModPolicy(enabled, whitelistAction, whitelistReason, whitelist, blacklist);
    }

    public ModPolicy addWhitelist(String mod) {
        Set<String> next = new LinkedHashSet<>(whitelist);
        next.add(normalize(mod));
        return new ModPolicy(whitelistEnabled, whitelistAction, whitelistReason, next, blacklist);
    }

    public ModPolicy removeWhitelist(String mod) {
        Set<String> next = new LinkedHashSet<>(whitelist);
        next.remove(normalize(mod));
        return new ModPolicy(whitelistEnabled, whitelistAction, whitelistReason, next, blacklist);
    }

    public ModPolicy addBlacklist(String mod, Action action, String duration, String reason) {
        String id = normalize(mod);
        Map<String, BlacklistEntry> next = new LinkedHashMap<>(blacklist);
        next.put(id, new BlacklistEntry(id, reason, action, duration));
        return new ModPolicy(whitelistEnabled, whitelistAction, whitelistReason, whitelist, next);
    }

    public ModPolicy removeBlacklist(String mod) {
        Map<String, BlacklistEntry> next = new LinkedHashMap<>(blacklist);
        next.remove(normalize(mod));
        return new ModPolicy(whitelistEnabled, whitelistAction, whitelistReason, whitelist, next);
    }

    /** Writes the policy back to {@code mods.yml} (a fresh YAML document). */
    public void save(File file) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 1);
        yaml.set("whitelist.enabled", whitelistEnabled);
        yaml.set("whitelist.action", whitelistAction.name());
        yaml.set("whitelist.reason", whitelistReason);
        yaml.set("whitelist.allowed", new ArrayList<>(whitelist));
        List<Map<String, Object>> entries = new ArrayList<>();
        for (BlacklistEntry entry : blacklist.values()) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("mod", entry.mod());
            map.put("reason", entry.reason());
            map.put("action", entry.action().name());
            map.put("duration", entry.duration());
            entries.add(map);
        }
        yaml.set("blacklist", entries);
        try {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            yaml.save(file);
        } catch (IOException error) {
            throw new IllegalStateException("Could not save " + file + ": " + error.getMessage(), error);
        }
    }

    private static String normalize(String mod) {
        return mod == null ? "" : mod.trim().toLowerCase(Locale.ROOT);
    }
}