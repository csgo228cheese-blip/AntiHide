package dev.serverdev.antiscope.stats;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.Evidence;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.session.SessionSnapshot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.ToLongFunction;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistent, per-account AntiScope statistics.
 *
 * <p>Each account is stored in its own JSON file so a join never rewrites the
 * whole database. Mutations happen under the profile monitor; file writes are
 * debounced on a daemon thread and use an atomic replacement. The maps are
 * bounded: a hostile client cannot grow a profile without limit.</p>
 */
public final class PlayerStatsStore implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(PlayerStatsStore.class.getName());
    private static final int MAX_NAMES = 64;
    private static final int MAX_DEVICES = 32;
    private static final int MAX_IPS = 64;
    private static final int MAX_MODS = 256;
    private static final int MAX_DETECTIONS = 256;
    private static final int MAX_BRANDS = 64;
    private static final int MAX_CHANNELS = 512;
    private static final int MAX_PACKS = 256;
    private static final int MAX_SESSIONS = 32;
    private static final int MAX_TEXT = 160;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path directory;
    private final Map<UUID, PlayerProfile> profiles = new ConcurrentHashMap<>();
    private final Set<UUID> dirty = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService writer;

    public PlayerStatsStore(Path directory) {
        this.directory = directory;
        load();
        this.writer = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "AntiScope-Stats");
            thread.setDaemon(true);
            return thread;
        });
        writer.scheduleWithFixedDelay(this::flushDirty, 250L, 250L, TimeUnit.MILLISECONDS);
    }

    private void load() {
        if (directory == null || !Files.isDirectory(directory)) {
            return;
        }
        try (var stream = Files.list(directory)) {
            stream.filter(path -> path.getFileName().toString().endsWith(".json")).forEach(this::read);
        } catch (IOException error) {
            LOG.log(Level.WARNING, "Could not list AntiScope statistics in " + directory, error);
        }
    }

    private void read(Path file) {
        try {
            PlayerProfile profile = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    PlayerProfile.class);
            if (profile == null) {
                return;
            }
            if (profile.uuid == null || profile.uuid.isBlank()) {
                String name = file.getFileName().toString();
                profile.uuid = name.substring(0, name.length() - ".json".length());
            }
            UUID uuid;
            try {
                uuid = UUID.fromString(profile.uuid);
            } catch (IllegalArgumentException malformed) {
                LOG.warning("Ignoring statistics file with an invalid uuid: " + file);
                return;
            }
            normalize(profile, uuid);
            profiles.put(uuid, profile);
        } catch (IOException | RuntimeException error) {
            LOG.log(Level.WARNING, "Could not read AntiScope statistics " + file, error);
        }
    }

    private static void normalize(PlayerProfile profile, UUID uuid) {
        profile.uuid = uuid.toString();
        if (profile.name == null) profile.name = "";
        if (profile.names == null) profile.names = new ArrayList<>();
        if (profile.devices == null) profile.devices = new LinkedHashMap<>();
        if (profile.ips == null) profile.ips = new LinkedHashMap<>();
        if (profile.mods == null) profile.mods = new LinkedHashMap<>();
        if (profile.detections == null) profile.detections = new LinkedHashMap<>();
        if (profile.brands == null) profile.brands = new LinkedHashMap<>();
        if (profile.channels == null) profile.channels = new LinkedHashSet<>();
        if (profile.knownPacks == null) profile.knownPacks = new LinkedHashSet<>();
        if (profile.lastMods == null) profile.lastMods = new ArrayList<>();
        if (profile.lastEvidence == null) profile.lastEvidence = new ArrayList<>();
        if (profile.lastObservations == null) profile.lastObservations = new LinkedHashMap<>();
        if (profile.sessions == null) profile.sessions = new ArrayList<>();
        if (profile.lastClass == null) profile.lastClass = "PENDING";
    }

    public PlayerProfile getOrCreate(UUID uuid, String name) {
        PlayerProfile profile = profiles.computeIfAbsent(uuid, id -> {
            PlayerProfile created = new PlayerProfile();
            created.uuid = id.toString();
            return created;
        });
        if (name != null && !name.isBlank()) {
            synchronized (profile) {
                if (profile.name.isBlank()) {
                    profile.name = name;
                }
            }
        }
        return profile;
    }

    public Optional<PlayerProfile> profile(UUID uuid) {
        PlayerProfile profile = uuid == null ? null : profiles.get(uuid);
        return profile == null ? Optional.empty() : Optional.of(snapshot(profile));
    }

    public Optional<PlayerProfile> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String needle = name.toLowerCase(java.util.Locale.ROOT);
        for (PlayerProfile profile : profiles.values()) {
            synchronized (profile) {
                if (profile.name != null && profile.name.toLowerCase(java.util.Locale.ROOT).equals(needle)) {
                    return Optional.of(snapshot(profile));
                }
                for (String alias : profile.names) {
                    if (alias != null && alias.toLowerCase(java.util.Locale.ROOT).equals(needle)) {
                        return Optional.of(snapshot(profile));
                    }
                }
            }
        }
        return Optional.empty();
    }

    public Optional<UUID> accountIdByName(String name) {
        return findByName(name).map(profile -> UUID.fromString(profile.uuid));
    }

    public List<PlayerProfile> profiles() {
        return profiles.values().stream().map(this::snapshot)
                .sorted(Comparator.comparing(profile -> profile.name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public AccountChain chain(UUID root) {
        if (root == null || !profiles.containsKey(root)) {
            return emptyChain(root);
        }
        Map<UUID, PlayerProfile> current = new HashMap<>();
        for (Map.Entry<UUID, PlayerProfile> entry : profiles.entrySet()) {
            current.put(entry.getKey(), snapshot(entry.getValue()));
        }
        Map<String, Set<UUID>> byDevice = new HashMap<>();
        Map<String, Set<UUID>> byIp = new HashMap<>();
        for (PlayerProfile profile : current.values()) {
            UUID id = UUID.fromString(profile.uuid);
            for (String device : profile.devices.keySet()) {
                if (!device.isBlank()) {
                    byDevice.computeIfAbsent(device, ignored -> new HashSet<>()).add(id);
                }
            }
            for (String ip : profile.ips.keySet()) {
                if (!ip.isBlank()) {
                    byIp.computeIfAbsent(ip, ignored -> new HashSet<>()).add(id);
                }
            }
        }
        Set<UUID> visited = new HashSet<>();
        ArrayDeque<UUID> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root);
        while (!queue.isEmpty()) {
            UUID id = queue.pollFirst();
            PlayerProfile profile = current.get(id);
            if (profile == null) {
                continue;
            }
            for (String device : profile.devices.keySet()) {
                for (UUID linked : byDevice.getOrDefault(device, Set.of())) {
                    if (visited.add(linked)) {
                        queue.addLast(linked);
                    }
                }
            }
            for (String ip : profile.ips.keySet()) {
                for (UUID linked : byIp.getOrDefault(ip, Set.of())) {
                    if (visited.add(linked)) {
                        queue.addLast(linked);
                    }
                }
            }
        }
        return buildChain(root, current, visited, byDevice, byIp);
    }

    public AccountChain chainByDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return emptyChain(null);
        }
        UUID root = null;
        for (PlayerProfile profile : profiles.values()) {
            synchronized (profile) {
                if (profile.devices.containsKey(deviceId)) {
                    root = UUID.fromString(profile.uuid);
                    break;
                }
            }
        }
        if (root == null) {
            return emptyChain(null);
        }
        return chain(root);
    }

    private AccountChain buildChain(UUID root, Map<UUID, PlayerProfile> all, Set<UUID> visited,
                                    Map<String, Set<UUID>> byDevice, Map<String, Set<UUID>> byIp) {
        Set<String> devices = new LinkedHashSet<>();
        Set<String> ips = new LinkedHashSet<>();
        for (UUID id : visited) {
            PlayerProfile profile = all.get(id);
            if (profile == null) {
                continue;
            }
            devices.addAll(profile.devices.keySet());
            ips.addAll(profile.ips.keySet());
        }
        List<AccountChain.Member> members = new ArrayList<>(visited.size());
        UUID primary = root;
        for (UUID id : visited) {
            PlayerProfile profile = all.get(id);
            if (profile == null) {
                continue;
            }
            Set<String> sharedDevices = new LinkedHashSet<>();
            for (String device : profile.devices.keySet()) {
                if (byDevice.getOrDefault(device, Set.of()).size() > 1) {
                    sharedDevices.add(device);
                }
            }
            Set<String> sharedIps = new LinkedHashSet<>();
            for (String ip : profile.ips.keySet()) {
                if (byIp.getOrDefault(ip, Set.of()).size() > 1) {
                    sharedIps.add(ip);
                }
            }
            members.add(new AccountChain.Member(profile, sharedDevices, sharedIps));
            PlayerProfile best = all.get(primary);
            if (best == null || profile.firstSeen < best.firstSeen
                    || (profile.firstSeen == best.firstSeen && id.toString().compareTo(primary.toString()) < 0)) {
                primary = id;
            }
        }
        members.sort(Comparator.comparing((AccountChain.Member member) -> member.profile().firstSeen)
                .thenComparing(member -> member.profile().name, String.CASE_INSENSITIVE_ORDER));
        PlayerProfile primaryProfile = all.get(primary);
        PlayerProfile rootProfile = all.get(root);
        return new AccountChain(root,
                rootProfile == null ? "" : rootProfile.name,
                primary,
                primaryProfile == null ? "" : primaryProfile.name,
                List.copyOf(members), Set.copyOf(devices), Set.copyOf(ips));
    }

    private static AccountChain emptyChain(UUID root) {
        return new AccountChain(root, "", null, "", List.of(), Set.of(), Set.of());
    }

    public void recordJoin(UUID uuid, String name, String ip, long now) {
        mutate(uuid, profile -> {
            profile.name = name == null || name.isBlank() ? profile.name : name;
            addName(profile, name);
            if (profile.firstSeen == 0L) {
                profile.firstSeen = now;
            }
            profile.lastSeen = now;
            profile.joins++;
            if (ip != null && !ip.isBlank()) {
                touchLink(profile.ips, ip, now);
            }
            // A previous session without a quit (crash/kick) is closed here.
            if (!profile.sessions.isEmpty()) {
                PlayerProfile.SessionStat previous = profile.sessions.get(profile.sessions.size() - 1);
                if (previous.quit == 0L) {
                    previous.quit = now;
                }
            }
            PlayerProfile.SessionStat session = new PlayerProfile.SessionStat();
            session.join = now;
            session.ip = ip == null ? "" : ip;
            profile.sessions.add(session);
            trim(profile.sessions, MAX_SESSIONS, item -> item.join);
        });
    }

    public void recordDevice(UUID uuid, String name, String deviceId, long now) {
        if (deviceId == null || deviceId.isBlank() || deviceId.equals("0")) {
            return;
        }
        mutate(uuid, profile -> {
            profile.name = name == null || name.isBlank() ? profile.name : name;
            addName(profile, name);
            profile.lastSeen = now;
            touchLink(profile.devices, deviceId, now);
        });
    }

    /**
     * Imports a device id that was already known before the statistics store
     * existed (the legacy devices.json file). Does not increment the use count
     * on every restart.
     */
    public void importDevice(UUID uuid, String name, String deviceId, long now) {
        if (deviceId == null || deviceId.isBlank() || deviceId.equals("0")) {
            return;
        }
        mutate(uuid, profile -> {
            profile.name = name == null || name.isBlank() ? profile.name : name;
            addName(profile, name);
            profile.lastSeen = Math.max(profile.lastSeen, now);
            PlayerProfile.LinkStat stat = profile.devices.get(deviceId);
            if (stat == null) {
                touchLink(profile.devices, deviceId, now);
            } else {
                stat.lastSeen = Math.max(stat.lastSeen, now);
            }
        });
    }

    public void recordClassification(UUID uuid, String name, Classification classification,
                                     SessionSnapshot snapshot, long now) {
        if (classification == null) {
            return;
        }
        mutate(uuid, profile -> {
            profile.name = name == null || name.isBlank() ? profile.name : name;
            addName(profile, name);
            profile.lastSeen = now;
            if (profile.firstSeen == 0L) {
                profile.firstSeen = now;
            }
            for (String mod : classification.mods()) {
                if (mod == null || mod.isBlank()) {
                    continue;
                }
                PlayerProfile.ModStat stat = profile.mods.computeIfAbsent(mod,
                        ignored -> new PlayerProfile.ModStat());
                if (stat.firstSeen == 0L) {
                    stat.firstSeen = now;
                }
                stat.lastSeen = now;
                stat.count++;
                stat.lastClass = classification.clientClass().name();
            }
            for (Evidence evidence : classification.evidence()) {
                String key = key(evidence.kind(), evidence.detail());
                PlayerProfile.DetectionStat stat = profile.detections.computeIfAbsent(key,
                        ignored -> new PlayerProfile.DetectionStat());
                if (stat.firstSeen == 0L) {
                    stat.firstSeen = now;
                }
                stat.lastSeen = now;
                stat.count++;
                stat.detail = text(evidence.detail());
            }
            String classKey = "class:" + classification.clientClass().name();
            PlayerProfile.DetectionStat classStat = profile.detections.computeIfAbsent(classKey,
                    ignored -> new PlayerProfile.DetectionStat());
            if (classStat.firstSeen == 0L) {
                classStat.firstSeen = now;
            }
            classStat.lastSeen = now;
            classStat.count++;
            classStat.detail = "score=" + classification.score();
            if (snapshot != null) {
                String brand = snapshot.brand();
                if (brand != null && !brand.isBlank()) {
                    PlayerProfile.BrandStat stat = profile.brands.computeIfAbsent(brand,
                            ignored -> new PlayerProfile.BrandStat());
                    if (stat.firstSeen == 0L) {
                        stat.firstSeen = now;
                    }
                    stat.lastSeen = now;
                    stat.count++;
                }
                profile.channels.addAll(snapshot.channels());
                snapshot.passiveMods().values().forEach(mod -> profile.channels.add(mod.channel()));
                profile.channels.addAll(snapshot.channelViolations());
                profile.knownPacks.addAll(snapshot.modPacks());
                profile.lastObservations.clear();
                for (KeyObservation observation : snapshot.observations().values()) {
                    profile.lastObservations.put(observation.key().id(), observation.kind().name());
                }
            }
            profile.lastClass = classification.clientClass().name();
            profile.lastScore = classification.score();
            profile.lastClassified = now;
            profile.lastMods = classification.mods().stream().sorted().toList();
            profile.lastEvidence = classification.evidence().stream()
                    .map(evidence -> key(evidence.kind(), evidence.detail())).toList();
            PlayerProfile.SessionStat session = currentSession(profile, now);
            session.clientClass = classification.clientClass().name();
            session.score = classification.score();
            session.mods = profile.lastMods;
            session.detections = profile.lastEvidence;
            if (snapshot != null) {
                session.brand = snapshot.brand() == null ? "" : snapshot.brand();
            }
            trim(profile.mods, MAX_MODS, stat -> stat.lastSeen);
            trim(profile.detections, MAX_DETECTIONS, stat -> stat.lastSeen);
            trim(profile.brands, MAX_BRANDS, stat -> stat.lastSeen);
            trim(profile.devices, MAX_DEVICES, stat -> stat.lastSeen);
            trim(profile.ips, MAX_IPS, stat -> stat.lastSeen);
            trim(profile.channels, MAX_CHANNELS);
            trim(profile.knownPacks, MAX_PACKS);
        });
    }

    public void recordQuit(UUID uuid, String name, SessionSnapshot snapshot, long now) {
        mutate(uuid, profile -> {
            profile.lastSeen = now;
            addName(profile, name);
            if (snapshot != null) {
                if (snapshot.brand() != null && !snapshot.brand().isBlank()) {
                    PlayerProfile.BrandStat stat = profile.brands.computeIfAbsent(snapshot.brand(),
                            ignored -> new PlayerProfile.BrandStat());
                    if (stat.firstSeen == 0L) {
                        stat.firstSeen = now;
                    }
                    stat.lastSeen = now;
                    stat.count++;
                    trim(profile.brands, MAX_BRANDS, item -> item.lastSeen);
                }
                profile.channels.addAll(snapshot.channels());
                snapshot.passiveMods().values().forEach(mod -> profile.channels.add(mod.channel()));
                profile.channels.addAll(snapshot.channelViolations());
                profile.knownPacks.addAll(snapshot.modPacks());
                trim(profile.channels, MAX_CHANNELS);
                trim(profile.knownPacks, MAX_PACKS);
            }
            PlayerProfile.SessionStat session = currentSession(profile, now);
            session.quit = now;
            if (snapshot != null && (session.brand == null || session.brand.isBlank())) {
                session.brand = snapshot.brand() == null ? "" : snapshot.brand();
            }
        });
    }

    private static PlayerProfile.SessionStat currentSession(PlayerProfile profile, long now) {
        if (profile.sessions.isEmpty()) {
            PlayerProfile.SessionStat session = new PlayerProfile.SessionStat();
            session.join = now;
            profile.sessions.add(session);
            return session;
        }
        PlayerProfile.SessionStat last = profile.sessions.get(profile.sessions.size() - 1);
        if (last.quit != 0L) {
            PlayerProfile.SessionStat session = new PlayerProfile.SessionStat();
            session.join = now;
            profile.sessions.add(session);
            trim(profile.sessions, MAX_SESSIONS, item -> item.join);
            return session;
        }
        return last;
    }

    private void mutate(UUID uuid, java.util.function.Consumer<PlayerProfile> action) {
        if (uuid == null) {
            return;
        }
        PlayerProfile profile = getOrCreate(uuid, null);
        synchronized (profile) {
            action.accept(profile);
        }
        dirty.add(uuid);
    }

    private static void addName(PlayerProfile profile, String name) {
        if (name == null || name.isBlank()) {
            return;
        }
        for (String existing : profile.names) {
            if (existing.equalsIgnoreCase(name)) {
                return;
            }
        }
        profile.names.add(name);
        while (profile.names.size() > MAX_NAMES) {
            profile.names.remove(0);
        }
    }

    private static void touchLink(Map<String, PlayerProfile.LinkStat> links, String key, long now) {
        PlayerProfile.LinkStat stat = links.computeIfAbsent(key, ignored -> new PlayerProfile.LinkStat());
        if (stat.firstSeen == 0L) {
            stat.firstSeen = now;
        }
        stat.lastSeen = now;
        stat.count++;
    }

    private static String key(String kind, String detail) {
        String safeKind = text(kind);
        String safeDetail = text(detail);
        return safeDetail.isBlank() ? safeKind : safeKind + ":" + safeDetail;
    }

    private static String text(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.replace('\n', ' ').replace('\r', ' ').trim();
        return trimmed.length() <= MAX_TEXT ? trimmed : trimmed.substring(0, MAX_TEXT);
    }

    private static <T> void trim(Map<String, T> map, int max, ToLongFunction<T> lastSeen) {
        while (map.size() > max) {
            String oldest = null;
            long oldestTime = Long.MAX_VALUE;
            for (Map.Entry<String, T> entry : map.entrySet()) {
                long time = lastSeen.applyAsLong(entry.getValue());
                if (time < oldestTime) {
                    oldestTime = time;
                    oldest = entry.getKey();
                }
            }
            if (oldest == null) {
                return;
            }
            map.remove(oldest);
        }
    }

    private static <T> void trim(List<T> list, int max, ToLongFunction<T> lastSeen) {
        while (list.size() > max) {
            int oldest = 0;
            long oldestTime = Long.MAX_VALUE;
            for (int i = 0; i < list.size(); i++) {
                long time = lastSeen.applyAsLong(list.get(i));
                if (time < oldestTime) {
                    oldestTime = time;
                    oldest = i;
                }
            }
            list.remove(oldest);
        }
    }

    private static void trim(Set<String> set, int max) {
        var iterator = set.iterator();
        while (set.size() > max && iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    private PlayerProfile snapshot(PlayerProfile profile) {
        synchronized (profile) {
            return GSON.fromJson(GSON.toJson(profile), PlayerProfile.class);
        }
    }

    public void flushNow() {
        flushDirty();
    }

    private void flushDirty() {
        if (dirty.isEmpty()) {
            return;
        }
        List<UUID> batch = new ArrayList<>(dirty);
        for (UUID uuid : batch) {
            if (!dirty.remove(uuid)) {
                continue;
            }
            PlayerProfile profile = profiles.get(uuid);
            if (profile == null) {
                continue;
            }
            try {
                write(profile);
            } catch (IOException error) {
                dirty.add(uuid);
                LOG.log(Level.WARNING, "Could not write AntiScope statistics for " + uuid, error);
            }
        }
    }

    private void write(PlayerProfile profile) throws IOException {
        String json;
        synchronized (profile) {
            json = GSON.toJson(profile);
        }
        Files.createDirectories(directory);
        Path target = directory.resolve(profile.uuid + ".json");
        Path temporary = directory.resolve(profile.uuid + ".json.tmp");
        Files.writeString(temporary, json, StandardCharsets.UTF_8);
        move(temporary, target);
    }

    private static void move(Path source, Path target) throws IOException {
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                try {
                    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (IOException error) {
                if (attempt == 19) {
                    throw error;
                }
                try {
                    Thread.sleep(10L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while replacing " + target, interrupted);
                }
            }
        }
    }

    @Override
    public void close() {
        writer.shutdown();
        flushNow();
        try {
            if (!writer.awaitTermination(2, TimeUnit.SECONDS)) {
                writer.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            writer.shutdownNow();
        }
    }
}