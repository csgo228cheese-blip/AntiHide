package dev.serverdev.antihide.text;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * MiniMessage messages from {@code messages.yml}. Missing keys fall back to the bundled file, so a
 * user message file that predates a release still renders every alert.
 */
public final class Messages {

    private final Plugin plugin;
    private volatile FileConfiguration messages;
    private volatile FileConfiguration defaults;

    public Messages(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        messages = YamlConfiguration.loadConfiguration(new java.io.File(plugin.getDataFolder(), "messages.yml"));
        try (InputStream stream = plugin.getResource("messages.yml")) {
            if (stream != null) {
                defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            defaults = null;
        }
    }

    public Component get(String key, Map<String, String> placeholders) {
        String raw = messages.getString(key);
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

    public Component get(String key) {
        return get(key, Map.of());
    }
}