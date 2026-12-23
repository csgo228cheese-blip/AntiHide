package dev.serverdev.antiscope.config;

/**
 * Where the silent shim resource pack comes from.
 *
 * <p>{@link #OFF} never uses it. {@link #JOIN} pushes it as soon as the player is eligible (after
 * the join delay). {@link #MANUAL} only pushes it from {@code /antiscope scan}. {@link #SERVER}
 * means the pack is delivered by {@code server.properties} ({@code resource-pack} /
 * {@code resource-pack-sha1} / {@code require-resource-pack=true}); AntiScope does not push it
 * and only tracks the client's status reports for it.</p>
 */
public enum PackMode {
    OFF,
    JOIN,
    MANUAL,
    SERVER
}