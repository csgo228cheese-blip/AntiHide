package dev.serverdev.antiscope.integration;

/**
 * The single external AntiCheat check AntiScope owns. One flag is recorded per confirmed result;
 * the verbose payload carries the class, the resolved mods and the evidence, so AntiCheat history
 * keeps the proof without multiplying violation levels.
 */
public record GrimCheck(String id, String name, String configName, String description) {

    public static final GrimCheck INSTANCE = new GrimCheck(
            "antiscope",
            "AntiScope",
            "AntiScope",
            "Client mod detection: resolved translation/keybind probes, pack shim, brand and channels");
}