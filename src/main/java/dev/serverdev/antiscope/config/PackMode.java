package dev.serverdev.antiscope.config;

/**
 * When the silent shim resource pack is pushed to a player.
 *
 * <p>{@link #OFF} never sends it. {@link #JOIN} sends it as soon as the player is eligible (after
 * the join delay). {@link #MANUAL} only sends it from {@code /antiscope scan}.</p>
 */
public enum PackMode {
    OFF,
    JOIN,
    MANUAL
}