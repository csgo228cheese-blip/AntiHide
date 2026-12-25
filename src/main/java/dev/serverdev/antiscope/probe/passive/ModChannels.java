package dev.serverdev.antiscope.probe.passive;

import java.util.Set;

/**
 * Recognises client-to-server custom payloads of known mods and detects payloads sent in the
 * wrong direction.
 *
 * <p>Protocol facts taken from the upstream sources on 2026-12-25:</p>
 * <ul>
 *   <li>Simple Voice Chat 26.4 ({@code NetManager.init}, {@code RequestSecretPacket}): the client
 *   sends {@code voicechat:request_secret} with a single big-endian int compatibility version on
 *   every world join. {@code voicechat:secret}, {@code state}, {@code states},
 *   {@code remove_state}, {@code add_group}, {@code remove_group}, {@code joined_group},
 *   {@code add_category} and {@code remove_category} are registered server-to-client only; a
 *   legitimate client never sends them to the server (the class of bug fixed in SVC commit 18bd87e
 *   / CVE-less Velocity proxy OOM report).</li>
 *   <li>Emotecraft ({@code CommonData}, {@code EmotePacket}): {@code emotecraft:emote} and
 *   {@code emotecraft:stream} start with a big-endian int protocol version (8 on the current
 *   {@code dev} branch).</li>
 * </ul>
 *
 * <p>Only the channel name and the leading version int are inspected; no payload is stored or
 * forwarded. Unknown channels are ignored.</p>
 */
public final class ModChannels {

    public static final String VOICECHAT = "voicechat";
    public static final String EMOTECRAFT = "emotecraft";

    private static final Set<String> VOICECHAT_C2S = Set.of(
            "voicechat:request_secret",
            "voicechat:client_state",
            "voicechat:join_group",
            "voicechat:create_group",
            "voicechat:leave_group");

    /** Channels registered with toClient=true, toServer=false in SVC NetManager.init(). */
    private static final Set<String> VOICECHAT_S2C_ONLY = Set.of(
            "voicechat:secret",
            "voicechat:state",
            "voicechat:states",
            "voicechat:remove_state",
            "voicechat:add_group",
            "voicechat:remove_group",
            "voicechat:joined_group",
            "voicechat:add_category",
            "voicechat:remove_category");

    private static final Set<String> EMOTECRAFT_C2S = Set.of(
            "emotecraft:emote",
            "emotecraft:stream");

    private static final int MAX_EMOTECRAFT_PROTOCOL = 64;

    /** A known mod seen on a client payload; {@code version} is null when it could not be parsed. */
    public record PassiveMod(String mod, String label, String version, String channel) {
        public PassiveMod {
            mod = mod == null ? "" : mod;
            label = label == null ? "" : label;
            version = version == null || version.isBlank() ? null : version;
            channel = channel == null ? "" : channel;
        }
    }

    /** Result of inspecting one client-to-server plugin message. */
    public record Detection(PassiveMod mod, boolean directionViolation) {
        public String channel() {
            return mod.channel();
        }
    }

    private ModChannels() {
    }

    /**
     * Inspects one client-to-server plugin message.
     *
     * @return null for channels that are not a known mod signature
     */
    public static Detection analyze(String channel, byte[] data) {
        if (channel == null || channel.isEmpty()) {
            return null;
        }
        if (VOICECHAT_S2C_ONLY.contains(channel)) {
            return new Detection(new PassiveMod(VOICECHAT, "Simple Voice Chat", null, channel), true);
        }
        if (VOICECHAT_C2S.contains(channel)) {
            String version = "voicechat:request_secret".equals(channel) ? compatibilityVersion(data) : null;
            return new Detection(new PassiveMod(VOICECHAT, "Simple Voice Chat", version, channel), false);
        }
        if (EMOTECRAFT_C2S.contains(channel)) {
            return new Detection(new PassiveMod(EMOTECRAFT, "Emotecraft", protocolVersion(data), channel), false);
        }
        return null;
    }

    /** SVC RequestSecretPacket writes exactly one int; a differently sized payload is still SVC. */
    private static String compatibilityVersion(byte[] data) {
        if (data == null || data.length != Integer.BYTES) {
            return null;
        }
        int version = readInt(data);
        return version >= 0 ? "compat=" + version : null;
    }

    private static String protocolVersion(byte[] data) {
        if (data == null || data.length < Integer.BYTES) {
            return null;
        }
        int version = readInt(data);
        if (version <= 0 || version > MAX_EMOTECRAFT_PROTOCOL) {
            return null;
        }
        return "protocol=" + version;
    }

    private static int readInt(byte[] data) {
        return ((data[0] & 0xFF) << 24)
                | ((data[1] & 0xFF) << 16)
                | ((data[2] & 0xFF) << 8)
                | (data[3] & 0xFF);
    }
}
