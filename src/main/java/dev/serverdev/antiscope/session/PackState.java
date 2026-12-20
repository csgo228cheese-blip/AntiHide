package dev.serverdev.antiscope.session;

public enum PackState {
    /** The pack-shim is disabled or the player is not eligible. */
    NOT_USED,
    /** A pack was sent and the client has not reported a final status yet. */
    WAITING,
    /** The client reported SUCCESSFULLY_LOADED. */
    LOADED,
    /** The client declined, discarded or failed to download the pack. */
    BYPASSED,
    /** The pack downloaded but the client could not reload resources. */
    FAILED
}