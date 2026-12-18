package net.modfingerprint.pack;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Canonical shim string constants — must match the values inside the probe pack's
 * {@code assets/minecraft/lang/en_us.json}. Both the pack file and the detection
 * seeds reference this class so they stay in sync.
 *
 * <p>If you change a value here, regenerate the probe pack lang file accordingly
 * (and update the served pack on the file host + recompute its SHA-1).
 */
public final class ProbeShimStrings {

    private ProbeShimStrings() {}

    public static final String CANARY_KEY = "modfingerprint.probe.alive";
    public static final String CANARY_SHIM = "MFP_PROBE_pack_loaded";

    public static final String METEOR_OPEN_GUI_KEY   = "key.meteor-client.open-gui";
    public static final String METEOR_OPEN_GUI_SHIM  = "MFP_PROBE_meteor_open";

    public static final String WURST_ZOOM_KEY        = "key.wurst.zoom";
    public static final String WURST_ZOOM_SHIM       = "MFP_PROBE_wurst_zoom";

    public static final String FREECAM_TOGGLE_KEY    = "key.freecam.toggle";
    public static final String FREECAM_TOGGLE_SHIM   = "MFP_PROBE_freecam_toggle";

    public static final String BARITONE_TOGGLE_KEY   = "key.baritone.toggle";
    public static final String BARITONE_TOGGLE_SHIM  = "MFP_PROBE_baritone_toggle";

    /** Returns an insertion-ordered (key → shim) map of every entry the pack must ship. */
    public static Map<String, String> all() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(CANARY_KEY,            CANARY_SHIM);
        m.put(METEOR_OPEN_GUI_KEY,   METEOR_OPEN_GUI_SHIM);
        m.put(WURST_ZOOM_KEY,        WURST_ZOOM_SHIM);
        m.put(FREECAM_TOGGLE_KEY,    FREECAM_TOGGLE_SHIM);
        m.put(BARITONE_TOGGLE_KEY,   BARITONE_TOGGLE_SHIM);
        return m;
    }
}
