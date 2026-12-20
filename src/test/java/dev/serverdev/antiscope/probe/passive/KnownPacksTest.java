package dev.serverdev.antiscope.probe.passive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnownPacksTest {

    @Test
    void exposesNamespaceAndId() {
        KnownPacks packs = KnownPacks.of(List.of(
                new KnownPacks.Pack("minecraft", "core", "1.21.11"),
                new KnownPacks.Pack("fabric", "registry", "1")));

        assertEquals(2, packs.all().size());
        assertTrue(packs.hasNamespace("fabric"));
        assertTrue(packs.hasPack("fabric", "registry"));
        assertEquals(List.of("fabric:registry"), packs.modPacks());
    }

    @Test
    void vanillaIsNotAModPack() {
        KnownPacks packs = KnownPacks.of(List.of(new KnownPacks.Pack("minecraft", "core", "1.21.11")));

        assertTrue(packs.modPacks().isEmpty());
    }
}