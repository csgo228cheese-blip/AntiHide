package dev.serverdev.antiscope.session;

import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;
import dev.serverdev.antiscope.probe.passive.KnownPacks;
import dev.serverdev.antiscope.probe.passive.ModChannels;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player client profile. Mutated from the Netty thread (passive signals) and the main thread
 * (probes); every field is thread-safe on its own and {@link #snapshot()} returns a consistent copy.
 */
public final class ClientSession {

    private final UUID uuid;
    private final String name;
    private final long joinedAtTick;
    private final Set<String> channels = ConcurrentHashMap.newKeySet();
    private final Map<String, KeyObservation> observations = new ConcurrentHashMap<>();
    private final Map<String, ModChannels.PassiveMod> passiveMods = new ConcurrentHashMap<>();
    private final Set<String> channelViolations = ConcurrentHashMap.newKeySet();
    private volatile String brand = "unknown";
    private volatile KnownPacks knownPacks = KnownPacks.of(List.of());
    private volatile PackState pack = PackState.NOT_USED;
    private volatile boolean packDownloadMissing;
    private volatile int probedBatches;

    public ClientSession(UUID uuid, String name, long joinedAtTick) {
        this.uuid = uuid;
        this.name = name;
        this.joinedAtTick = joinedAtTick;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public long joinedAtTick() {
        return joinedAtTick;
    }

    public String brand() {
        return brand;
    }

    public void setBrand(String brand) {
        if (brand != null && !brand.isBlank()) {
            this.brand = brand;
        }
    }

    public Set<String> channels() {
        return Set.copyOf(channels);
    }

    public void addChannels(Collection<String> values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                channels.add(value);
            }
        }
    }

    public void removeChannels(Collection<String> values) {
        for (String value : values) {
            if (value != null) {
                channels.remove(value);
            }
        }
    }

    /**
     * Records a known mod payload seen on the wire. Version-bearing observations win over a plain
     * channel sighting; a later sighting keeps the already known version.
     */
    public void recordPassiveMod(ModChannels.PassiveMod mod, boolean directionViolation) {
        if (mod == null || mod.mod().isBlank() || mod.channel().isBlank()) {
            return;
        }
        if (directionViolation) {
            channelViolations.add(mod.channel());
        }
        passiveMods.merge(mod.mod(), mod, (current, incoming) -> {
            if (incoming.version() != null) {
                return incoming;
            }
            if (current.version() != null) {
                return current;
            }
            return incoming;
        });
    }

    public Map<String, ModChannels.PassiveMod> passiveMods() {
        return Map.copyOf(passiveMods);
    }

    public Set<String> channelViolations() {
        return Set.copyOf(channelViolations);
    }

    public KnownPacks knownPacks() {
        return knownPacks;
    }

    public void setKnownPacks(KnownPacks packs) {
        if (packs != null) {
            this.knownPacks = packs;
        }
    }

    public PackState packState() {
        return pack;
    }

    public void setPackState(PackState state) {
        if (state != null) {
            this.pack = state;
        }
    }

    /** The client reported SUCCESSFULLY_LOADED without requesting the pushed pack. */
    public boolean packDownloadMissing() {
        return packDownloadMissing;
    }

    public void setPackDownloadMissing(boolean missing) {
        this.packDownloadMissing = missing;
    }

    public void incrementProbedBatches() {
        probedBatches++;
    }

    public int probedBatches() {
        return probedBatches;
    }

    /**
     * Stores an observation unless a stronger one for the same key is already present. A detected
     * filter is the strongest signal and always wins.
     */
    public void record(KeyObservation observation) {
        if (observation == null || observation.key() == null) {
            return;
        }
        observations.merge(observation.key().id(), observation, (current, incoming) -> {
            if (current.kind() == SignalKind.FILTERED_CONTROL) {
                return current;
            }
            return incoming.kind().strength() >= current.kind().strength() ? incoming : current;
        });
    }

    public Map<String, KeyObservation> observations() {
        return Map.copyOf(observations);
    }

    public SessionSnapshot snapshot() {
        return snapshot(0);
    }

    public SessionSnapshot snapshot(long nowTick) {
        return new SessionSnapshot(uuid, name, brand, channels, knownPacks,
                new LinkedHashMap<>(observations), pack, joinedAtTick, nowTick, probedBatches,
                packDownloadMissing, passiveMods, channelViolations);
    }

    public List<String> mods() {
        List<String> mods = new ArrayList<>();
        for (KeyObservation observation : observations.values()) {
            if (observation.kind().isResolution() && !mods.contains(observation.key().mod())) {
                mods.add(observation.key().mod());
            }
        }
        return mods;
    }
}