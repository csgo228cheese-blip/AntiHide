package dev.serverdev.antiscope.integration;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Detects Bedrock players coming through Geyser/Floodgate. They do not resolve translation
 * components on the Java path, so every active probe must skip them.
 */
public final class BedrockDetector {

    private static final String FLOODGATE_PLUGIN = "floodgate";
    private final Method floodgateCheck;

    public BedrockDetector() {
        Method check = null;
        try {
            Plugin floodgate = Bukkit.getPluginManager().getPlugin(FLOODGATE_PLUGIN);
            if (floodgate != null) {
                Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi",
                        true, floodgate.getClass().getClassLoader());
                Object instance = api.getMethod("getInstance").invoke(null);
                check = api.getMethod("isFloodgatePlayer", UUID.class);
                check.setAccessible(true);
                this.floodgateInstance = instance;
            }
        } catch (Throwable ignored) {
            // Floodgate is optional; without it only the name and UUID heuristics apply.
        }
        this.floodgateCheck = check;
    }

    private Object floodgateInstance;

    public boolean isBedrock(Player player) {
        if (player == null) {
            return false;
        }
        return isBedrockName(player.getName())
                || isBedrockUuid(player.getUniqueId())
                || isFloodgatePlayer(player.getUniqueId());
    }

    public static boolean isBedrockName(String name) {
        return name != null && (name.startsWith(".") || name.startsWith("*"));
    }

    public static boolean isBedrockUuid(UUID uuid) {
        return uuid != null && uuid.getMostSignificantBits() == 0L;
    }

    public boolean isFloodgatePlayer(UUID uuid) {
        if (floodgateCheck == null || floodgateInstance == null || uuid == null) {
            return false;
        }
        try {
            Object result = floodgateCheck.invoke(floodgateInstance, uuid);
            return Boolean.TRUE.equals(result);
        } catch (Throwable error) {
            return false;
        }
    }

    public boolean isAvailable() {
        return floodgateCheck != null;
    }
}