package dev.serverdev.antiscope.api;

import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.session.SessionSnapshot;
import dev.serverdev.antiscope.stats.AccountChain;
import dev.serverdev.antiscope.stats.PlayerProfile;
import org.bukkit.entity.Player;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Public service of AntiScope, registered in Bukkit's {@code ServicesManager}. Other plugins can
 * query a player's client profile or start an on-demand probe.
 */
public interface AntiScopeApi {

    /** The latest classification stored for the player, or {@code null} when none exists yet. */
    Classification classification(UUID uuid);

    /** The current client profile of the player, if a session exists. */
    Optional<SessionSnapshot> profile(UUID uuid);

    /**
     * The last cache-fingerprint device id recorded for this account. Empty when the device
     * fingerprint is disabled or this account has not completed a fingerprint yet.
     */
    Optional<String> deviceId(UUID uuid);

    /** Starts an on-demand probe (bypasses the join delay and the pack mode). */
    CompletableFuture<Classification> scan(Player player);

    /** Re-classifies the current profile without sending any packet. */
    Classification classifyNow(Player player);

    /** Persistent statistics of an account, including offline accounts. */
    Optional<PlayerProfile> statistics(UUID uuid);

    /** Persistent statistics found by current or previous name. */
    Optional<PlayerProfile> statisticsByName(String name);

    /** Resolves an account id from a current or previous name. */
    Optional<UUID> accountIdByName(String name);

    /** Accounts connected to this account through a shared device id or IP. */
    AccountChain chain(UUID uuid);

    /** Accounts connected to a device id. */
    AccountChain chainByDevice(String deviceId);
}