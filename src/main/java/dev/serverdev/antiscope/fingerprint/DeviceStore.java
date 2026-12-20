package dev.serverdev.antiscope.fingerprint;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent mapping between accounts and cache-fingerprint device ids ({@code devices.json}).
 * A device id is a hex mask over the configured cache probe packs; it is only as stable as the
 * pack list.
 */
public final class DeviceStore {

    public static final class PlayerRecord {
        public String name;
        public String device;
        public long updated;
    }

    public static final class DeviceRecord {
        public List<String> accounts = new ArrayList<>();
        public long firstSeen;
        public long lastSeen;
    }

    public static final class Data {
        public Map<String, PlayerRecord> players = new LinkedHashMap<>();
        public Map<String, DeviceRecord> devices = new LinkedHashMap<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<Data>() {
    }.getType();

    private final File file;
    private final Data data;

    public DeviceStore(File file) {
        this.file = file;
        this.data = load(file);
    }

    private static Data load(File file) {
        if (file == null || !file.isFile()) {
            return new Data();
        }
        try {
            String json = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            Data parsed = GSON.fromJson(json, TYPE);
            if (parsed == null) {
                return new Data();
            }
            if (parsed.players == null) {
                parsed.players = new LinkedHashMap<>();
            }
            if (parsed.devices == null) {
                parsed.devices = new LinkedHashMap<>();
            }
            return parsed;
        } catch (IOException | RuntimeException error) {
            return new Data();
        }
    }

    public synchronized void record(UUID uuid, String name, String deviceId, long nowMillis) {
        if (uuid == null || deviceId == null || deviceId.isBlank() || deviceId.equals("0")) {
            return;
        }
        String key = uuid.toString();
        PlayerRecord player = data.players.computeIfAbsent(key, ignored -> new PlayerRecord());
        String previous = player.device;
        player.name = name;
        player.device = deviceId;
        player.updated = nowMillis;

        DeviceRecord device = data.devices.computeIfAbsent(deviceId, ignored -> {
            DeviceRecord created = new DeviceRecord();
            created.firstSeen = nowMillis;
            return created;
        });
        device.lastSeen = nowMillis;
        if (!device.accounts.contains(key)) {
            device.accounts.add(key);
        }
        if (previous != null && !previous.equals(deviceId)) {
            DeviceRecord old = data.devices.get(previous);
            if (old != null) {
                old.accounts.remove(key);
            }
        }
        save();
    }

    public synchronized String deviceOf(UUID uuid) {
        PlayerRecord record = data.players.get(uuid.toString());
        return record == null ? null : record.device;
    }

    public synchronized String nameOf(UUID uuid) {
        PlayerRecord record = data.players.get(uuid.toString());
        return record == null ? null : record.name;
    }

    public synchronized List<UUID> accountsOf(String deviceId) {
        List<UUID> result = new ArrayList<>();
        DeviceRecord record = data.devices.get(deviceId);
        if (record == null) {
            return result;
        }
        for (String account : record.accounts) {
            try {
                result.add(UUID.fromString(account));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed entries.
            }
        }
        return result;
    }

    public synchronized Map<String, DeviceRecord> devices() {
        return new LinkedHashMap<>(data.devices);
    }

    public synchronized Map<String, PlayerRecord> players() {
        return new LinkedHashMap<>(data.players);
    }

    public synchronized void save() {
        try {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            Files.writeString(file.toPath(), GSON.toJson(data, TYPE), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // Persistence is best effort; the in-memory map stays authoritative for this run.
        }
    }
}