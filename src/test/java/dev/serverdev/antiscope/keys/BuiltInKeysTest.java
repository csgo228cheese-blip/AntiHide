package dev.serverdev.antiscope.keys;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuiltInKeysTest {

    private static Map<String, ProbeKey> byId() {
        return BuiltInKeys.all().stream().collect(Collectors.toMap(ProbeKey::id, Function.identity()));
    }

    @Test
    void containsHackClientKeys() {
        Map<String, ProbeKey> keys = byId();

        assertTrue(keys.containsKey("key.meteor-client.open-gui"));
        assertTrue(keys.containsKey("liquidbounce.module.killaura.name"));
        assertTrue(keys.containsKey("descriptions.combat.aura"));
        assertTrue(keys.containsKey("key.freecam.toggle"));
        assertTrue(keys.containsKey("settings.antiXrayMode"));
        assertTrue(keys.containsKey("key.emotecraft.fastchoose"));
        assertTrue(keys.containsKey("key.emotecraft.stop"));
        assertTrue(keys.containsKey("key.category.emotecraft.keybinding"));
        assertEquals(ModCategory.UTILITY, keys.get("key.emotecraft.fastchoose").category());
        assertEquals(KeyType.KEYBIND, keys.get("key.emotecraft.fastchoose").type());
        assertEquals(KeyType.TRANSLATE, keys.get("key.category.emotecraft.keybinding").type());
        assertTrue(keys.containsKey("key.push_to_talk"));

        ProbeKey meteor = keys.get("key.meteor-client.open-gui");
        assertEquals(ModCategory.HACK, meteor.category());
        assertEquals(Confidence.HIGH, meteor.confidence());
        assertEquals(KeyType.KEYBIND, meteor.type());
        assertTrue(meteor.builtin());
    }

    @Test
    void hasAUsefulCatalogue() {
        assertTrue(BuiltInKeys.all().size() >= 20);
        assertTrue(BuiltInKeys.all().stream().allMatch(ProbeKey::builtin));
        assertTrue(BuiltInKeys.all().stream().noneMatch(key -> key.id().isBlank()));
    }

    @Test
    void everyCategoryIsRepresented() {
        assertTrue(BuiltInKeys.all().stream().anyMatch(key -> key.category() == ModCategory.HACK));
        assertTrue(BuiltInKeys.all().stream().anyMatch(key -> key.category() == ModCategory.DISALLOWED));
        assertTrue(BuiltInKeys.all().stream().anyMatch(key -> key.category() == ModCategory.UTILITY));
    }
}