package dev.serverdev.antiscope.stats;

import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.ClientClass;
import dev.serverdev.antiscope.eval.Evidence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerStatsStoreTest {

    @Test
    void recordsAndPersistsAccountStatistics(@TempDir Path dir) {
        UUID uuid = UUID.randomUUID();
        try (PlayerStatsStore store = new PlayerStatsStore(dir)) {
            store.recordJoin(uuid, "Steve", "1.2.3.4", 1000L);
            store.recordDevice(uuid, "Steve", "ab12", 1100L);
            Classification classification = new Classification(ClientClass.CONFIRMED_MOD,
                    List.of(new Evidence("RESOLVED", "freecam", 3)), Set.of("freecam"), 3, "freecam");
            store.recordClassification(uuid, "Steve", classification, null, 1200L);
            store.recordQuit(uuid, "Steve", null, 1300L);
            store.flushNow();
        }
        try (PlayerStatsStore reloaded = new PlayerStatsStore(dir)) {
            PlayerProfile profile = reloaded.profile(uuid).orElseThrow();
            assertEquals("Steve", profile.name);
            assertEquals(1, profile.joins);
            assertEquals(1000L, profile.firstSeen);
            assertEquals(1300L, profile.lastSeen);
            assertTrue(profile.devices.containsKey("ab12"));
            assertTrue(profile.ips.containsKey("1.2.3.4"));
            assertTrue(profile.mods.containsKey("freecam"));
            assertEquals(1, profile.mods.get("freecam").count);
            assertTrue(profile.detections.containsKey("RESOLVED:freecam"));
            assertTrue(profile.detections.containsKey("class:CONFIRMED_MOD"));
            assertEquals("CONFIRMED_MOD", profile.lastClass);
            assertEquals(1, profile.sessions.size());
            assertEquals(1300L, profile.sessions.get(0).quit);
        }
    }

    @Test
    void chainLinksAccountsThroughSharedDeviceAndIp(@TempDir Path dir) {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        try (PlayerStatsStore store = new PlayerStatsStore(dir)) {
            store.recordJoin(first, "Owner", "1.1.1.1", 1000L);
            store.recordDevice(first, "Owner", "dev-a", 1000L);
            store.recordJoin(second, "AltOne", "2.2.2.2", 2000L);
            store.recordDevice(second, "AltOne", "dev-a", 2000L);
            store.recordJoin(third, "AltTwo", "2.2.2.2", 3000L);
            store.recordDevice(third, "AltTwo", "dev-b", 3000L);

            AccountChain chain = store.chain(first);
            assertTrue(chain.found());
            assertEquals(3, chain.members().size());
            assertEquals(first, chain.primaryOwner());
            assertEquals("Owner", chain.primaryOwnerName());
            assertTrue(chain.devices().containsAll(Set.of("dev-a", "dev-b")));
            assertTrue(chain.ips().containsAll(Set.of("1.1.1.1", "2.2.2.2")));
            assertEquals(3, store.chainByDevice("dev-b").members().size());
            assertTrue(store.chain(UUID.randomUUID()).members().isEmpty());
        }
    }

    @Test
    void findsAccountByCurrentAndPreviousName(@TempDir Path dir) {
        UUID uuid = UUID.randomUUID();
        try (PlayerStatsStore store = new PlayerStatsStore(dir)) {
            store.recordJoin(uuid, "OldName", "1.1.1.1", 1000L);
            store.recordJoin(uuid, "NewName", "1.1.1.1", 2000L);
            assertEquals(uuid, store.accountIdByName("OldName").orElseThrow());
            assertEquals(uuid, store.accountIdByName("newname").orElseThrow());
            assertEquals(uuid.toString(), store.findByName("OldName").orElseThrow().uuid);
            assertFalse(store.accountIdByName("missing").isPresent());
        }
    }
}