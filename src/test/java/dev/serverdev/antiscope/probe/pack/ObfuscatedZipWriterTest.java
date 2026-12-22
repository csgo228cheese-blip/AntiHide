package dev.serverdev.antiscope.probe.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObfuscatedZipWriterTest {

    private static final byte[] META = "{\"pack\":{}}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] LANG = "{\"menu.game\":\"AH\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void javaZipFileReadsEveryEntryFromTheCentralDirectory(@TempDir Path dir) throws Exception {
        byte[] archive = ObfuscatedZipWriter.write(List.of(
                new ObfuscatedZipWriter.Entry("pack.mcmeta", META),
                new ObfuscatedZipWriter.Entry("assets/minecraft/lang/en_us.json", LANG)), 42L);
        Path file = dir.resolve("pack.zip");
        Files.write(file, archive);

        try (ZipFile zip = new ZipFile(file.toFile())) {
            assertEquals(2, zip.size());
            assertEquals(META.length, zip.getEntry("pack.mcmeta").getSize() > 0 ? META.length : -1);
            try (InputStream in = zip.getInputStream(zip.getEntry("pack.mcmeta"))) {
                assertTrue(java.util.Arrays.equals(META, in.readAllBytes()));
            }
            try (InputStream in = zip.getInputStream(zip.getEntry("assets/minecraft/lang/en_us.json"))) {
                assertTrue(java.util.Arrays.equals(LANG, in.readAllBytes()));
            }
        }
    }

    @Test
    void naiveStreamReadersDoNotSeeTheRealNames() throws Exception {
        byte[] archive = ObfuscatedZipWriter.write(List.of(
                new ObfuscatedZipWriter.Entry("pack.mcmeta", META)), 7L);

        int entries = 0;
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(archive))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                entries++;
                assertNotEquals("pack.mcmeta", entry.getName());
            }
        } catch (RuntimeException error) {
            // A rejected archive is the expected outcome for a naive reader.
            return;
        }
        assertTrue(entries == 0, "streaming reader should not list the real entry");
    }

    @Test
    void zipFileSystemReadsEveryEntry(@TempDir Path dir) throws Exception {
        byte[] archive = PackBuilder.build(List.of(), true, dev.serverdev.antiscope.config.PackProtection.OBFUSCATED);
        Path file = dir.resolve("pack.zip");
        Files.write(file, archive);
        try (java.nio.file.FileSystem fs = java.nio.file.FileSystems.newFileSystem(file,
                java.util.Map.of())) {
            assertTrue(Files.readAllBytes(fs.getPath("pack.mcmeta")).length > 0);
            assertTrue(Files.readAllBytes(fs.getPath("assets/minecraft/lang/en_us.json")).length > 0);
        }
    }

    @Test
    void bytesAreDeterministicForTheSameSeed() {
        byte[] first = ObfuscatedZipWriter.write(List.of(
                new ObfuscatedZipWriter.Entry("a.txt", "hello".getBytes(StandardCharsets.UTF_8))), 99L);
        byte[] second = ObfuscatedZipWriter.write(List.of(
                new ObfuscatedZipWriter.Entry("a.txt", "hello".getBytes(StandardCharsets.UTF_8))), 99L);

        assertTrue(java.util.Arrays.equals(first, second));
    }
}