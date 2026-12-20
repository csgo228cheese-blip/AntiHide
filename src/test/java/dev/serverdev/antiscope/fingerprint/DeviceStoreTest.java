package dev.serverdev.antiscope.fingerprint;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceStoreTest {

    @Test
    void recordsDeviceAndLinksAccounts(@TempDir Path dir) {
        DeviceStore store = new DeviceStore(dir.resolve("devices.json").toFile());
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        store.record(first, "Steve", "a5", 1000L);
        store.record(second, "Alex", "a5", 2000L);

        assertEquals("a5", store.deviceOf(first));
        assertEquals("Steve", store.nameOf(first));
        assertEquals(List.of(first, second), store.accountsOf("a5"));
        assertNull(store.deviceOf(UUID.randomUUID()));
    }

    @Test
    void ignoresEmptyAndZeroDevices() {
        DeviceStore store = new DeviceStore(null);
        UUID uuid = UUID.randomUUID();

        store.record(uuid, "Steve", "0", 1L);
        store.record(uuid, "Steve", "", 1L);
        store.record(uuid, "Steve", null, 1L);

        assertNull(store.deviceOf(uuid));
    }

    @Test
    void persistsAndReloads(@TempDir Path dir) {
        Path file = dir.resolve("devices.json");
        DeviceStore store = new DeviceStore(file.toFile());
        UUID uuid = UUID.randomUUID();
        store.record(uuid, "Steve", "1f", 1234L);

        DeviceStore reloaded = new DeviceStore(file.toFile());

        assertEquals("1f", reloaded.deviceOf(uuid));
        assertEquals("Steve", reloaded.nameOf(uuid));
        assertEquals(List.of(uuid), reloaded.accountsOf("1f"));
        assertTrue(reloaded.devices().containsKey("1f"));
    }

    @Test
    void movingToANewDeviceRemovesTheOldLink(@TempDir Path dir) {
        DeviceStore store = new DeviceStore(dir.resolve("devices.json").toFile());
        UUID uuid = UUID.randomUUID();
        store.record(uuid, "Steve", "1f", 1L);
        store.record(uuid, "Steve", "3c", 2L);

        assertEquals("3c", store.deviceOf(uuid));
        assertTrue(store.accountsOf("1f").isEmpty());
        assertEquals(List.of(uuid), store.accountsOf("3c"));
    }
}