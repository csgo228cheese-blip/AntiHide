package dev.serverdev.antiscope.integration;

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
 * Device-level bans ({@code device-bans.json}): the third ban identifier next to account and IP.
 * A record mirrors an EssentialsX ban on the account that was banned; any other account that shows
 * the same cache-fingerprint device is banned the same way when it joins.
 */
public final class DeviceBanStore {

    public static final class BanRecord {
        public String device;
        public String account;
        public String name;
        public String reason;
        public String source;
        public long created;
        /** 0 = permanent. */
        public long expires;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type TYPE = new TypeToken<LinkedHashMap<String, BanRecord>>() {
    }.getType();

    private final File file;
    private final Map<String, BanRecord> bans;

    public DeviceBanStore(File file) {
        this.file = file;
        this.bans = load(file);
    }

    private static Map<String, BanRecord> load(File file) {
        if (file == null || !file.isFile()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, BanRecord> parsed = GSON.fromJson(
                    Files.readString(file.toPath(), StandardCharsets.UTF_8), TYPE);
            return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
        } catch (IOException | RuntimeException error) {
            return new LinkedHashMap<>();
        }
    }

    public synchronized void add(String device, UUID account, String name, String reason, String source,
                                 long expiresAt, long nowMillis) {
        if (device == null || device.isBlank()) {
            return;
        }
        BanRecord record = new BanRecord();
        record.device = device;
        record.account = account == null ? null : account.toString();
        record.name = name;
        record.reason = reason == null ? "Banned" : reason;
        record.source = source;
        record.created = nowMillis;
        record.expires = Math.max(0L, expiresAt);
        bans.put(device, record);
        save();
    }

    /** Returns the active ban for the device, purging an expired one. */
    public synchronized BanRecord active(String device, long nowMillis) {
        if (device == null) {
            return null;
        }
        BanRecord record = bans.get(device);
        if (record == null) {
            return null;
        }
        if (record.expires > 0 && nowMillis >= record.expires) {
            bans.remove(device);
            save();
            return null;
        }
        return record;
    }

    public synchronized boolean isBanned(String device, long nowMillis) {
        return active(device, nowMillis) != null;
    }

    public synchronized boolean removeByDevice(String device) {
        if (device == null || bans.remove(device) == null) {
            return false;
        }
        save();
        return true;
    }

    public synchronized int removeByAccount(UUID account) {
        if (account == null) {
            return 0;
        }
        String key = account.toString();
        List<String> matching = new ArrayList<>();
        for (Map.Entry<String, BanRecord> entry : bans.entrySet()) {
            if (key.equals(entry.getValue().account)) {
                matching.add(entry.getKey());
            }
        }
        matching.forEach(bans::remove);
        if (!matching.isEmpty()) {
            save();
        }
        return matching.size();
    }

    public synchronized List<BanRecord> all() {
        return new ArrayList<>(bans.values());
    }

    public synchronized void save() {
        try {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            Files.writeString(file.toPath(), GSON.toJson(bans, TYPE), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // Best effort; the in-memory store keeps working for this run.
        }
    }
}