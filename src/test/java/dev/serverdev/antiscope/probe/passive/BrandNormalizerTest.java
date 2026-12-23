package dev.serverdev.antiscope.probe.passive;

import dev.serverdev.antiscope.probe.passive.BrandNormalizer.BrandVerdict;
import org.junit.jupiter.api.Test;

import java.util.List;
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

    @Test
    void vanillaAndModLoadersAreExpectedBrands() {
        for (String brand : List.of("vanilla", "minecraft", "fabric", "\u0006fabric", "Fabric",
                "quilt", "forge", "fml,forge", "neoforge", "Forge 47.2.0", "fabric 0.16.9",
                "lunarclient:v2.21.33-2612", "feather", "Badlion Client")) {
            assertEquals(BrandVerdict.EXPECTED, verdict(brand, true), brand);
        }
    }

    @Test
    void cheatAndUnexpectedBrandsAreCritical() {
        assertEquals(BrandVerdict.KNOWN_CHEAT, verdict("CumClient", true));
        assertEquals(BrandVerdict.KNOWN_CHEAT, verdict("Wurst Client 7.40", true));
        assertEquals(BrandVerdict.KNOWN_CHEAT, verdict("lunarclient:cheat", true));
        assertEquals(BrandVerdict.KNOWN_CHEAT, verdict("forge,cheatclient", true));
        assertEquals(BrandVerdict.UNEXPECTED, verdict("TotallyCustomClient", true));
        assertEquals(BrandVerdict.ABSENT, verdict("", true));
        assertEquals(BrandVerdict.ABSENT, verdict("unknown", true));
    }

    @Test
    void nonStrictModeOnlyFlagsKnownCheatWords() {
        assertEquals(BrandVerdict.ABSENT, verdict("TotallyCustomClient", false));
        assertEquals(BrandVerdict.KNOWN_CHEAT, verdict("CumClient", false));
    }

    @Test
    void displayStripsControlCharactersAndCapsLength() {
        assertEquals("Fabric Client", BrandNormalizer.display("\u0006Fabric\u0007 Client"));
        assertEquals("unknown", BrandNormalizer.display("\u0000 "));
        assertTrue(BrandNormalizer.display("x".repeat(100)).length() <= 65);
    }

    private static BrandVerdict verdict(String brand, boolean strict) {
        return BrandNormalizer.verdict(brand, strict, BrandNormalizer.DEFAULT_ALLOWED,
                BrandNormalizer.DEFAULT_CHEAT);
    }
}