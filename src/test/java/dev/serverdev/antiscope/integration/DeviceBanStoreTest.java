package dev.serverdev.antiscope.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceBanStoreTest {

    @Test
    void activeBanIsReturnedAndExpiredOneIsPurged(@TempDir Path dir) {
        DeviceBanStore store = new DeviceBanStore(dir.resolve("device-bans.json").toFile());
        UUID account = UUID.randomUUID();
        store.add("a5", account, "Steve", "cheat", "AntiScope", 10_000L, 1_000L);

        assertTrue(store.isBanned("a5", 5_000L));
        DeviceBanStore.BanRecord record = store.active("a5", 5_000L);
        assertNotNull(record);
        assertEquals("cheat", record.reason);
        assertEquals(account.toString(), record.account);

        assertNull(store.active("a5", 10_001L));
        assertFalse(store.isBanned("a5", 10_001L));
    }

    @Test
    void permanentBanNeverExpires(@TempDir Path dir) {
        DeviceBanStore store = new DeviceBanStore(dir.resolve("device-bans.json").toFile());
        store.add("a5", UUID.randomUUID(), "Steve", "cheat", "AntiScope", 0L, 1L);

        assertTrue(store.isBanned("a5", Long.MAX_VALUE / 2));
    }

    @Test
    void removesByAccountAndByDevice(@TempDir Path dir) {
        DeviceBanStore store = new DeviceBanStore(dir.resolve("device-bans.json").toFile());
        UUID account = UUID.randomUUID();
        store.add("a5", account, "Steve", "cheat", "AntiScope", 0L, 1L);
        store.add("3c", UUID.randomUUID(), "Alex", "cheat", "AntiScope", 0L, 1L);

        assertEquals(1, store.removeByAccount(account));
        assertFalse(store.isBanned("a5", 2L));
        assertTrue(store.removeByDevice("3c"));
        assertTrue(store.all().isEmpty());
    }

    @Test
    void persistsAndReloads(@TempDir Path dir) {
        Path file = dir.resolve("device-bans.json");
        DeviceBanStore store = new DeviceBanStore(file.toFile());
        UUID account = UUID.randomUUID();
        store.add("1f", account, "Steve", "cheat", "Essentials", 0L, 1L);

        DeviceBanStore reloaded = new DeviceBanStore(file.toFile());

        DeviceBanStore.BanRecord record = reloaded.active("1f", 2L);
        assertNotNull(record);
        assertEquals("Essentials", record.source);
        assertEquals(account.toString(), record.account);
    }
}