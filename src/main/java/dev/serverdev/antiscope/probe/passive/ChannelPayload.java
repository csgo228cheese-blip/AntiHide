package dev.serverdev.antiscope.probe.passive;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Parses the payload of the {@code minecraft:register} / {@code minecraft:unregister} custom
 * payload channels: channel names separated by NUL bytes. Since 1.20.5 these are ordinary plugin
 * messages on those channel names rather than dedicated packets.
 */
public final class ChannelPayload {

    private ChannelPayload() {
    }

    public static List<String> parseRegister(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return List.of();
        }
        String text = new String(payload, StandardCharsets.UTF_8);
        Set<String> channels = new LinkedHashSet<>();
        for (String part : text.split("\u0000")) {
            String channel = part.trim();
            if (!channel.isEmpty()) {
                channels.add(channel);
            }
        }
        return new ArrayList<>(channels);
    }
}