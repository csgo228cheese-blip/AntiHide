package dev.serverdev.antiscope.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * MiniMessage messages from {@code messages.yml}/{@code messages_ru_RU.yml}. A file on disk
 * overrides the bundled resource; missing keys fall back to the bundled text of the selected
 * language and then to English. Multi-line templates are sent as separate chat lines by
 * {@link #send(CommandSender, String, Map)}.
 */
public final class Messages {

    private final Plugin plugin;
    private volatile FileConfiguration en;
    private volatile FileConfiguration ru;
    private volatile FileConfiguration bundledEn;
    private volatile FileConfiguration bundledRu;
    private volatile String language = "en_EN";
    private volatile boolean playerLocale = true;

    public Messages(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File folder = plugin.getDataFolder();
        en = YamlConfiguration.loadConfiguration(new File(folder, "messages.yml"));
        ru = YamlConfiguration.loadConfiguration(new File(folder, "messages_ru_RU.yml"));
        bundledEn = loadBundled("messages.yml");
        bundledRu = loadBundled("messages_ru_RU.yml");
        String configured = plugin.getConfig().getString("language", "en_EN");
        language = configured != null && configured.equalsIgnoreCase("ru_RU") ? "ru_RU" : "en_EN";
        playerLocale = plugin.getConfig().getBoolean("player-locale", true);
    }

    private FileConfiguration loadBundled(String name) {
        try (InputStream stream = plugin.getResource(name)) {
            if (stream == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (Exception error) {
            plugin.getLogger().warning("Could not read bundled " + name + ": " + error.getMessage());
            return null;
        }
    }

    public Component get(String key) {
        return get(null, key, Map.of());
    }

    public Component get(String key, Map<String, String> placeholders) {
        return get(null, key, placeholders);
    }

    public Component get(CommandSender sender, String key) {
        return get(sender, key, Map.of());
    }

    public Component get(CommandSender sender, String key, Map<String, String> placeholders) {
        String raw = resolveRaw(sender, key);
        return MiniMessage.miniMessage().deserialize(apply(raw == null ? key : raw, placeholders));
    }

    public void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    /** Sends a template line by line, so a multi-line message becomes separate chat lines. */
    public void send(CommandSender sender, String key, Map<String, String> placeholders) {
        String raw = resolveRaw(sender, key);
        for (String line : apply(raw == null ? key : raw, placeholders).split("\n", -1)) {
            if (!line.isEmpty()) {
                sender.sendMessage(MiniMessage.miniMessage().deserialize(line));
            }
        }
    }

    /** Raw template for the selected language, or an empty string when the key is absent. */
    public String text(CommandSender sender, String key) {
        String raw = resolveRaw(sender, key);
        return raw == null ? "" : raw;
    }

    private String resolveRaw(CommandSender sender, String key) {
        boolean russian = russian(sender);
        String raw = rawString(russian ? ru : en, key);
        if (raw != null) {
            return raw;
        }
        raw = rawString(russian ? bundledRu : bundledEn, key);
        if (raw != null) {
            return raw;
        }
        if (russian) {
            raw = rawString(bundledEn, key);
            if (raw != null) {
                return raw;
            }
        }
        return null;
    }

    /** Only plain string values count: a dot-path section conflict (e.g. {@code alert.console}) is skipped. */
    static String rawString(FileConfiguration file, String key) {
        if (file == null) {
            return null;
        }
        Object value = file.get(key);
        return value instanceof String string ? string : null;
    }

    static String apply(String raw, Map<String, String> placeholders) {
        String result = raw;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace("%" + entry.getKey() + "%", escape(entry.getValue()));
        }
        return result;
    }

    /**
     * Escapes MiniMessage syntax in substituted values: client-controlled strings (brand, mod
     * names, custom reasons) must never turn into chat formatting tags or swallow backslashes.
     */
    static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if (c == '\\' || c == '<') {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    private boolean russian(CommandSender sender) {
        String playerLanguage = sender instanceof Player player ? player.locale().getLanguage() : null;
        return russian(playerLanguage, playerLocale, language);
    }

    /** A player follows their own locale when enabled; console and offline-style senders use the configured one. */
    static boolean russian(String playerLanguage, boolean playerLocale, String configured) {
        if (playerLanguage != null && playerLocale) {
            return "ru".equalsIgnoreCase(playerLanguage);
        }
        return "ru_RU".equalsIgnoreCase(configured);
    }
}
