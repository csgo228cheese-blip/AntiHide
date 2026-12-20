package dev.serverdev.antiscope.fingerprint;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.ConfigLoader;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    @Test
    void cachePacksAreAddedWithoutReplacingTheShimPack() {
        UUID packId = new UUID(0L, 1);
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("probes.pack.mode", "JOIN");
        yaml.set("fingerprint.cache.enabled", true);
        yaml.set("fingerprint.cache.acknowledge-privacy", true);
        yaml.set("fingerprint.cache.packs", List.of(Map.of(
                "uuid", packId.toString(),
                "sha1", "00".repeat(20),
                "url", "http://127.0.0.1:8791/p0.zip")));
        AntiScopeConfig config = ConfigLoader.load(yaml);
        assertTrue(config.fingerprint().cache().enabled());
        CacheFingerprintService service = new CacheFingerprintService(null, config);

        List<String> calls = new ArrayList<>();
        Player player = fakePlayer(calls);

        assertTrue(service.probe(player, 0, device -> { }));
        assertEquals(List.of("addResourcePack"), calls);
    }

    private static Player fakePlayer(List<String> calls) {
        UUID uuid = UUID.randomUUID();
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getUniqueId":
                            return uuid;
                        case "getName":
                            return "Steve";
                        case "addResourcePack":
                        case "setResourcePack":
                        case "removeResourcePack":
                            calls.add(method.getName());
                            return null;
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "equals":
                            return proxy == args[0];
                        case "toString":
                            return "FakePlayer";
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
}