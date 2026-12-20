package dev.serverdev.antiscope.probe;

/**
 * What a probe learned about one key.
 */
public enum SignalKind {
    /** The client resolved the key to the mod's own translation. */
    RESOLVED(90),
    /** The client answered with the shim value from the server pack. */
    PACK_SHIM(70),
    /** The client answered with a value that belongs to the mod, not to the server shim. */
    PACK_LABEL(80),
    /** The client echoed the raw key: a translation filter, or a mod that keeps strings outside lang. */
    RAW_KEY(60),
    /** The client answered with the random fallback: the key is not in its language. */
    FALLBACK(50),
    /** The client cleared the line. */
    BLANK(40),
    /** No answer at all for this line. */
    NO_REPLY(30),
    /** The control line came back raw: the whole batch is filtered. */
    FILTERED_CONTROL(100);

    private final int strength;

    SignalKind(int strength) {
        this.strength = strength;
    }

    public int strength() {
        return strength;
    }

    public boolean isResolution() {
        return this == RESOLVED || this == PACK_LABEL;
    }

    public boolean isEvasion() {
        return this == RAW_KEY || this == FILTERED_CONTROL;
    }
}