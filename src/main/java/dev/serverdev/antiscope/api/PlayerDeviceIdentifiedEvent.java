package dev.serverdev.antiscope.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired asynchronously when AntiScope records a new cache-fingerprint device id for an account.
 * Consumers that need to touch the world/player must schedule onto the player's region thread.
 */
public final class PlayerDeviceIdentifiedEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID uuid;
    private final String deviceId;

    public PlayerDeviceIdentifiedEvent(UUID uuid, String deviceId) {
        super(true);
        this.uuid = uuid;
        this.deviceId = deviceId;
    }

    public UUID getUniqueId() {
        return uuid;
    }

    public String getDeviceId() {
        return deviceId;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}