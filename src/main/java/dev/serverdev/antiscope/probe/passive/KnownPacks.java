package dev.serverdev.antiscope.probe.passive;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The known resource packs a client reported in the configuration phase. Since 1.21.11 Fabric mods
 * can add their own built-in packs, so a non-vanilla entry is a mod signal.
 */
public record KnownPacks(List<Pack> all) {

    public record Pack(String namespace, String id, String version) {
    }

    public KnownPacks {
        all = List.copyOf(all);
    }

    public static KnownPacks of(List<Pack> packs) {
        return new KnownPacks(packs);
    }

    public boolean hasNamespace(String namespace) {
        return all.stream().anyMatch(pack -> pack.namespace().equalsIgnoreCase(namespace));
    }

    public boolean hasPack(String namespace, String id) {
        return all.stream().anyMatch(pack ->
                pack.namespace().equalsIgnoreCase(namespace) && pack.id().equalsIgnoreCase(id));
    }

    public List<String> modPacks() {
        return all.stream()
                .filter(pack -> !pack.namespace().equals("minecraft"))
                .map(pack -> pack.namespace() + ":" + pack.id())
                .collect(Collectors.toList());
    }
}