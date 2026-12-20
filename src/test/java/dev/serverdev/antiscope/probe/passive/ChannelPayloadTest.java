package dev.serverdev.antiscope.probe.passive;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChannelPayloadTest {

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void parsesNulSeparatedChannels() {
        List<String> channels = ChannelPayload.parseRegister(
                bytes("fabric:registry\u0000c:test\u0000voicechat:main\u0000"));

        assertEquals(List.of("fabric:registry", "c:test", "voicechat:main"), channels);
    }

    @Test
    void ignoresEmptyEntriesAndDuplicates() {
        List<String> channels = ChannelPayload.parseRegister(
                bytes("\u0000fabric:registry\u0000\u0000fabric:registry\u0000"));

        assertEquals(List.of("fabric:registry"), channels);
    }

    @Test
    void emptyPayloadYieldsNothing() {
        assertTrue(ChannelPayload.parseRegister(new byte[0]).isEmpty());
        assertTrue(ChannelPayload.parseRegister(null).isEmpty());
    }

    @Test
    void handlesUtf8Names() {
        List<String> channels = ChannelPayload.parseRegister(bytes("test:канал\u0000other:x"));
        assertEquals(List.of("test:канал", "other:x"), channels);
    }
}