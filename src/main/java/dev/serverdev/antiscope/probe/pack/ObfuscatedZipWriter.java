package dev.serverdev.antiscope.probe.pack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Writes a ZIP archive that the Minecraft client reads through the central directory but common
 * unpackers reject.
 *
 * <p>This is extraction protection in the spirit of PackSquash's {@code disregard} conformance
 * level: it is not encryption. Every entry is deflated, local file headers carry no name, sizes or
 * checksum, central directory checksums are XORed, uncompressed sizes are bogus, disk numbers are
 * invalid and the archive is prefixed with a fake signature. The client only needs the central
 * directory names, compression methods, compressed sizes and offsets, which stay exact.</p>
 *
 * <p>The layout is deterministic for a given seed and input, so the same catalogue produces the
 * same bytes and the same SHA-1 across restarts.</p>
 */
final class ObfuscatedZipWriter {

    private static final int LOCAL_SIG = 0x04034b50;
    private static final int CENTRAL_SIG = 0x02014b50;
    private static final int END_SIG = 0x06054b50;
    private static final int FIXED_DOS_TIME = 0;

    record Entry(String name, byte[] data) {
    }

    private ObfuscatedZipWriter() {
    }

    static byte[] write(List<Entry> entries, long seed) {
        int crcKey = (int) (seed ^ (seed >>> 32)) | 1;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
            // Fake signature prefix: naive readers start parsing a header that is not there.
            out.write(new byte[]{'P', 'K', 0x05, 0x06});

            int[] offsets = new int[entries.size()];
            int[] compressedSizes = new int[entries.size()];
            int[] uncompressedSizes = new int[entries.size()];
            int[] crcs = new int[entries.size()];
            byte[][] compressed = new byte[entries.size()][];
            Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
            try {
                for (int i = 0; i < entries.size(); i++) {
                    Entry entry = entries.get(i);
                    byte[] name = entry.name().getBytes(StandardCharsets.UTF_8);
                    CRC32 crc = new CRC32();
                    crc.update(entry.data());
                    crcs[i] = (int) crc.getValue();
                    uncompressedSizes[i] = entry.data().length;

                    deflater.reset();
                    deflater.setInput(entry.data());
                    deflater.finish();
                    ByteArrayOutputStream packed = new ByteArrayOutputStream(Math.max(64, entry.data().length / 2));
                    byte[] buffer = new byte[8192];
                    while (!deflater.finished()) {
                        int n = deflater.deflate(buffer);
                        packed.write(buffer, 0, n);
                    }
                    compressed[i] = packed.toByteArray();
                    compressedSizes[i] = compressed[i].length;

                    offsets[i] = out.size();
                    // Local file header: deliberately empty name, zero sizes/checksum, version 0 and
                    // STORED method, while the real data is deflated.
                    writeInt(out, LOCAL_SIG);
                    writeShort(out, 0);
                    writeShort(out, 0);
                    writeShort(out, 0);
                    writeInt(out, FIXED_DOS_TIME);
                    writeInt(out, 0);
                    writeInt(out, 0);
                    writeInt(out, 0);
                    writeShort(out, 0);
                    writeShort(out, 0);
                    out.write(compressed[i]);
                }
            } finally {
                deflater.end();
            }

            int centralStart = out.size();
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                byte[] name = entry.name().getBytes(StandardCharsets.UTF_8);
                writeInt(out, CENTRAL_SIG);
                writeShort(out, 0xFFFF);
                writeShort(out, 20);
                writeShort(out, 0);
                writeShort(out, 8);
                writeInt(out, FIXED_DOS_TIME);
                writeInt(out, crcs[i] ^ crcKey);
                writeInt(out, compressedSizes[i]);
                writeInt(out, uncompressedSizes[i]);
                writeShort(out, name.length);
                writeShort(out, 0);
                writeShort(out, 0);
                writeShort(out, 0xFFFE);
                writeShort(out, 0);
                writeInt(out, 0);
                writeInt(out, offsets[i]);
                out.write(name);
            }
            int centralSize = out.size() - centralStart;

            writeInt(out, END_SIG);
            writeShort(out, 0xFFFF);
            writeShort(out, 0xFFFF);
            writeShort(out, entries.size());
            writeShort(out, entries.size());
            writeInt(out, centralSize);
            writeInt(out, centralStart);
            writeShort(out, 0);
            return out.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Could not write the protected pack", error);
        }
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }
}