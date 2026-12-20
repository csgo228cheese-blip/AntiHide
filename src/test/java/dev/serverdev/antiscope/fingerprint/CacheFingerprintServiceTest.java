package dev.serverdev.antiscope.fingerprint;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheFingerprintServiceTest {

    private static List<AntiScopeConfig.CachePackConfig> packs(int count) {
        List<AntiScopeConfig.CachePackConfig> packs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            packs.add(new AntiScopeConfig.CachePackConfig(
                    new UUID(0L, i + 1), String.format("%040x", i + 1), "http://127.0.0.1:8791/p" + i + ".zip"));
        }
        return packs;
    }

    @Test
    void enrollSubsetIsHalfAndDeterministicPerAccount() {
        List<AntiScopeConfig.CachePackConfig> packs = packs(8);
        UUID account = UUID.randomUUID();

        List<AntiScopeConfig.CachePackConfig> first = CacheFingerprintService.enrollSubset(packs, account);
        List<AntiScopeConfig.CachePackConfig> second = CacheFingerprintService.enrollSubset(packs, account);

        assertEquals(4, first.size());
        assertEquals(first, second);
    }

    @Test
    void enrollSubsetAlwaysPicksAtLeastOne() {
        assertEquals(1, CacheFingerprintService.enrollSubset(packs(1), UUID.randomUUID()).size());
        assertEquals(1, CacheFingerprintService.enrollSubset(packs(2), UUID.randomUUID()).size());
        assertEquals(1, CacheFingerprintService.enrollSubset(packs(3), UUID.randomUUID()).size());
        assertTrue(CacheFingerprintService.enrollSubset(List.of(), UUID.randomUUID()).isEmpty());
    }
}