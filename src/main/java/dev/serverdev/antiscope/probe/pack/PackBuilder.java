package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.config.PackProtection;
import dev.serverdev.antiscope.keys.KeyType;
import dev.serverdev.antiscope.keys.ProbeKey;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the probe resource pack in memory.
 *
 * <p>The pack is visually empty. Its only content is the language file of every client language:
 * shim values for the probed translation keys (so a reply that equals the shim proves the pack was
 * applied and the client is not filtering translations), the canary, and empty strings for the
 * resource-pack notification keys. The system toast sprite is a fully transparent 160x32 image,
 * so no plaque appears in the corner when the pack loads or when a later probe pack fails.</p>
 *
 * <p>Entry timestamps are fixed so the same key set always produces the same bytes and the same
 * SHA-1, which lets the HTTP endpoint be cached and the hash be compared across reloads.</p>
 */
public final class PackBuilder {

    public static final String CANARY_KEY = "antiscope.probe.alive";
    public static final String CANARY_VALUE = "AH_PROBE_ALIVE";
    public static final String TOAST_TEXTURE = "assets/minecraft/textures/gui/sprites/toast/system.png";
    public static final String NONCE_ENTRY = "assets/antiscope/nonce.txt";
    public static final int TOAST_WIDTH = 160;
    public static final int TOAST_HEIGHT = 32;

    private static final long FIXED_TIME = 1_700_000_000_000L;
    /** Stable seed: the same catalogue produces the same protected bytes and SHA-1. */
    private static final long OBFUSCATION_SEED = 0x5EED_1234_ABCDL;

    private PackBuilder() {
    }

    public static byte[] build(List<ProbeKey> keys, boolean silent) {
        return build(keys, silent, PackProtection.OBFUSCATED);
    }

    public static byte[] build(List<ProbeKey> keys, boolean silent, PackProtection protection) {
        return build(keys, silent, protection, null);
    }

    /**
     * Builds the pack with an optional per-push nonce entry. A nonce changes the bytes and SHA-1
     * without touching the shim language files, so a client cannot satisfy the probe from its
     * resource-pack cache and the HTTP request can be tied to this exact push.
     */
    public static byte[] build(List<ProbeKey> keys, boolean silent, PackProtection protection, String nonce) {
        Map<String, String> lang = new LinkedHashMap<>();
        lang.put(CANARY_KEY, CANARY_VALUE);
        for (ProbeKey key : keys) {
            if (key.type() == KeyType.TRANSLATE && !lang.containsKey(key.id())) {
                lang.put(key.id(), ShimStrings.valueFor(key));
            }
        }
        if (silent) {
            for (String toastKey : ToastSilencer.TOAST_KEYS) {
                lang.putIfAbsent(toastKey, "");
            }
        }
        String langJson = toJson(lang);
        // 1.21.9+ reads min_format/max_format; older clients read pack_format/supported_formats. Both are
        // present so one pack is accepted by 1.21 through 26.x without an "incompatible" screen.
        String meta = "{\"pack\":{\"pack_format\":64,\"supported_formats\":{\"min_inclusive\":1,"
                + "\"max_inclusive\":999},\"min_format\":[1,0],\"max_format\":[999,0],\"description\":\"\"}}";

        List<ObfuscatedZipWriter.Entry> entries = new java.util.ArrayList<>();
        entries.add(new ObfuscatedZipWriter.Entry("pack.mcmeta", meta.getBytes(StandardCharsets.UTF_8)));
        for (String language : ToastSilencer.LANGUAGES) {
            entries.add(new ObfuscatedZipWriter.Entry("assets/minecraft/lang/" + language + ".json",
                    langJson.getBytes(StandardCharsets.UTF_8)));
        }
        if (silent) {
            try {
                entries.add(new ObfuscatedZipWriter.Entry(TOAST_TEXTURE, transparentToast()));
            } catch (IOException error) {
                throw new IllegalStateException("Could not build the probe pack", error);
            }
        }
        if (nonce != null && !nonce.isBlank()) {
            entries.add(new ObfuscatedZipWriter.Entry(NONCE_ENTRY,
                    nonce.getBytes(StandardCharsets.UTF_8)));
        }

        if (protection == PackProtection.OBFUSCATED) {
            return ObfuscatedZipWriter.write(entries, OBFUSCATION_SEED);
        }
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(256 * 1024);
            try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
                for (ObfuscatedZipWriter.Entry entry : entries) {
                    put(zip, entry.name(), entry.data());
                }
            }
            return buffer.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Could not build the probe pack", error);
        }
    }

    public static String sha1(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-1 is not available", error);
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(FIXED_TIME);
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    private static byte[] transparentToast() throws IOException {
        BufferedImage image = new BufferedImage(TOAST_WIDTH, TOAST_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static String toJson(Map<String, String> map) {
        StringBuilder builder = new StringBuilder(map.size() * 40);
        builder.append('{');
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) {
                builder.append(',');
            }
            first = false;
            builder.append('"').append(escape(entry.getKey())).append("\":\"")
                    .append(escape(entry.getValue())).append('"');
        }
        builder.append('}');
        return builder.toString();
    }

    private static String escape(String value) {
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (c < 0x20) {
                        builder.append(String.format("\\u%04x", (int) c));
                    } else {
                        builder.append(c);
                    }
                }
            }
        }
        return builder.toString();
    }
}