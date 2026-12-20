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
 * MiniMessage messages from {@code messages.yml}/{@code messages_ru_RU.yml}. Missing keys fall back
 * to the bundled English file, and player senders follow their Minecraft locale when enabled.
 */
public final class Messages {

    private final Plugin plugin;
    private volatile FileConfiguration en;
    private volatile FileConfiguration ru;
    private volatile FileConfiguration defaults;
    private volatile String language = "en_EN";
    private volatile boolean playerLocale = true;

    public Messages(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        en = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "messages.yml"));
        ru = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "messages_ru_RU.yml"));
        String configured = plugin.getConfig().getString("language", "en_EN");
        language = configured.equalsIgnoreCase("ru_RU") ? "ru_RU" : "en_EN";
        playerLocale = plugin.getConfig().getBoolean("player-locale", true);
        try (InputStream stream = plugin.getResource("messages.yml")) {
            if (stream != null) {
                defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            defaults = null;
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
        FileConfiguration file = select(sender);
        String raw = file.getString(key);
        if (raw == null && en != null) {
            raw = en.getString(key);
        }
        if (raw == null && defaults != null) {
            raw = defaults.getString(key);
        }
        if (raw == null) {
            raw = key;
        }
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            raw = raw.replace("%" + entry.getKey() + "%", entry.getValue());
        }
        return MiniMessage.miniMessage().deserialize(raw);
    }

    private FileConfiguration select(CommandSender sender) {
        if (playerLocale && sender instanceof Player player
                && "ru".equalsIgnoreCase(player.locale().getLanguage()) && ru != null) {
            return ru;
        }
        return "ru_RU".equals(language) && ru != null ? ru : en;
    }
}