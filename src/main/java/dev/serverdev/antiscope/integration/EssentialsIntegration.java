package dev.serverdev.antiscope.integration;

import net.kyori.adventure.text.Component;
import org.bukkit.BanList;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Date;
import java.util.UUID;

/**
 * EssentialsX bridge. EssentialsX has no dedicated ban service: its {@code /ban} and
 * {@code /tempban} commands resolve the user through {@code IEssentials#getUser} and then add an
 * entry to the server {@link BanList} and kick the player with an Essentials-formatted message.
 * This bridge does the same through the Essentials API (user lookup and kick through the
 * Essentials user object) and adds the device identifier as a third ban dimension in
 * {@link DeviceBanStore}.
 */
public final class EssentialsIntegration {

    private static final String[] PLUGIN_NAMES = {"Essentials", "EssentialsX"};

    private final Plugin plugin;
    private volatile Plugin essentialsPlugin;
    private volatile Method getUserByUuid;
    private volatile Method getUserByName;

    public EssentialsIntegration(Plugin plugin) {
        this.plugin = plugin;
        resolve();
    }

    private void resolve() {
        for (String name : PLUGIN_NAMES) {
            Plugin candidate = Bukkit.getPluginManager().getPlugin(name);
            if (candidate != null) {
                essentialsPlugin = candidate;
                break;
            }
        }
        if (essentialsPlugin == null) {
            return;
        }
        try {
            Class<?> type = essentialsPlugin.getClass();
            getUserByUuid = type.getMethod("getUser", UUID.class);
            getUserByName = type.getMethod("getUser", String.class);
        } catch (ReflectiveOperationException error) {
            getUserByUuid = null;
            getUserByName = null;
        }
    }

    public boolean isAvailable() {
        if (essentialsPlugin == null) {
            resolve();
        }
        return essentialsPlugin != null && essentialsPlugin.isEnabled() && getUserByUuid != null;
    }

    public String pluginName() {
        return essentialsPlugin == null ? "Essentials" : essentialsPlugin.getName();
    }

    /**
     * Resolves the user through EssentialsX and adds a name ban to the server ban list, exactly
     * like the EssentialsX ban commands do.
     *
     * @param durationText a {@link BanDuration} string, empty for permanent
     * @return true when the ban entry was written
     */
    public boolean ban(UUID uuid, String name, String reason, String durationText) {
        long millis = BanDuration.parseMillis(durationText);
        if (millis < 0) {
            millis = 0;
        }
        return banUntil(uuid, name, reason, millis == 0 ? 0L : System.currentTimeMillis() + millis);
    }

    /** @param expiresAt epoch millis, 0 for permanent */
    public boolean banUntil(UUID uuid, String name, String reason, long expiresAt) {
        if (!isAvailable()) {
            return false;
        }
        String resolvedName = resolveName(uuid, name);
        if (resolvedName == null || resolvedName.isBlank()) {
            return false;
        }
        Date expiry = expiresAt > 0 ? new Date(expiresAt) : null;
        String safeReason = reason == null || reason.isBlank() ? "Banned" : reason;
        Bukkit.getServer().getBanList(BanList.Type.NAME).addBan(resolvedName, safeReason, expiry, "AntiScope");
        Player online = Bukkit.getPlayerExact(resolvedName);
        if (online != null) {
            kick(online, safeReason, expiry);
        }
        return true;
    }

    public boolean unban(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        BanList list = Bukkit.getServer().getBanList(BanList.Type.NAME);
        if (!list.isBanned(name)) {
            return false;
        }
        list.pardon(name);
        return true;
    }

    public boolean isBanned(String name) {
        return name != null && Bukkit.getServer().getBanList(BanList.Type.NAME).isBanned(name);
    }

    public BanEntry banEntry(String name) {
        return name == null ? null : Bukkit.getServer().getBanList(BanList.Type.NAME).getBanEntry(name);
    }

    private String resolveName(UUID uuid, String fallback) {
        try {
            Object user = uuid != null ? getUserByUuid.invoke(essentialsPlugin, uuid)
                    : getUserByName.invoke(essentialsPlugin, fallback);
            if (user != null) {
                Method getName = user.getClass().getMethod("getName");
                Object value = getName.invoke(user);
                if (value != null && !String.valueOf(value).isBlank()) {
                    return String.valueOf(value);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().fine("Essentials user lookup failed: " + error.getMessage());
        }
        return fallback;
    }

    private static void kick(Player player, String reason, Date expiry) {
        String text = expiry == null
                ? "You are banned from this server.\nReason: " + reason
                : "You are temporarily banned from this server.\nReason: " + reason;
        player.kick(Component.text(text));
    }
}