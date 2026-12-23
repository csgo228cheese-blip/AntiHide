package dev.serverdev.antiscope.text;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageCatalogTest {

    private static YamlConfiguration load(String name) throws Exception {
        try (InputStream stream = MessageCatalogTest.class.getResourceAsStream("/" + name)) {
            assertNotNull(stream, name);
            return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    @Test
    void everyKeyIsPlainStringWithoutDotPathConflicts() throws Exception {
        for (String name : List.of("messages.yml", "messages_ru_RU.yml")) {
            YamlConfiguration yaml = load(name);
            for (String key : yaml.getKeys(false)) {
                assertFalse(key.contains("."), name + ":" + key);
                assertFalse(key.equals("yes") || key.equals("no"), name + ": YAML boolean key " + key);
                assertInstanceOf(String.class, yaml.get(key), name + ":" + key);
            }
            assertNotNull(Messages.rawString(yaml, "alert"), name + ": alert");
            assertNotNull(Messages.rawString(yaml, "alert-critical-cheat"), name + ": alert-critical-cheat");
            assertNotNull(Messages.rawString(yaml, "alert-critical-unexpected"), name + ": alert-critical-unexpected");
            assertNotNull(Messages.rawString(yaml, "word-yes"), name + ": word-yes");
            assertNotNull(Messages.rawString(yaml, "word-no"), name + ": word-no");
        }
    }

    @Test
    void russianAndEnglishCatalogsHaveTheSameKeys() throws Exception {
        assertEquals(Set.copyOf(load("messages.yml").getKeys(false)),
                Set.copyOf(load("messages_ru_RU.yml").getKeys(false)));
    }

    @Test
    void dotPathConflictIsSkippedInsteadOfLeakingASection() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("alert: line one\nalert.console: console line\n");
        assertNull(Messages.rawString(yaml, "alert"));
    }

    @Test
    void multilineTemplatesParseLineByLineWithoutLeakingTags() throws Exception {
        for (String name : List.of("messages.yml", "messages_ru_RU.yml")) {
            YamlConfiguration yaml = load(name);
            for (String key : yaml.getKeys(false)) {
                String raw = Messages.rawString(yaml, key);
                assertNotNull(raw, name + ":" + key);
                for (String line : raw.split("\n", -1)) {
                    if (line.isEmpty()) {
                        continue;
                    }
                    String plain = PlainTextComponentSerializer.plainText()
                            .serialize(MiniMessage.miniMessage().deserialize(line));
                    assertFalse(plain.contains("<") || plain.contains(">"),
                            name + ":" + key + " leaked a literal tag: " + plain);
                }
            }
        }
    }

    @Test
    void playerLocaleSelectsLanguageAndConsoleUsesConfigured() {
        assertTrue(Messages.russian("ru", true, "en_EN"));
        assertFalse(Messages.russian("en", true, "ru_RU"));
        assertTrue(Messages.russian("en", false, "ru_RU"));
        assertTrue(Messages.russian(null, true, "ru_RU"));
        assertFalse(Messages.russian(null, true, "en_EN"));
    }

    @Test
    void placeholdersAndMultilineTemplatesAreRendered() {
        String rendered = Messages.apply("%player%|%mods%|%missing%",
                Map.of("player", "Crithel", "mods", "meteor-client"));
        assertEquals("Crithel|meteor-client|%missing%", rendered);
        assertTrue(Messages.apply("a\nb", Map.of()).split("\n").length == 2);
    }

    @Test
    void placeholderValuesCannotInjectMiniMessageTags() {
        String line = Messages.apply("<gray>%brand%</gray>", Map.of("brand", "<red>Fake\\Client"));
        String plain = PlainTextComponentSerializer.plainText()
                .serialize(MiniMessage.miniMessage().deserialize(line));
        assertEquals("<red>Fake\\Client", plain);
    }
}
