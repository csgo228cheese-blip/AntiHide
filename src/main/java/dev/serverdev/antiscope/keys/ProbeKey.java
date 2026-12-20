package dev.serverdev.antiscope.keys;

/**
 * One probe key. {@code id} is the translation key or keybind id sent to the client; it is the
 * unique identity of the probe.
 */
public record ProbeKey(String id, String mod, String label, KeyType type, ModCategory category,
                       Confidence confidence, boolean builtin) {

    public ProbeKey {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("key id must not be blank");
        }
        if (mod == null || mod.isBlank()) {
            mod = "unknown";
        }
        if (label == null || label.isBlank()) {
            label = mod;
        }
        if (type == null) {
            type = KeyType.TRANSLATE;
        }
        if (category == null) {
            category = ModCategory.INFO;
        }
        if (confidence == null) {
            confidence = Confidence.LOW;
        }
    }

    public ProbeKey asBuiltin() {
        return new ProbeKey(id, mod, label, type, category, confidence, true);
    }
}