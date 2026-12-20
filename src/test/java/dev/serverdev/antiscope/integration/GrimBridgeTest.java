package dev.serverdev.antiscope.integration;

import ac.grim.grimac.api.GrimAPIProvider;
import ac.grim.grimac.api.external.ExternalCheckApi;
import ac.grim.grimac.api.external.ExternalCheckDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrimBridgeTest {

    static class FakeApi implements ExternalCheckApi {
        final Map<String, ExternalCheckDefinition> definitions = new LinkedHashMap<>();
        final Map<String, String> flags = new LinkedHashMap<>();

        @Override
        public void register(ExternalCheckDefinition definition) {
            definitions.put(definition.id(), definition);
        }

        @Override
        public boolean unregister(String checkId) {
            return definitions.remove(checkId) != null;
        }

        @Override
        public boolean flag(UUID playerId, String checkId, String verbose) {
            if (!definitions.containsKey(checkId)) {
                throw new IllegalArgumentException(checkId);
            }
            flags.put(playerId + ":" + checkId, verbose);
            return true;
        }

        @Override
        public Collection<ExternalCheckDefinition> getRegisteredChecks() {
            return definitions.values();
        }
    }

    private final Logger logger = Logger.getLogger("AntiScopeBridgeTest");

    @BeforeEach
    void setUp() {
        GrimAPIProvider.api = null;
    }

    @AfterEach
    void tearDown() {
        GrimAPIProvider.api = null;
    }

    @Test
    void registersAndFlags() throws Exception {
        FakeApi api = new FakeApi();
        GrimAPIProvider.api = api;
        GrimBridge bridge = new GrimBridge(dev.serverdev.antiscope.integration.GrimBridgeTest.class.getClassLoader(), logger);

        assertTrue(bridge.activate(GrimCheck.INSTANCE));
        assertTrue(bridge.isActive());
        assertEquals("AntiScope", api.definitions.get("antiscope").name());

        UUID uuid = UUID.randomUUID();
        assertTrue(bridge.flag(uuid, "antiscope", "class=CONFIRMED_CHEAT mods=[meteor-client]"));
        assertEquals("class=CONFIRMED_CHEAT mods=[meteor-client]", api.flags.get(uuid + ":antiscope"));
    }

    @Test
    void skipsUnsupportedBuild() throws Exception {
        GrimAPIProvider.api = "not an api";
        GrimBridge bridge = new GrimBridge(dev.serverdev.antiscope.integration.GrimBridgeTest.class.getClassLoader(), logger);

        assertFalse(bridge.activate(GrimCheck.INSTANCE));
        assertFalse(bridge.isActive());
    }

    @Test
    void unregistersOnDeactivate() throws Exception {
        FakeApi api = new FakeApi();
        GrimAPIProvider.api = api;
        GrimBridge bridge = new GrimBridge(dev.serverdev.antiscope.integration.GrimBridgeTest.class.getClassLoader(), logger);
        bridge.activate(GrimCheck.INSTANCE);

        bridge.deactivate();

        assertTrue(api.definitions.isEmpty());
        assertFalse(bridge.isActive());
        assertFalse(bridge.flag(UUID.randomUUID(), "antiscope", "x"));
    }

    @Test
    void truncatesVerboseTo512() throws Exception {
        FakeApi api = new FakeApi();
        GrimAPIProvider.api = api;
        GrimBridge bridge = new GrimBridge(dev.serverdev.antiscope.integration.GrimBridgeTest.class.getClassLoader(), logger);
        bridge.activate(GrimCheck.INSTANCE);
        String longText = "x".repeat(600);

        bridge.flag(UUID.randomUUID(), "antiscope", longText);

        assertEquals(512, api.flags.values().iterator().next().length());
    }

    @Test
    void missingProviderIsClassNotFoundException() {
        // Provider class exists in tests; simulation of an anticheat without the API is covered by
        // skipsUnsupportedBuild. Here we only assert that a non-initialised provider is rejected.
        GrimBridge bridge = new GrimBridge(dev.serverdev.antiscope.integration.GrimBridgeTest.class.getClassLoader(), logger);
        boolean threw = false;
        try {
            bridge.activate(GrimCheck.INSTANCE);
        } catch (IllegalStateException | ReflectiveOperationException error) {
            threw = true;
        }
        assertTrue(threw);
    }

    @Test
    void reportsFailureOnceAndKeepsGoing() throws Exception {
        List<Level> levels = new ArrayList<>();
        Logger capture = Logger.getAnonymousLogger();
        capture.setUseParentHandlers(false);
        capture.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                levels.add(record.getLevel());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        FakeApi api = new FakeApi() {
            @Override
            public boolean flag(UUID playerId, String checkId, String verbose) {
                throw new IllegalStateException("boom");
            }
        };
        GrimAPIProvider.api = api;
        GrimBridge bridge = new GrimBridge(GrimBridgeTest.class.getClassLoader(), capture);
        bridge.activate(GrimCheck.INSTANCE);

        assertFalse(bridge.flag(UUID.randomUUID(), "antiscope", "a"));
        assertFalse(bridge.flag(UUID.randomUUID(), "antiscope", "b"));
        assertEquals(1, levels.stream().filter(level -> level == Level.WARNING).count());
    }
}