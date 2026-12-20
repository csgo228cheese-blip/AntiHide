package dev.serverdev.antiscope.keys;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The effective probe key set: built-in keys merged with the user's {@code keys.yml}. A user entry
 * with the same id replaces the built-in one; {@code enabled: false} removes it from the probe
 * plan but keeps it visible in {@link #all()}.
 */
public final class KeyCatalog {

    private final Map<String, ProbeKey> byId;
    private final Set<String> disabled;

    public KeyCatalog(Collection<ProbeKey> keys, Set<String> disabled) {
        Map<String, ProbeKey> map = new LinkedHashMap<>();
        for (ProbeKey key : keys) {
            map.put(key.id(), key);
        }
        this.byId = map;
        this.disabled = Set.copyOf(disabled);
    }

    public static KeyCatalog load(FileConfiguration yaml) {
        Map<String, ProbeKey> merged = new LinkedHashMap<>();
        for (ProbeKey key : BuiltInKeys.all()) {
            merged.put(key.id(), key);
        }
        Set<String> disabled = new LinkedHashSet<>();

        List<Map<?, ?>> entries = yaml.getMapList("keys");
        for (Map<?, ?> entry : entries) {
            String id = string(entry.get("id"));
            if (id.isEmpty()) {
                continue;
            }
            boolean enabled = !Boolean.FALSE.equals(entry.get("enabled"));
            String mod = string(entry.get("mod"));
            ProbeKey key = new ProbeKey(
                    id,
                    mod.isEmpty() ? "custom" : mod,
                    string(entry.get("label")),
                    enumOr(KeyType.class, entry.get("type"), KeyType.TRANSLATE),
                    enumOr(ModCategory.class, entry.get("category"), ModCategory.INFO),
                    enumOr(Confidence.class, entry.get("confidence"), Confidence.LOW),
                    false);
            merged.put(id, key);
            if (enabled) {
                disabled.remove(id);
            } else {
                disabled.add(id);
            }
        }
        return new KeyCatalog(merged.values(), disabled);
    }

    public static KeyCatalog builtIn() {
        return new KeyCatalog(BuiltInKeys.all(), Set.of());
    }

    public List<ProbeKey> all() {
        return List.copyOf(byId.values());
    }

    public List<ProbeKey> enabled() {
        List<ProbeKey> list = new ArrayList<>(byId.size());
        for (ProbeKey key : byId.values()) {
            if (!disabled.contains(key.id())) {
                list.add(key);
            }
        }
        return list;
    }

    public ProbeKey byId(String id) {
        return byId.get(id);
    }

    public int enabledCount() {
        return byId.size() - disabled.size();
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, Object value, E fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, String.valueOf(value).trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException error) {
            return fallback;
        }
    }
}