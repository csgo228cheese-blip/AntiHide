package dev.serverdev.antiscope.probe;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the batches a player is probed with: the control key once, then catalogue keys in
 * {@code keysPerSign} groups, capped by {@code maxKeys}.
 */
public final class ProbePlan {

    private ProbePlan() {
    }

    public static ProbeKey controlKey(String id) {
        return new ProbeKey(id, "control", "Control line", KeyType.KEYBIND, ModCategory.INFO,
                Confidence.HIGH, false);
    }

    public static List<List<ProbeKey>> build(KeyCatalog catalog, int maxKeys, int keysPerSign,
                                             String controlKeyId, boolean includeControl) {
        List<ProbeKey> plan = new ArrayList<>(maxKeys);
        if (includeControl && maxKeys > 0) {
            plan.add(controlKey(controlKeyId));
        }
        for (ProbeKey key : catalog.enabled()) {
            if (plan.size() >= maxKeys) {
                break;
            }
            plan.add(key);
        }
        int perBatch = Math.max(1, Math.min(3, keysPerSign));
        perBatch = Math.max(1, Math.min(perBatch, maxKeys));
        List<List<ProbeKey>> batches = new ArrayList<>();
        for (int i = 0; i < plan.size(); i += perBatch) {
            batches.add(List.copyOf(plan.subList(i, Math.min(i + perBatch, plan.size()))));
        }
        return batches;
    }
}