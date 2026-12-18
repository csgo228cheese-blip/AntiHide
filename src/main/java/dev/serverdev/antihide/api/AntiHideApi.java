package dev.serverdev.antihide.api;

import dev.serverdev.antihide.eval.Classification;
import dev.serverdev.antihide.session.SessionSnapshot;
import org.bukkit.entity.Player;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public service of AntiHide, registered in Bukkit's {@code ServicesManager}. Other plugins can
 * query a player's client profile or start an on-demand probe.
 */
public interface AntiHideApi {

    /** The latest classification stored for the player, or {@code null} when none exists yet. */
    Classification classification(UUID uuid);

    /** The current client profile of the player, if a session exists. */
    Optional<SessionSnapshot> profile(UUID uuid);

    /** Starts an on-demand probe (bypasses the join delay and the pack mode). */
    CompletableFuture<Classification> scan(Player player);

    /** Re-classifies the current profile without sending any packet. */
    Classification classifyNow(Player player);
}