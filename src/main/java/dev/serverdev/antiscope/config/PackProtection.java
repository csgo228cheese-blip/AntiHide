package dev.serverdev.antiscope.config;

/** How the generated probe pack is stored. */
public enum PackProtection {
    /** A normal ZIP, readable by every archiver. Useful for debugging. */
    NONE,
    /**
     * Extraction-protected ZIP in the spirit of PackSquash's {@code disregard} level: the client
     * reads it through the central directory, while common unpackers reject it. Obfuscation, not
     * encryption — see {@code ObfuscatedZipWriter}.
     */
    OBFUSCATED
}