package dev.serverdev.antihide.api;

import dev.serverdev.antihide.eval.Classification;
import dev.serverdev.antihide.session.SessionSnapshot;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired (async) when a probe run produced a classification for a player. */
public final class PlayerClientClassifiedEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID uuid;
    private final String name;
    private final Classification classification;

    public PlayerClientClassifiedEvent(UUID uuid, String name, Classification classification) {
        super(true);
        this.uuid = uuid;
        this.name = name;
        this.classification = classification;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public Classification classification() {
        return classification;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}