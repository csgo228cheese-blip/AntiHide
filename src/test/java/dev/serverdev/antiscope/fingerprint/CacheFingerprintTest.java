package dev.serverdev.antiscope.fingerprint;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.ConfigLoader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheFingerprintTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    void maskBitSetOnCachedPack() {
        List<CacheFingerprint.Pack> packs = List.of(
                new CacheFingerprint.Pack(A, "a", "http://127.0.0.1:0"),
                new CacheFingerprint.Pack(B, "b", "http://127.0.0.1:0"),
                new CacheFingerprint.Pack(C, "c", "http://127.0.0.1:0"));

        long mask = CacheFingerprint.mask(packs, Map.of(A, true, B, false, C, true));

        assertEquals(0b101L, mask);
        assertFalse(CacheFingerprint.isNewDevice(mask));
    }

    @Test
    void maskZeroIsNewDevice() {
        List<CacheFingerprint.Pack> packs = List.of(
                new CacheFingerprint.Pack(A, "a", "http://127.0.0.1:0"));

        assertTrue(CacheFingerprint.isNewDevice(CacheFingerprint.mask(packs, Map.of(A, false))));
        assertTrue(CacheFingerprint.isNewDevice(CacheFingerprint.mask(packs, Map.of())));
    }

    @Test
    void fingerprintIsStableForMask() {
        assertEquals("5", CacheFingerprint.fingerprint(5, 3));
        assertEquals("5", CacheFingerprint.fingerprint(5, 28));
        assertEquals("0", CacheFingerprint.fingerprint(0, 28));
    }

    @Test
    void disabledWithoutPrivacyAck() {
        AntiScopeConfig yaml = ConfigLoader.load(new org.bukkit.configuration.file.YamlConfiguration());
        assertFalse(yaml.fingerprint().cache().enabled());

        org.bukkit.configuration.file.YamlConfiguration config =
                new org.bukkit.configuration.file.YamlConfiguration();
        config.set("fingerprint.cache.enabled", true);
        config.set("fingerprint.cache.packs", List.of(Map.of(
                "uuid", A.toString(), "sha1", "a", "url", "http://example.invalid/pack.zip")));

        AntiScopeConfig loaded = ConfigLoader.load(config);
        assertFalse(loaded.fingerprint().cache().enabled());
        assertTrue(loaded.warnings().stream().anyMatch(w -> w.contains("acknowledge-privacy")));
    }

    @Test
    void enabledWithPrivacyAckAndSilentPack() {
        org.bukkit.configuration.file.YamlConfiguration config =
                new org.bukkit.configuration.file.YamlConfiguration();
        config.set("fingerprint.cache.enabled", true);
        config.set("fingerprint.cache.acknowledge-privacy", true);
        config.set("probes.pack.mode", "JOIN");
        config.set("fingerprint.cache.packs", List.of(Map.of(
                "uuid", A.toString(), "sha1", "a", "url", "http://example.invalid/pack.zip")));

        AntiScopeConfig loaded = ConfigLoader.load(config);
        assertTrue(loaded.fingerprint().cache().enabled());
        assertTrue(loaded.warnings().isEmpty());
        assertEquals(1, loaded.fingerprint().cache().packs().size());
    }
}