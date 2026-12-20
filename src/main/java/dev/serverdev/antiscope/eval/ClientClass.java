package dev.serverdev.antiscope.eval;

public enum ClientClass {
    /** No mod resolved, no filter, no contradictory signal. */
    CLEAN,
    /** Mods resolved, but nothing that warrants an alert on its own. */
    LIKELY_MOD,
    /** No reply, a bypassed pack or a contradictory brand: worth a look, never a punishment. */
    SUSPICIOUS,
    /** A disallowed utility (freecam, xray, baritone) resolved. */
    CONFIRMED_MOD,
    /** A cheat client resolved with at least two independent signals. */
    CONFIRMED_CHEAT,
    /** The client filters server translations: a protection mod is present. */
    EVASION
}