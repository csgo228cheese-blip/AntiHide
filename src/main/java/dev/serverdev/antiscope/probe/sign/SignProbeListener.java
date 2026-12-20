package dev.serverdev.antiscope.probe.sign;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientUpdateSign;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Catches {@code Update Sign} replies, matches them against the batch in flight and cancels the
 * packet so the phantom sign never reaches the world. The callback runs on the main thread.
 */
public final class SignProbeListener implements PacketListener {

    private final Plugin plugin;
    private final SignProbeService service;
    private final BiConsumer<Player, Reply> onReply;

    public record Reply(SignBatch batch, String[] lines) {
    }

    public SignProbeListener(Plugin plugin, SignProbeService service, BiConsumer<Player, Reply> onReply) {
        this.plugin = plugin;
        this.service = service;
        this.onReply = onReply;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.UPDATE_SIGN) {
            return;
        }
        WrapperPlayClientUpdateSign packet = new WrapperPlayClientUpdateSign(event);
        UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
        if (uuid == null) {
            return;
        }
        String[] lines = packet.getTextLines();
        SignBatch batch = service.acceptReply(uuid, packet.getBlockPosition(), lines);
        if (batch == null) {
            return;
        }
        event.setCancelled(true);
        Player player = plugin.getServer().getPlayer(uuid);
        if (player == null) {
            return;
        }
        Reply reply = new Reply(batch, lines == null ? new String[0] : lines.clone());
        plugin.getServer().getScheduler().runTask(plugin, () -> onReply.accept(player, reply));
    }
}