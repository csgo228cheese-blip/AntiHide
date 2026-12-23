package dev.serverdev.antiscope.session;

import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.passive.KnownPacks;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable view of a player's client profile at classification time.
 */
public record SessionSnapshot(
        UUID uuid,
        String name,
        String brand,
        Set<String> channels,
        KnownPacks knownPacks,
        Map<String, KeyObservation> observations,
        PackState pack,
        long joinedAtTick,
        long nowTick,
        int probedBatches,
        boolean packDownloadMissing) {

    public SessionSnapshot {
        channels = Set.copyOf(channels);
        observations = Map.copyOf(observations);
    }

    public SessionSnapshot(UUID uuid, String name, String brand, Set<String> channels, KnownPacks knownPacks,
                           Map<String, KeyObservation> observations, PackState pack, long joinedAtTick,
                           long nowTick, int probedBatches) {
        this(uuid, name, brand, channels, knownPacks, observations, pack, joinedAtTick, nowTick,
                probedBatches, false);
    }

    public List<String> channelList() {
        return channels.stream().sorted().toList();
    }

    public List<String> modPacks() {
        return knownPacks.modPacks();
    }
}