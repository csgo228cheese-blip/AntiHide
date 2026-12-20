package dev.serverdev.antiscope.keys;

public enum ModCategory {
    /** Cheat client or cheat addon. */
    HACK,
    /** Not a cheat by itself, but on most servers not allowed (freecam, xray, baritone). */
    DISALLOWED,
    /** Useful to know about (voice chat, minimap, sodium); never a cheat. */
    UTILITY,
    /** Informational only. */
    INFO
}