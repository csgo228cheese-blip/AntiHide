package dev.serverdev.antihide.fingerprint;

import dev.serverdev.antihide.config.AntiHideConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheFingerprintServiceTest {

    private static List<AntiHideConfig.CachePackConfig> packs(int count) {
        List<AntiHideConfig.CachePackConfig> packs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            packs.add(new AntiHideConfig.CachePackConfig(
                    new UUID(0L, i + 1), String.format("%040x", i + 1), "http://127.0.0.1:8791/p" + i + ".zip"));
        }
        return packs;
    }

    @Test
    void enrollSubsetIsHalfAndDeterministicPerAccount() {
        List<AntiHideConfig.CachePackConfig> packs = packs(8);
        UUID account = UUID.randomUUID();

        List<AntiHideConfig.CachePackConfig> first = CacheFingerprintService.enrollSubset(packs, account);
        List<AntiHideConfig.CachePackConfig> second = CacheFingerprintService.enrollSubset(packs, account);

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