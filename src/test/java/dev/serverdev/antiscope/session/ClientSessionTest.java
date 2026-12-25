package dev.serverdev.antiscope.session;

import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.KeyObservation;
import dev.serverdev.antiscope.probe.SignalKind;
import dev.serverdev.antiscope.probe.passive.ModChannels;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientSessionTest {

    private static final ProbeKey KEY = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.KEYBIND, ModCategory.HACK, Confidence.HIGH, true);

    @Test
    void strongerSignalWins() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 1);

        session.record(new KeyObservation(KEY, SignalKind.RAW_KEY, "raw", 1));
        session.record(new KeyObservation(KEY, SignalKind.RESOLVED, "Right Shift", 2));
        session.record(new KeyObservation(KEY, SignalKind.FALLBACK, "fb", 3));

        assertEquals(SignalKind.RESOLVED, session.snapshot().observations().get(KEY.id()).kind());
    }

    @Test
    void filterOverridesResolution() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 1);

        session.record(new KeyObservation(KEY, SignalKind.RESOLVED, "Right Shift", 1));
        session.record(new KeyObservation(KEY, SignalKind.FILTERED_CONTROL, "key.forward", 2));

        assertEquals(SignalKind.FILTERED_CONTROL, session.snapshot().observations().get(KEY.id()).kind());
    }

    @Test
    void snapshotIsAnImmutableCopy() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 1);
        session.addChannels(List.of("fabric:registry"));
        session.setBrand("Fabric");

        SessionSnapshot snapshot = session.snapshot();
        session.addChannels(List.of("c:test"));
        session.record(new KeyObservation(KEY, SignalKind.RESOLVED, "x", 1));

        assertEquals(Set.of("fabric:registry"), snapshot.channels());
        assertTrue(snapshot.observations().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.channels().add("x"));
        assertEquals(Set.of("fabric:registry", "c:test"), session.snapshot().channels());
    }

    @Test
    void channelsCanBeRemovedAndBrandNormalized() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 1);
        session.addChannels(List.of("fabric:registry", "test:x"));
        session.removeChannels(List.of("test:x"));

        assertEquals(Set.of("fabric:registry"), session.channels());
        session.setBrand("vanilla");
        assertEquals("vanilla", session.brand());
        assertNull(session.snapshot().observations().get("missing"));
    }

    @Test
    void registryRemovesSession() {
        UUID uuid = UUID.randomUUID();
        SessionRegistry registry = new SessionRegistry();

        ClientSession created = registry.create(uuid, "Steve", 5);
        assertEquals(created, registry.get(uuid));
        assertEquals(1, registry.all().size());

        registry.remove(uuid);
        assertNull(registry.get(uuid));
        assertTrue(registry.all().isEmpty());
    }

    @Test
    void recordsAndPackStateAreVisibleInSnapshot() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Alex", 10);
        session.record(new KeyObservation(KEY, SignalKind.RESOLVED, "Right Shift", 12));
        session.setPackState(PackState.LOADED);

        Map<String, KeyObservation> observations = session.snapshot().observations();
        assertEquals(1, observations.size());
        assertEquals(PackState.LOADED, session.snapshot().pack());
        assertEquals(List.of(), session.snapshot().modPacks());
    }

    @Test
    void passiveModKeepsVersionAndRecordsDirectionViolations() {
        ClientSession session = new ClientSession(UUID.randomUUID(), "Alex", 10);
        session.recordPassiveMod(new ModChannels.PassiveMod(ModChannels.VOICECHAT,
                "Simple Voice Chat", "compat=28", "voicechat:request_secret"), false);
        session.recordPassiveMod(new ModChannels.PassiveMod(ModChannels.VOICECHAT,
                "Simple Voice Chat", null, "voicechat:client_state"), false);
        session.recordPassiveMod(new ModChannels.PassiveMod(ModChannels.VOICECHAT,
                "Simple Voice Chat", null, "voicechat:secret"), true);

        SessionSnapshot snapshot = session.snapshot();

        assertEquals("compat=28", snapshot.passiveMods().get(ModChannels.VOICECHAT).version());
        assertEquals(Set.of("voicechat:secret"), snapshot.channelViolations());
        assertEquals(List.of("voicechat@compat=28:voicechat:request_secret"), snapshot.passiveModList());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.channelViolations().add("x"));
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.passiveMods().clear());
    }
}