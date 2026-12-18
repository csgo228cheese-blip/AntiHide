package dev.serverdev.antihide.command;

import dev.serverdev.antihide.AntiHidePlugin;
import dev.serverdev.antihide.eval.Classification;
import dev.serverdev.antihide.eval.Evidence;
import dev.serverdev.antihide.session.ClientSession;
import dev.serverdev.antihide.session.SessionSnapshot;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public final class AntiHideCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("status", "stats", "check", "scan", "profile", "reload");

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
        if (args.length == 2 && !args[0].equalsIgnoreCase("reload") && !args[0].equalsIgnoreCase("status")) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filterPrefix(names, args[1]);
        }
        return List.of();
    }
}