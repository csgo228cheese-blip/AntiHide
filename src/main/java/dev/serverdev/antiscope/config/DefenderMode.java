package dev.serverdev.antiscope.config;

/**
 * What AntiScope does when a client shows defender/anti-detection behaviour: translation
 * filtering, pack spoofing/bypass or blocked sign probes.
 */
public enum DefenderMode {
    /** Do nothing beyond the normal alert. */
    OFF,
    /** Alert only, never disconnect or ban. */
    ALERT,
    /** Disconnect on every join until the defender is removed; the player can rejoin after removal. */
    KICK,
    /** Ban the account (and device when Essentials is present); empty duration means permanent. */
    BAN
}
