package dev.serverdev.antiscope.probe.passive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModChannelsTest {

    private static byte[] intBytes(int value) {
        return new byte[]{
                (byte) (value >>> 24),
                (byte) (value >>> 16),
                (byte) (value >>> 8),
                (byte) value
        };
    }

    @Test
    void voicechatRequestSecretCarriesCompatibilityVersion() {
        ModChannels.Detection detection = ModChannels.analyze("voicechat:request_secret", intBytes(28));

        assertNotNull(detection);
        assertFalse(detection.directionViolation());
        assertEquals(ModChannels.VOICECHAT, detection.mod().mod());
        assertEquals("compat=28", detection.mod().version());
        assertEquals("voicechat:request_secret", detection.channel());
    }

    @Test
    void voicechatIsStillDetectedWithShortOrMissingPayload() {
        for (byte[] data : List.of(new byte[0], new byte[]{1, 2}, intBytes(28))) {
            ModChannels.Detection detection = ModChannels.analyze("voicechat:request_secret", data);
            assertNotNull(detection);
            assertEquals(ModChannels.VOICECHAT, detection.mod().mod());
            assertEquals(data.length == 4 ? "compat=28" : null, detection.mod().version());
        }
    }

    @Test
    void voicechatClientChannelsMarkTheMod() {
        for (String channel : List.of("voicechat:client_state", "voicechat:join_group",
                "voicechat:create_group", "voicechat:leave_group")) {
            ModChannels.Detection detection = ModChannels.analyze(channel, new byte[]{1, 0});

            assertNotNull(detection, channel);
            assertFalse(detection.directionViolation(), channel);
            assertEquals(ModChannels.VOICECHAT, detection.mod().mod(), channel);
            assertNull(detection.mod().version(), channel);
        }
    }

    @Test
    void voicechatServerOnlyChannelsAreDirectionViolations() {
        for (String channel : List.of("voicechat:secret", "voicechat:state", "voicechat:states",
                "voicechat:remove_state", "voicechat:add_group", "voicechat:remove_group",
                "voicechat:joined_group", "voicechat:add_category", "voicechat:remove_category")) {
            ModChannels.Detection detection = ModChannels.analyze(channel, new byte[16]);

            assertNotNull(detection, channel);
            assertTrue(detection.directionViolation(), channel);
            assertEquals(ModChannels.VOICECHAT, detection.mod().mod(), channel);
            assertEquals(channel, detection.channel(), channel);
        }
    }

    @Test
    void emotecraftPacketCarriesProtocolVersion() {
        byte[] payload = new byte[]{0, 0, 0, 8, 8, 0}; // version 8, CONFIG task, no sub-packets
        ModChannels.Detection detection = ModChannels.analyze("emotecraft:emote", payload);

        assertNotNull(detection);
        assertFalse(detection.directionViolation());
        assertEquals(ModChannels.EMOTECRAFT, detection.mod().mod());
        assertEquals("protocol=8", detection.mod().version());
    }

    @Test
    void emotecraftStreamMarksModAndInvalidVersionIsIgnored() {
        ModChannels.Detection stream = ModChannels.analyze("emotecraft:stream", new byte[]{0, 0, 0, 8, 1});
        assertNotNull(stream);
        assertEquals(ModChannels.EMOTECRAFT, stream.mod().mod());
        assertEquals("protocol=8", stream.mod().version());

        for (byte[] invalid : List.of(new byte[0], new byte[]{1, 2}, intBytes(0), intBytes(9999))) {
            ModChannels.Detection detection = ModChannels.analyze("emotecraft:emote", invalid);
            assertNotNull(detection);
            assertEquals(ModChannels.EMOTECRAFT, detection.mod().mod());
            assertNull(detection.mod().version());
        }
    }

    @Test
    void unknownAndVanillaChannelsAreIgnored() {
        assertNull(ModChannels.analyze("minecraft:brand", new byte[]{'v'}));
        assertNull(ModChannels.analyze("minecraft:register", new byte[0]));
        assertNull(ModChannels.analyze("fabric:registry/sync", new byte[2]));
        assertNull(ModChannels.analyze("", new byte[2]));
        assertNull(ModChannels.analyze(null, new byte[2]));
    }
}
