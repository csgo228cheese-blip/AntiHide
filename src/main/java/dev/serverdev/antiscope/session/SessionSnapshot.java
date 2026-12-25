package dev.serverdev.antiscope.session;

import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.passive.KnownPacks;
import dev.serverdev.antiscope.probe.passive.ModChannels;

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
        boolean packDownloadMissing,
        Map<String, ModChannels.PassiveMod> passiveMods,
        Set<String> channelViolations) {

    public SessionSnapshot {
        channels = Set.copyOf(channels);
        observations = Map.copyOf(observations);
        passiveMods = Map.copyOf(passiveMods == null ? Map.of() : passiveMods);
        channelViolations = Set.copyOf(channelViolations == null ? Set.of() : channelViolations);
    }

    public SessionSnapshot(UUID uuid, String name, String brand, Set<String> channels, KnownPacks knownPacks,
                           Map<String, KeyObservation> observations, PackState pack, long joinedAtTick,
                           long nowTick, int probedBatches) {
        this(uuid, name, brand, channels, knownPacks, observations, pack, joinedAtTick, nowTick,
                probedBatches, false, Map.of(), Set.of());
    }

    public SessionSnapshot(UUID uuid, String name, String brand, Set<String> channels, KnownPacks knownPacks,
                           Map<String, KeyObservation> observations, PackState pack, long joinedAtTick,
                           long nowTick, int probedBatches, boolean packDownloadMissing) {
        this(uuid, name, brand, channels, knownPacks, observations, pack, joinedAtTick, nowTick,
                probedBatches, packDownloadMissing, Map.of(), Set.of());
    }

    public List<String> channelList() {
        return channels.stream().sorted().toList();
    }

    public List<String> modPacks() {
        return knownPacks.modPacks();
    }

    public List<String> passiveModList() {
        return passiveMods.values().stream()
                .map(mod -> mod.mod() + (mod.version() == null ? "" : "@" + mod.version()) + ":" + mod.channel())
                .sorted()
                .toList();
    }
}