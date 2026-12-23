package dev.serverdev.antiscope.command;

import dev.serverdev.antiscope.AntiScopePlugin;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.Evidence;
import dev.serverdev.antiscope.integration.BanDuration;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer;
import dev.serverdev.antiscope.session.ClientSession;
import dev.serverdev.antiscope.stats.AccountChain;
import dev.serverdev.antiscope.stats.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

public final class AntiScopeCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("status", "stats", "check", "scan", "profile",
            "whitelist", "blacklist", "reload");
    private static final int DETECTION_LIMIT = 8;
    private static final int EVIDENCE_LIMIT = 20;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final AntiScopePlugin plugin;

    public AntiScopeCommand(AntiScopePlugin plugin) {
        this.plugin = plugin;
    }

    public static List<String> subcommands() {
        return SUBCOMMANDS;
    }

    /** Case-insensitive prefix filter that keeps the original option spelling for tab completion. */
    public static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower))
                .toList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            plugin.messages().send(sender, "usage");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> status(sender, args);
            case "stats" -> stats(sender, args);
            case "check" -> check(sender, args);
            case "scan" -> scan(sender, args);
            case "profile" -> profile(sender, args);
            case "whitelist" -> whitelist(sender, args);
            case "blacklist" -> blacklist(sender, args);
            case "reload" -> reload(sender);
            default -> plugin.messages().send(sender, "usage");
        }
        return true;
    }

    private void status(CommandSender sender, String[] args) {
        if (args.length > 1) {
            playerCard(sender, args[1]);
            return;
        }
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("sessions", String.valueOf(plugin.sessions().size()));
        placeholders.put("probed", String.valueOf(plugin.probedCount()));
        placeholders.put("confirmed", String.valueOf(plugin.confirmedCount()));
        placeholders.put("alerts", String.valueOf(plugin.alertCount()));
        placeholders.put("grim", plugin.grim().status());
        placeholders.put("tps", String.format(Locale.ROOT, "%.1f", Bukkit.getTPS()[0]));
        plugin.messages().send(sender, "status", placeholders);
    }

    private void playerCard(CommandSender sender, String query) {
        UUID uuid = resolveStored(sender, query);
        if (uuid == null) {
            return;
        }
        Player online = Bukkit.getPlayer(uuid);
        ClientSession session = plugin.sessions().get(uuid);
        Classification classification = plugin.lastClassification(uuid);
        PlayerProfile profile = plugin.stats() == null ? null : plugin.stats().profile(uuid).orElse(null);
        String name = online != null ? online.getName()
                : profile != null && profile.name != null && !profile.name.isBlank() ? profile.name : query;

        String classCode;
        int score;
        Collection<String> mods;
        if (classification != null) {
            classCode = classification.clientClass().name();
            score = classification.score();
            mods = classification.mods();
        } else if (profile != null) {
            classCode = profile.lastClass;
            score = profile.lastScore;
            mods = profile.lastMods.isEmpty() ? profile.mods.keySet() : profile.lastMods;
        } else {
            classCode = "PENDING";
            score = 0;
            mods = List.of();
        }

        String brand;
        String pack;
        int channels;
        int knownPacks;
        int observations;
        if (session != null) {
            brand = BrandNormalizer.display(session.brand());
            pack = session.packState().name();
            channels = session.channels().size();
            knownPacks = session.knownPacks().modPacks().size();
            observations = session.observations().size();
        } else if (profile != null) {
            brand = joinBrands(profile.brands.keySet());
            pack = "-";
            channels = profile.channels.size();
            knownPacks = profile.knownPacks.size();
            observations = profile.lastObservations.size();
        } else {
            brand = "-";
            pack = "-";
            channels = 0;
            knownPacks = 0;
            observations = 0;
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", name);
        placeholders.put("state", plugin.messages().text(sender, online != null ? "state-online" : "state-offline"));
        placeholders.put("class", classDisplay(sender, classCode));
        placeholders.put("mods", joinMods(mods));
        placeholders.put("brand", brand == null || brand.isBlank() ? "-" : brand);
        placeholders.put("pack", pack);
        placeholders.put("channels", String.valueOf(channels));
        placeholders.put("known-packs", String.valueOf(knownPacks));
        placeholders.put("observations", String.valueOf(observations));
        placeholders.put("joins", String.valueOf(profile == null ? 0 : profile.joins));
        placeholders.put("last-seen", formatTime(profile == null ? 0L : profile.lastSeen));
        plugin.messages().send(sender, "player-card", placeholders);
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String query = args[1];
        UUID uuid = resolveStored(sender, query);
        if (uuid == null) {
            return;
        }
        PlayerProfile profile = plugin.stats() == null ? null : plugin.stats().profile(uuid).orElse(null);
        if (profile == null) {
            plugin.messages().send(sender, "not-probed", Map.of("player", query));
            return;
        }
        AccountChain chain = plugin.stats().chain(uuid);
        List<AccountChain.Member> linked = chain.members().stream()
                .filter(member -> !member.profile().uuid.equals(profile.uuid))
                .toList();
        Collection<String> mods = profile.lastMods.isEmpty() ? profile.mods.keySet() : profile.lastMods;
        String brand = joinBrands(profile.brands.keySet());

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", profile.name);
        placeholders.put("uuid", profile.uuid);
        placeholders.put("class", classDisplay(sender, profile.lastClass));
        placeholders.put("mods", joinMods(mods));
        placeholders.put("signals", String.valueOf(profile.lastScore));
        placeholders.put("brand", brand);
        placeholders.put("channels", String.valueOf(profile.channels.size()));
        placeholders.put("known-packs", String.valueOf(profile.knownPacks.size()));
        placeholders.put("devices", String.valueOf(profile.devices.size()));
        placeholders.put("accounts", String.valueOf(linked.size()));
        placeholders.put("joins", String.valueOf(profile.joins));
        placeholders.put("last-seen", formatTime(profile.lastSeen));
        placeholders.put("first-seen", formatTime(profile.firstSeen));
        plugin.messages().send(sender, "stats", placeholders);

        List<Map.Entry<String, PlayerProfile.DetectionStat>> detections = profile.detections.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue().lastSeen, a.getValue().lastSeen))
                .toList();
        if (!detections.isEmpty()) {
            plugin.messages().send(sender, "stats-detection-header");
            detections.stream().limit(DETECTION_LIMIT).forEach(entry ->
                    plugin.messages().send(sender, "stats-detection", Map.of(
                            "detection", entry.getKey(),
                            "count", String.valueOf(entry.getValue().count))));
            if (detections.size() > DETECTION_LIMIT) {
                plugin.messages().send(sender, "stats-more",
                        Map.of("count", String.valueOf(detections.size() - DETECTION_LIMIT)));
            }
        }
        if (!profile.devices.isEmpty()) {
            plugin.messages().send(sender, "stats-devices-header");
            for (Map.Entry<String, PlayerProfile.LinkStat> device : profile.devices.entrySet()) {
                long accounts = chain.devices().contains(device.getKey())
                        ? chain.members().stream()
                        .filter(member -> member.profile().devices.containsKey(device.getKey()))
                        .count()
                        : 1;
                plugin.messages().send(sender, "stats-device", Map.of(
                        "device", device.getKey(),
                        "accounts", String.valueOf(accounts)));
            }
        }
        if (!linked.isEmpty()) {
            plugin.messages().send(sender, "stats-accounts-header");
            for (AccountChain.Member member : linked) {
                String via = !member.sharedDevices().isEmpty()
                        ? "device " + String.join(",", member.sharedDevices()) : "IP";
                plugin.messages().send(sender, "stats-account", Map.of(
                        "player", member.profile().name,
                        "via", via,
                        "class", classDisplay(sender, member.profile().lastClass),
                        "mods", joinMods(member.profile().lastMods)));
            }
        }
    }

    private UUID resolveStored(CommandSender sender, String query) {
        Player online = Bukkit.getPlayerExact(query);
        if (online != null) {
            return online.getUniqueId();
        }
        if (plugin.stats() != null) {
            var found = plugin.stats().accountIdByName(query);
            if (found.isPresent()) {
                return found.get();
            }
        }
        try {
            UUID uuid = UUID.fromString(query);
            if (plugin.stats() != null && plugin.stats().profile(uuid).isPresent()) {
                return uuid;
            }
        } catch (IllegalArgumentException ignored) {
            // not a uuid
        }
        plugin.messages().send(sender, "unknown-player", Map.of("player", query));
        return null;
    }

    private void check(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        Classification classification = plugin.lastClassification(target.getUniqueId());
        if (classification == null) {
            plugin.messages().send(sender, "not-probed", Map.of("player", target.getName()));
            return;
        }
        printClassification(sender, target.getName(), classification);
    }

    private void printClassification(CommandSender sender, String player, Classification classification) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", player);
        placeholders.put("class", classDisplay(sender, classification.clientClass().name()));
        placeholders.put("detail", classification.detail() == null ? "-" : classification.detail());
        plugin.messages().send(sender, "check-header", placeholders);
        printEvidence(sender, classification.evidence());
    }

    private void printEvidence(CommandSender sender, List<Evidence> evidence) {
        if (evidence.isEmpty()) {
            plugin.messages().send(sender, "check-empty");
            return;
        }
        int shown = Math.min(EVIDENCE_LIMIT, evidence.size());
        for (int index = 0; index < shown; index++) {
            Evidence item = evidence.get(index);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("kind", String.valueOf(item.kind()));
            placeholders.put("detail", String.valueOf(item.detail()));
            placeholders.put("weight", String.valueOf(item.weight()));
            plugin.messages().send(sender, "check-line", placeholders);
        }
        if (evidence.size() > EVIDENCE_LIMIT) {
            plugin.messages().send(sender, "check-more",
                    Map.of("count", String.valueOf(evidence.size() - EVIDENCE_LIMIT)));
        }
    }

    private void scan(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        if (!sender.hasPermission("antiscope.scan")) {
            plugin.messages().send(sender, "no-permission");
            return;
        }
        plugin.messages().send(sender, "scan-started", Map.of("player", target.getName()));
        plugin.scan(target, true).thenAccept(classification -> plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (sender instanceof Player player && !player.isOnline()) {
                return;
            }
            plugin.messages().send(sender, "scan-finished", Map.of(
                    "player", target.getName(),
                    "class", classDisplay(sender, classification.clientClass().name())));
            printEvidence(sender, classification.evidence());
        }));
    }

    private void profile(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        String file = plugin.dumpProfile(target.getUniqueId(), target.getName());
        plugin.messages().send(sender, "profile-written", Map.of(
                "player", target.getName(),
                "file", String.valueOf(file)));
        playerCard(sender, target.getName());
    }

    private void whitelist(CommandSender sender, String[] args) {
        ModPolicy policy = plugin.modPolicy();
        if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
            List<String> allowed = policy.whitelist().stream()
                    .sorted(String.CASE_INSENSITIVE_ORDER).toList();
            plugin.messages().send(sender, "whitelist-header", Map.of(
                    "enabled", plugin.messages().text(sender, policy.whitelistEnabled() ? "word-yes" : "word-no"),
                    "action", policy.whitelistAction().name(),
                    "count", String.valueOf(allowed.size())));
            if (allowed.isEmpty()) {
                plugin.messages().send(sender, "whitelist-empty");
            } else {
                for (String mod : allowed) {
                    plugin.messages().send(sender, "whitelist-entry", Map.of("mod", mod));
                }
            }
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "enable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(true));
                plugin.messages().send(sender, "whitelist-enabled");
            }
            case "disable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(false));
                plugin.messages().send(sender, "whitelist-disabled");
            }
            case "add" -> {
                if (args.length < 3) {
                    plugin.messages().send(sender, "usage");
                    return;
                }
                plugin.setModPolicy(policy.addWhitelist(args[2]));
                plugin.messages().send(sender, "whitelist-added", Map.of("mod", args[2].toLowerCase(Locale.ROOT)));
            }
            case "remove" -> {
                if (args.length < 3) {
                    plugin.messages().send(sender, "usage");
                    return;
                }
                plugin.setModPolicy(policy.removeWhitelist(args[2]));
                plugin.messages().send(sender, "whitelist-removed", Map.of("mod", args[2].toLowerCase(Locale.ROOT)));
            }
            default -> plugin.messages().send(sender, "usage");
        }
    }

    private void blacklist(CommandSender sender, String[] args) {
        ModPolicy policy = plugin.modPolicy();
        if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
            List<ModPolicy.BlacklistEntry> entries = policy.blacklist().stream()
                    .sorted(Comparator.comparing(ModPolicy.BlacklistEntry::mod, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            plugin.messages().send(sender, "blacklist-header", Map.of("count", String.valueOf(entries.size())));
            if (entries.isEmpty()) {
                plugin.messages().send(sender, "blacklist-empty");
            } else {
                for (ModPolicy.BlacklistEntry entry : entries) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("mod", entry.mod());
                    placeholders.put("action", entry.action().name());
                    placeholders.put("duration", entry.duration());
                    placeholders.put("reason", entry.reason());
                    plugin.messages().send(sender, "blacklist-entry", placeholders);
                }
            }
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 3) {
                    plugin.messages().send(sender, "usage");
                    return;
                }
                String mod = args[2].toLowerCase(Locale.ROOT);
                ModPolicy.Action action = args.length > 3
                        ? ModPolicy.Action.parse(args[3], ModPolicy.Action.ALERT) : ModPolicy.Action.ALERT;
                String duration = args.length > 4 && BanDuration.isValid(args[4]) ? args[4] : "";
                int reasonStart = 3 + (args.length > 3 ? 1 : 0) + (duration.isEmpty() ? 0 : 1);
                String reason = args.length > reasonStart
                        ? String.join(" ", Arrays.copyOfRange(args, reasonStart, args.length)) : "Blacklisted mod";
                plugin.setModPolicy(policy.addBlacklist(mod, action, duration, reason));
                plugin.messages().send(sender, "blacklist-added", Map.of(
                        "mod", mod, "action", action.name(), "reason", reason));
            }
            case "remove" -> {
                if (args.length < 3) {
                    plugin.messages().send(sender, "usage");
                    return;
                }
                plugin.setModPolicy(policy.removeBlacklist(args[2]));
                plugin.messages().send(sender, "blacklist-removed",
                        Map.of("mod", args[2].toLowerCase(Locale.ROOT)));
            }
            default -> plugin.messages().send(sender, "usage");
        }
    }

    private void reload(CommandSender sender) {
        plugin.reloadPlugin();
        plugin.messages().send(sender, "reloaded", Map.of(
                "keys", String.valueOf(plugin.keys().enabledCount()),
                "pack", plugin.config().probes().pack().mode().name(),
                "alerts", String.valueOf(plugin.config().scoring().alertSuspicious())));
    }

    private Player resolve(CommandSender sender, String[] args, int index) {
        if (args.length <= index) {
            plugin.messages().send(sender, "usage");
            return null;
        }
        Player target = Bukkit.getPlayerExact(args[index]);
        if (target == null) {
            plugin.messages().send(sender, "player-offline", Map.of("player", args[index]));
        }
        return target;
    }

    private String classDisplay(CommandSender sender, String code) {
        String name = code == null || code.isBlank() ? "PENDING" : code;
        String label = plugin.messages().text(sender, "class-" + name);
        return label.isBlank() ? name : name + " — " + label;
    }

    private static String joinBrands(Collection<String> brands) {
        if (brands == null || brands.isEmpty()) {
            return "-";
        }
        return brands.stream()
                .filter(brand -> brand != null && !brand.isBlank())
                .map(BrandNormalizer::display)
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(Collectors.joining(", "));
    }

    private static String joinMods(Collection<String> mods) {
        if (mods == null || mods.isEmpty()) {
            return "-";
        }
        return mods.stream()
                .filter(mod -> mod != null && !mod.isBlank())
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(Collectors.joining(", "));
    }

    private static String formatTime(long millis) {
        if (millis <= 0L) {
            return "-";
        }
        return TIME_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filterPrefix(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("whitelist")) {
                return filterPrefix(List.of("add", "remove", "list", "enable", "disable"), args[1]);
            }
            if (sub.equals("blacklist")) {
                return filterPrefix(List.of("add", "remove", "list"), args[1]);
            }
            if (sub.equals("status") || sub.equals("stats") || sub.equals("check") || sub.equals("scan")
                    || sub.equals("profile")) {
                Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                for (Player player : Bukkit.getOnlinePlayers()) {
                    names.add(player.getName());
                }
                if ((sub.equals("status") || sub.equals("stats")) && plugin.stats() != null) {
                    for (PlayerProfile profile : plugin.stats().profiles()) {
                        if (profile.name != null && !profile.name.isBlank()) {
                            names.add(profile.name);
                        }
                    }
                }
                return filterPrefix(new ArrayList<>(names), args[1]);
            }
        }
        if (sub.equals("blacklist") && args.length == 4 && args[1].equalsIgnoreCase("add")) {
            return filterPrefix(List.of("ALERT", "KICK", "BAN"), args[3]);
        }
        return List.of();
    }
}
