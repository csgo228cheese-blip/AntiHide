package dev.serverdev.antihide.command;

import dev.serverdev.antihide.AntiHidePlugin;
import dev.serverdev.antihide.eval.Classification;
import dev.serverdev.antihide.eval.Evidence;
import dev.serverdev.antihide.integration.BanDuration;
import dev.serverdev.antihide.integration.DeviceBanStore;
import dev.serverdev.antihide.policy.ModPolicy;
import dev.serverdev.antihide.session.ClientSession;
import dev.serverdev.antihide.session.SessionSnapshot;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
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

public final class AntiHideCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("status", "stats", "check", "scan", "profile",
            "whitelist", "blacklist", "ban", "unban", "device", "reload");

    private final AntiHidePlugin plugin;

    public AntiHideCommand(AntiHidePlugin plugin) {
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
            sender.sendMessage(plugin.messages().get("usage"));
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
            case "ban" -> ban(sender, args);
            case "unban" -> unban(sender, args);
            case "device" -> device(sender, args);
            case "reload" -> reload(sender);
            default -> sender.sendMessage(plugin.messages().get("usage"));
        }
        return true;
    }

    private void status(CommandSender sender) {
        sender.sendMessage(plugin.messages().get("status", Map.of(
                "sessions", String.valueOf(plugin.sessions().size()),
                "probed", String.valueOf(plugin.probedCount()),
                "confirmed", String.valueOf(plugin.confirmedCount()),
                "alerts", String.valueOf(plugin.alertCount()),
                "grim", plugin.grim().status(),
                "tps", String.format(Locale.ROOT, "%.1f", Bukkit.getTPS()[0]))));
    }

    private void stats(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        ClientSession session = plugin.sessions().get(target.getUniqueId());
        if (session == null) {
            sender.sendMessage(plugin.messages().get("not-probed", Map.of("player", target.getName())));
            return;
        }
        Classification classification = plugin.lastClassification(target.getUniqueId());
        SessionSnapshot snapshot = session.snapshot(plugin.currentTick());
        sender.sendMessage(plugin.messages().get("stats", Map.of(
                "player", target.getName(),
                "class", classification == null ? "PENDING" : classification.clientClass().name(),
                "mods", classification == null ? "-" : String.join(", ", classification.mods()),
                "signals", classification == null ? "0" : String.valueOf(classification.score()),
                "brand", snapshot.brand(),
                "channels", String.valueOf(snapshot.channels().size()),
                "pack", snapshot.pack().name())));
    }

    private void check(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        Classification classification = plugin.lastClassification(target.getUniqueId());
        if (classification == null) {
            sender.sendMessage(plugin.messages().get("not-probed", Map.of("player", target.getName())));
            return;
        }
        sender.sendMessage(plugin.messages().get("check-header", Map.of(
                "player", target.getName(), "class", classification.clientClass().name())));
        for (Evidence evidence : classification.evidence()) {
            sender.sendMessage(plugin.messages().get("check-line", Map.of(
                    "kind", evidence.kind(), "detail", evidence.detail())));
        }
    }

    private void scan(CommandSender sender, String[] args) {
        Player target = resolve(sender, args, 1);
        if (target == null) {
            return;
        }
        if (!sender.hasPermission("antihide.scan")) {
            sender.sendMessage(plugin.messages().get("no-permission"));
            return;
        }
        sender.sendMessage(plugin.messages().get("scan-started", Map.of("player", target.getName())));
        plugin.scan(target, true).thenAccept(classification -> plugin.getServer().getScheduler().runTask(plugin,
                () -> sender.sendMessage(plugin.messages().get("scan-finished", Map.of(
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
        sender.sendMessage(plugin.messages().get("profile-written", Map.of("file", String.valueOf(file))));
    }

    private void whitelist(CommandSender sender, String[] args) {
        ModPolicy policy = plugin.modPolicy();
        if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
            sender.sendMessage(plugin.messages().get("whitelist-status", Map.of(
                    "enabled", String.valueOf(policy.whitelistEnabled()),
                    "action", policy.whitelistAction().name(),
                    "allowed", policy.whitelist().isEmpty() ? "-" : String.join(", ", policy.whitelist()))));
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "enable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(true));
                sender.sendMessage(plugin.messages().get("whitelist-enabled"));
            }
            case "disable" -> {
                plugin.setModPolicy(policy.withWhitelistEnabled(false));
                sender.sendMessage(plugin.messages().get("whitelist-disabled"));
            }
            case "add" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get("usage"));
                    return;
                }
                plugin.setModPolicy(policy.addWhitelist(args[2]));
                sender.sendMessage(plugin.messages().get("whitelist-added", Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            case "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get("usage"));
                    return;
                }
                plugin.setModPolicy(policy.removeWhitelist(args[2]));
                sender.sendMessage(plugin.messages().get("whitelist-removed", Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            default -> sender.sendMessage(plugin.messages().get("usage"));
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
            sender.sendMessage(plugin.messages().get("blacklist-status", Map.of(
                    "entries", entries.isEmpty() ? "-" : String.join(", ", entries))));
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get("usage"));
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
                sender.sendMessage(plugin.messages().get("blacklist-added", Map.of(
                        "mod", mod, "action", action.name(), "reason", reason)));
            }
            case "remove" -> {
                if (args.length < 3) {
                    sender.sendMessage(plugin.messages().get("usage"));
                    return;
                }
                plugin.setModPolicy(policy.removeBlacklist(args[2]));
                sender.sendMessage(plugin.messages().get("blacklist-removed",
                        Map.of("mod", args[2].toLowerCase(Locale.ROOT))));
            }
            default -> sender.sendMessage(plugin.messages().get("usage"));
        }
    }

    private void ban(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().get("usage"));
            return;
        }
        String target = args[1];
        String duration = plugin.config().integrations().essentials().banDuration();
        int reasonStart = 2;
        if (args.length > 2 && BanDuration.isValid(args[2]) && !args[2].isBlank()) {
            duration = args[2];
            reasonStart = 3;
        }
        String reason = args.length > reasonStart
                ? String.join(" ", Arrays.copyOfRange(args, reasonStart, args.length))
                : "Banned by AntiHide";
        if (plugin.banPlayer(target, duration, reason)) {
            sender.sendMessage(plugin.messages().get("banned", Map.of(
                    "player", target, "duration", duration.isBlank() ? "permanent" : duration, "reason", reason)));
        } else {
            sender.sendMessage(plugin.messages().get("ban-failed", Map.of("player", target)));
        }
    }

    private void unban(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().get("usage"));
            return;
        }
        if (plugin.unbanPlayer(args[1])) {
            sender.sendMessage(plugin.messages().get("unbanned", Map.of("player", args[1])));
        } else {
            sender.sendMessage(plugin.messages().get("unban-none", Map.of("player", args[1])));
        }
    }

    private void device(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(plugin.messages().get("usage"));
            return;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(args[1]);
        UUID uuid = offline == null ? null : offline.getUniqueId();
        String device = uuid == null ? null : plugin.deviceStore().deviceOf(uuid);
        if (device == null) {
            sender.sendMessage(plugin.messages().get("no-device", Map.of("player", args[1])));
            return;
        }
        List<String> accounts = plugin.deviceStore().accountsOf(device).stream()
                .map(id -> {
                    String name = plugin.deviceStore().nameOf(id);
                    return name == null ? id.toString() : name;
                }).toList();
        DeviceBanStore.BanRecord ban = plugin.deviceBanStore().active(device, System.currentTimeMillis());
        sender.sendMessage(plugin.messages().get("device-info", Map.of(
                "player", args[1],
                "device", device,
                "accounts", String.join(", ", accounts),
                "banned", ban == null ? "no" : "yes (" + ban.reason + ")")));
    }

    private void reload(CommandSender sender) {
        plugin.reloadPlugin();
        sender.sendMessage(plugin.messages().get("reloaded", Map.of(
                "keys", String.valueOf(plugin.keys().enabledCount()),
                "pack", plugin.config().probes().pack().mode().name(),
                "alerts", String.valueOf(plugin.config().scoring().alertSuspicious()))));
    }

    private Player resolve(CommandSender sender, String[] args, int index) {
        if (args.length <= index) {
            sender.sendMessage(plugin.messages().get("usage"));
            return null;
        }
        Player target = Bukkit.getPlayerExact(args[index]);
        if (target == null) {
            sender.sendMessage(plugin.messages().get("unknown-player", Map.of("player", args[index])));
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
            if (sub.equals("ban") || sub.equals("unban") || sub.equals("device")
                    || sub.equals("stats") || sub.equals("check") || sub.equals("scan")
                    || sub.equals("profile")) {
                List<String> names = new ArrayList<>();
                for (Player player : Bukkit.getOnlinePlayers()) {
                    names.add(player.getName());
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