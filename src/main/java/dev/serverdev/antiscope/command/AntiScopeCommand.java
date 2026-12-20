package dev.serverdev.antiscope.command;

import dev.serverdev.antiscope.AntiScopePlugin;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.Evidence;
import dev.serverdev.antiscope.integration.BanDuration;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.session.ClientSession;
import dev.serverdev.antiscope.session.SessionSnapshot;
import dev.serverdev.antiscope.stats.AccountChain;
import dev.serverdev.antiscope.stats.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class AntiScopeCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("status", "stats", "check", "scan", "profile",
            "whitelist", "blacklist", "reload");

    private final AntiScopePlugin plugin;

    public AntiScopeCommand(AntiScopePlugin plugin) {
        this.plugin = plugin;
    }

    public static List<String> subcommands() {
        return SUBCOMMANDS;
    }

    public static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(lower)).toList();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(plugin.messages().get(sender, "usage"));
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> status(sender);
            case "stats" -> stats(sender, args);
            case "check" -> check(sender, args);
            case "scan" -> scan(sender, args);
            case "profile" -> profile(sender, args);
            case "whitelist" -> whitelist(sender, args);
            case "blacklist" -> blacklist(sender, args);
            case "reload" -> reload(sender);
            default -> sender.sendMessage(plugin.messages().get(sender, "usage"));
        }
        return true;
    }

    private void status(CommandSender sender) {
        sender.sendMessage(plugin.messages().get(sender, "status", Map.of(
                "sessions", String.valueOf(plugin.sessions().size()),
                "probed", String.valueOf(plugin.probedCount()),
                "confirmed", String.valueOf(plugin.confirmedCount()),
                "alerts", String.valueOf(plugin.alertCount()),
                "grim", plugin.grim().status(),
                "tps", String.format(Locale.ROOT, "%.1f", Bukkit.getTPS()[0]))));
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length <= 1) {
            sender.sendMessage(plugin.messages().get(sender, "usage"));
            return;
        }
        String query = args[1];
        UUID uuid = resolveStored(sender, query);
        if (uuid == null) {
            return;
        }
        PlayerProfile profile = plugin.stats() == null ? null : plugin.stats().profile(uuid).orElse(null);
        if (profile == null) {
            sender.sendMessage(plugin.messages().get(sender, "not-probed", Map.of("player", query)));
            return;
        }
        AccountChain chain = plugin.stats().chain(uuid);
        String linked = chain.members().stream()
                .filter(member -> !member.profile().uuid.equals(profile.uuid))
                .map(member -> member.profile().name)
                .reduce((a, b) -> a + ", " + b).orElse("-");
        String mods = profile.lastMods.isEmpty()
                ? (profile.mods.isEmpty() ? "-" : String.join(", ", profile.mods.keySet()))
                : String.join(", ", profile.lastMods);
        String detections = profile.detections.isEmpty() ? "-"
                : String.join(", ", profile.detections.keySet().stream().limit(6).toList());
        Map<String, String> placeholders = new java.util.HashMap<>();
        placeholders.put("player", profile.name);
        placeholders.put("uuid", profile.uuid);
        placeholders.put("class", profile.lastClass == null ? "PENDING" : profile.lastClass);
        placeholders.put("mods", mods);
        placeholders.put("signals", String.valueOf(profile.lastScore));
        placeholders.put("detections", detections);
        placeholders.put("brand", profile.brands.isEmpty() ? "-" : String.join(", ", profile.brands.keySet()));
        placeholders.put("channels", String.valueOf(profile.channels.size()));
        placeholders.put("pack", String.valueOf(profile.knownPacks.size()));
        placeholders.put("devices", String.valueOf(profile.devices.size()));
        placeholders.put("accounts", linked);
        placeholders.put("joins", String.valueOf(profile.joins));
        sender.sendMessage(plugin.messages().get(sender, "stats", placeholders));
        profile.detections.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue().lastSeen, a.getValue().lastSeen))
                .limit(8)
                .forEach(entry -> sender.sendMessage(plugin.messages().get(sender, "stats-detection", Map.of(
                        "detection", entry.getKey(),
                        "count", String.valueOf(entry.getValue().count)))));
        for (Map.Entry<String, PlayerProfile.LinkStat> device : profile.devices.entrySet()) {
            sender.sendMessage(plugin.messages().get(sender, "stats-device", Map.of(
                    "device", device.getKey(),
                    "accounts", String.valueOf(chain.devices().contains(device.getKey())
                            ? chain.members().stream().filter(m -> m.profile().devices.containsKey(device.getKey())).count()
                            : 1))));
        }
        for (AccountChain.Member member : chain.members()) {
            if (member.profile().uuid.equals(profile.uuid)) {
                continue;
            }
            String via = !member.sharedDevices().isEmpty() ? "device "
                    + String.join(",", member.sharedDevices()) : "IP";
            sender.sendMessage(plugin.messages().get(sender, "stats-account", Map.of(
                    "player", member.profile().name,
                    "via", via,
                    "class", member.profile().lastClass == null ? "PENDING" : member.profile().lastClass,
                    "mods", member.profile().lastMods.isEmpty() ? "-" : String.join(", ", member.profile().lastMods))));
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
        sender.sendMessage(plugin.messages().get(sender, "unknown-player", Map.of("player", query)));
        return null;
    }

    private void check(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        Classification classification = plugin.lastClassification(target.getUniqueId());
        if (classification == null) {
            sender.sendMessage(plugin.messages().get(sender, "not-probed", Map.of("player", target.getName())));
            return;
        }
        sender.sendMessage(plugin.messages().get(sender, "check-header", Map.of(
                "player", target.getName(), "class", classification.clientClass().name())));
        for (Evidence evidence : classification.evidence()) {
            sender.sendMessage(plugin.messages().get(sender, "check-line", Map.of(
                    "kind", evidence.kind(), "detail", evidence.detail())));
        }
    }

    private void scan(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        if (!sender.hasPermission("antiscope.scan")) {
            sender.sendMessage(plugin.messages().get(sender, "no-permission"));
            return;
        }
        sender.sendMessage(plugin.messages().get(sender, "scan-started", Map.of("player", target.getName())));
        plugin.scan(target, true).thenAccept(classification -> plugin.getServer().getScheduler().runTask(plugin,
                () -> sender.sendMessage(plugin.messages().get(sender, "scan-finished", Map.of(
                        "player", target.getName(),
                        "class", classification.clientClass().name(),
                        "detail", classification.detail())))));
    }

    private void profile(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        String file = plugin.dumpProfile(target.getUniqueId(), target.getName());
        sender.sendMessage(plugin.messages().get(sender, "profile-written", Map.of("file", String.valueOf(file))));
    }

    private void whitelist(CommandSender sender, String[] args) {
        ModPolicy policy = plugin.modPolicy();
        if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
            sender.sendMessage(plugin.messages().get(sender, "whitelist-status", Map.of(
                    "enabled", String.valueOf(policy.whitelistEnabled()),
                    "action", policy.whitelistAction().name(),
                    "allowed", policy.whitelist().isEmpty() ? "-" : String.join(", ", policy.whitelist()))));
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "enable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(true));
                sender.sendMessage(plugin.messages().get(sender, "whitelist-enabled"));
            }
            case "disable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(false));
                sender.sendMessage(plugin.messages().get(sender, "whitelist-disabled"));
            }
            case "add" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get(sender, "usage"));
                    return;
                }
                plugin.setModPolicy(policy.addWhitelist(args[2]));
                sender.sendMessage(plugin.messages().get(sender, "whitelist-added", Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            case "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get(sender, "usage"));
                    return;
                }
                plugin.setModPolicy(policy.removeWhitelist(args[2]));
                sender.sendMessage(plugin.messages().get(sender, "whitelist-removed", Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            default -> sender.sendMessage(plugin.messages().get(sender, "usage"));
        }
    }

    private void blacklist(CommandSender sender, String[] args) {
        ModPolicy policy = plugin.modPolicy();
        if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
            List<String> entries = policy.blacklist().stream()
                    .map(entry -> entry.mod() + "=" + entry.action()
                            + (entry.duration().isBlank() ? "" : "/" + entry.duration()))
                    .sorted()
                    .toList();
            sender.sendMessage(plugin.messages().get(sender, "blacklist-status", Map.of(
                    "entries", entries.isEmpty() ? "-" : String.join(", ", entries))));
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get(sender, "usage"));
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
                sender.sendMessage(plugin.messages().get(sender, "blacklist-added", Map.of(
                        "mod", mod, "action", action.name(), "reason", reason)));
            }
            case "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get(sender, "usage"));
                    return;
                }
                plugin.setModPolicy(policy.removeBlacklist(args[2]));
                sender.sendMessage(plugin.messages().get(sender, "blacklist-removed",
                        Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            default -> sender.sendMessage(plugin.messages().get(sender, "usage"));
        }
    }

    private void reload(CommandSender sender) {
        plugin.reloadPlugin();
        sender.sendMessage(plugin.messages().get(sender, "reloaded", Map.of(
                "keys", String.valueOf(plugin.keys().enabledCount()),
                "pack", plugin.config().probes().pack().mode().name(),
                "alerts", String.valueOf(plugin.config().scoring().alertSuspicious()))));
    }

    private Player resolve(CommandSender sender, String[] args, int index) {
        if (args.length <= index) {
            sender.sendMessage(plugin.messages().get(sender, "usage"));
            return null;
        }
        Player target = Bukkit.getPlayerExact(args[index]);
        if (target == null) {
            sender.sendMessage(plugin.messages().get(sender, "unknown-player", Map.of("player", args[index])));
        }
        return target;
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
            if (sub.equals("stats") || sub.equals("check") || sub.equals("scan")
                    || sub.equals("profile")) {
                List<String> names = new ArrayList<>();
                for (Player player : Bukkit.getOnlinePlayers()) {
                    names.add(player.getName());
                }
                if (sub.equals("stats") && plugin.stats() != null) {
                    for (PlayerProfile profile : plugin.stats().profiles()) {
                        if (!names.contains(profile.name)) {
                            names.add(profile.name);
                        }
                    }
                }
                return filterPrefix(names, args[1]);
            }
        }
        if (sub.equals("blacklist") && args.length == 4 && args[1].equalsIgnoreCase("add")) {
            return filterPrefix(List.of("ALERT", "KICK", "BAN"), args[3]);
        }
        return List.of();
    }
}