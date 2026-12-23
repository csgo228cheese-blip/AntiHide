package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.config.PackProtection;
import dev.serverdev.antiscope.keys.Confidence;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ModCategory;
import dev.serverdev.antiscope.keys.ProbeKey;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackBuilderTest {

    private static final ProbeKey METEOR = new ProbeKey("key.meteor-client.open-gui", "meteor-client",
            "Meteor Client", KeyType.TRANSLATE, ModCategory.HACK, Confidence.HIGH, true);
    private static final ProbeKey SODIUM = new ProbeKey("sodium.option_impact.low", "sodium",
            "Sodium", KeyType.TRANSLATE, ModCategory.UTILITY, Confidence.HIGH, true);
    private static final ProbeKey KEYBIND = new ProbeKey("key.freecam.toggle", "freecam",
            "Freecam", KeyType.KEYBIND, ModCategory.DISALLOWED, Confidence.HIGH, true);

    private static Map<String, byte[]> entries(byte[] zip) throws Exception {
        java.nio.file.Path file = java.nio.file.Files.createTempFile("antiscope-pack", ".zip");
        try {
            java.nio.file.Files.write(file, zip);
            Map<String, byte[]> map = new java.util.LinkedHashMap<>();
            try (java.util.zip.ZipFile archive = new java.util.zip.ZipFile(file.toFile())) {
                var enumeration = archive.entries();
                while (enumeration.hasMoreElements()) {
                    java.util.zip.ZipEntry entry = enumeration.nextElement();
                    try (InputStream in = archive.getInputStream(entry)) {
                        map.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
            return map;
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    @Test
    void packContainsMetaAndEveryLanguage() throws Exception {
        byte[] zip = PackBuilder.build(List.of(METEOR, SODIUM), true);
        Map<String, byte[]> entries = entries(zip);

        assertTrue(entries.containsKey("pack.mcmeta"));
        assertEquals(ToastSilencer.LANGUAGES.size(),
                entries.keySet().stream().filter(name -> name.startsWith("assets/minecraft/lang/")).count());
        for (String language : ToastSilencer.LANGUAGES) {
            assertTrue(entries.containsKey("assets/minecraft/lang/" + language + ".json"), language);
        }

        String meta = new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8);
        assertTrue(meta.contains("supported_formats"));

        String ru = new String(entries.get("assets/minecraft/lang/ru_ru.json"), StandardCharsets.UTF_8);
        assertTrue(ru.contains(ShimStrings.valueFor(METEOR)));
        assertTrue(ru.contains("\"" + ToastSilencer.TOAST_KEYS.get(0) + "\":\"\""));
    }

    @Test
    void keybindKeysAreNotShimmed() throws Exception {
        byte[] zip = PackBuilder.build(List.of(METEOR, KEYBIND), true);
        Map<String, byte[]> entries = entries(zip);

        String en = new String(entries.get("assets/minecraft/lang/en_us.json"), StandardCharsets.UTF_8);
        assertTrue(en.contains("key.meteor-client.open-gui"));
        assertFalse(en.contains("key.freecam.toggle"));
    }

    @Test
    void transparentToastIsFullSize() throws Exception {
        byte[] zip = PackBuilder.build(List.of(METEOR), true);
        Map<String, byte[]> entries = entries(zip);

        byte[] png = entries.get(PackBuilder.TOAST_TEXTURE);
        assertNotNull(png);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(160, image.getWidth());
        assertEquals(32, image.getHeight());
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                assertEquals(0, image.getRGB(x, y) >>> 24, "alpha at " + x + "," + y);
            }
        }
    }

    @Test
    void silentPackCanOmitTheToastTexture() throws Exception {
        byte[] zip = PackBuilder.build(List.of(METEOR), false);
        Map<String, byte[]> entries = entries(zip);

        assertFalse(entries.containsKey(PackBuilder.TOAST_TEXTURE));
        assertTrue(entries.containsKey("pack.mcmeta"));
    }

    @Test
    void sha1IsStableAndVersioned() {
        byte[] first = PackBuilder.build(List.of(METEOR, SODIUM), true);
        byte[] second = PackBuilder.build(List.of(METEOR, SODIUM), true);
        byte[] other = PackBuilder.build(List.of(METEOR), true);

        assertEquals(PackBuilder.sha1(first), PackBuilder.sha1(second));
        assertNotEquals(PackBuilder.sha1(first), PackBuilder.sha1(other));
        assertEquals(40, PackBuilder.sha1(first).length());
    }

    @Test
    void obfuscatedPackIsNotAStreamableZip() throws Exception {
        byte[] archive = PackBuilder.build(List.of(METEOR), true, PackProtection.OBFUSCATED);

        int entries = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(archive))) {
            while (in.getNextEntry() != null) {
                entries++;
            }
        } catch (RuntimeException rejected) {
            return;
        }
        assertEquals(0, entries, "a streaming unzip must not list the entries");
        assertTrue(archive.length > 4);
        assertEquals('P', (char) archive[0]);
        assertEquals('K', (char) archive[1]);
    }

    @Test
    void unobfuscatedPackIsAStreamableZip() throws Exception {
        byte[] archive = PackBuilder.build(List.of(METEOR), true, PackProtection.NONE);

        int entries = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(archive))) {
            while (in.getNextEntry() != null) {
                entries++;
            }
        }
        assertEquals(ToastSilencer.LANGUAGES.size() + 2, entries);
    }

    @Test
    void protectionChangesTheBytesButKeepsTheContent() throws Exception {
        byte[] plain = PackBuilder.build(List.of(METEOR), true, PackProtection.NONE);
        byte[] protectedPack = PackBuilder.build(List.of(METEOR), true, PackProtection.OBFUSCATED);

        assertNotEquals(PackBuilder.sha1(plain), PackBuilder.sha1(protectedPack));
        assertEquals(entries(plain).keySet(), entries(protectedPack).keySet());
    }
    @Test
    void canaryIsAlwaysPresent() throws Exception {
        byte[] zip = PackBuilder.build(List.of(), true);
        String en = new String(entries(zip).get("assets/minecraft/lang/en_us.json"), StandardCharsets.UTF_8);

        assertTrue(en.contains("\"" + PackBuilder.CANARY_KEY + "\":\"" + PackBuilder.CANARY_VALUE + "\""));
    }

    @Test
    void nonceChangesTheHashWithoutTouchingTheShimContent() throws Exception {
        byte[] first = PackBuilder.build(List.of(METEOR), true, PackProtection.OBFUSCATED, "nonce-a");
        byte[] second = PackBuilder.build(List.of(METEOR), true, PackProtection.OBFUSCATED, "nonce-b");
        byte[] repeated = PackBuilder.build(List.of(METEOR), true, PackProtection.OBFUSCATED, "nonce-a");

        assertNotEquals(PackBuilder.sha1(first), PackBuilder.sha1(second));
        assertEquals(PackBuilder.sha1(first), PackBuilder.sha1(repeated));
        Map<String, byte[]> entries = entries(first);
        assertEquals("nonce-a", new String(entries.get(PackBuilder.NONCE_ENTRY), StandardCharsets.UTF_8));
        String en = new String(entries.get("assets/minecraft/lang/en_us.json"), StandardCharsets.UTF_8);
        assertTrue(en.contains(ShimStrings.valueFor(METEOR)));
    }
}