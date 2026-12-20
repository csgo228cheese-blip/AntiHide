package dev.serverdev.antiscope.keys;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyCatalogTest {

    @Test
    void userOverrideReplacesBuiltin() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("keys", List.of(Map.of(
                "id", "key.meteor-client.open-gui",
                "mod", "meteor-client",
                "label", "Meteor Client (disabled)",
                "type", "KEYBIND",
                "category", "HACK",
                "confidence", "LOW",
                "enabled", false)));

        KeyCatalog catalog = KeyCatalog.load(yaml);

        ProbeKey key = catalog.byId("key.meteor-client.open-gui");
        assertNotNull(key);
        assertEquals(Confidence.LOW, key.confidence());
        assertFalse(key.builtin());
        assertTrue(catalog.enabled().stream().noneMatch(k -> k.id().equals("key.meteor-client.open-gui")));
    }

    @Test
    void duplicatesCollapseLastWins() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("keys", List.of(
                Map.of("id", "key.test.a", "mod", "a", "label", "A", "type", "TRANSLATE",
                        "category", "INFO", "confidence", "LOW"),
                Map.of("id", "key.test.a", "mod", "b", "label", "B", "type", "TRANSLATE",
                        "category", "HACK", "confidence", "HIGH")));

        KeyCatalog catalog = KeyCatalog.load(yaml);

        assertEquals("b", catalog.byId("key.test.a").mod());
    }

    @Test
    void invalidEntriesAreIgnored() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("keys", List.of(
                Map.of("id", "", "mod", "x"),
                Map.of("mod", "no-id"),
                Map.of("id", "key.test.ok", "mod", "ok", "label", "OK", "type", "NOPE",
                        "category", "HACK", "confidence", "HIGH")));

        KeyCatalog catalog = KeyCatalog.load(yaml);

        assertNotNull(catalog.byId("key.test.ok"));
        assertEquals(KeyType.TRANSLATE, catalog.byId("key.test.ok").type());
        assertNull(catalog.byId(""));
        assertTrue(catalog.all().stream().anyMatch(k -> k.id().equals("key.meteor-client.open-gui")));
    }

    @Test
    void userKeyIsAddedNextToBuiltins() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("keys", List.of(Map.of(
                "id", "key.custom.cheat",
                "mod", "custom",
                "label", "Custom",
                "type", "KEYBIND",
                "category", "HACK",
                "confidence", "MEDIUM")));

        KeyCatalog catalog = KeyCatalog.load(yaml);

        assertNotNull(catalog.byId("key.custom.cheat"));
        assertTrue(catalog.all().size() > BuiltInKeys.all().size());
        assertEquals(1, catalog.enabled().stream().filter(k -> k.mod().equals("custom")).count());
    }
}