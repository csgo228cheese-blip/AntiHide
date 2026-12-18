package dev.serverdev.antihide.config;

/**
 * When the silent shim resource pack is pushed to a player.
 *
 * <p>{@link #OFF} never sends it. {@link #JOIN} sends it as soon as the player is eligible.
 * {@link #DEFERRED} sends it only when a cheap signal (a blocked sign probe, a contradictory
 * brand) makes the extra precision worth the resource reload. {@link #MANUAL} only sends it from
 * {@code /antihide scan}.</p>
 */
public enum PackMode {
    OFF,
    JOIN,
    DEFERRED,
    MANUAL
}