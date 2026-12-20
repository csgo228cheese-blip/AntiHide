package dev.serverdev.antiscope.probe.passive;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrandNormalizerTest {

    @Test
    void normalizesKnownVariants() {
        assertEquals("vanilla", BrandNormalizer.normalize("vanilla"));
        assertEquals("fabric", BrandNormalizer.normalize("fabric"));
        assertEquals("fabric", BrandNormalizer.normalize("fabric (Velocity)"));
        assertEquals("unknown", BrandNormalizer.normalize(""));
        assertEquals("unknown", BrandNormalizer.normalize(null));
        assertEquals("lunarclient:v2.21.33-2612", BrandNormalizer.normalize("LunarClient:v2.21.33-2612"));
    }

    @Test
    void detectsVanillaSpoofOnlyWithFabricChannels() {
        assertTrue(BrandNormalizer.spoofsVanillaWithFabric("vanilla", Set.of("fabric:registry")));
        assertTrue(BrandNormalizer.spoofsVanillaWithFabric("minecraft", Set.of("c:test")));
        assertFalse(BrandNormalizer.spoofsVanillaWithFabric("fabric", Set.of("fabric:registry")));
        assertFalse(BrandNormalizer.spoofsVanillaWithFabric("vanilla", Set.of("voicechat:test")));
    }

    @Test
    void detectsHardCodedClientSpoofs() {
        assertTrue(BrandNormalizer.isKnownClientSpoof("lunarclient:v2.21.33-2612"));
        assertTrue(BrandNormalizer.isKnownClientSpoof("lunarclient:1.20.4"));
        assertTrue(BrandNormalizer.isKnownClientSpoof("cb"));
        assertFalse(BrandNormalizer.isKnownClientSpoof("vanilla"));
        assertFalse(BrandNormalizer.isKnownClientSpoof("fabric"));
    }

    @Test
    void detectsBrandWithoutItsOwnChannels() {
        assertTrue(BrandNormalizer.channelContradiction("lunarclient:1.21.11", Set.of("fabric:registry")));
        assertFalse(BrandNormalizer.channelContradiction("lunarclient:1.21.11", Set.of("lunar:main")));
        assertFalse(BrandNormalizer.channelContradiction("vanilla", Set.of("lunar:main")));
    }
}