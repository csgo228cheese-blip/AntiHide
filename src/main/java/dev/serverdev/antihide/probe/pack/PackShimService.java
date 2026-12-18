package dev.serverdev.antihide.probe.pack;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientResourcePackStatus;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientResourcePackStatus;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResourcePackRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerResourcePackSend;
import dev.serverdev.antihide.config.AntiHideConfig;
import dev.serverdev.antihide.keys.ProbeKey;
import dev.serverdev.antihide.session.ClientSession;
import dev.serverdev.antihide.session.PackState;
import dev.serverdev.antihide.session.SessionRegistry;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Owns the probe pack lifecycle: builds it once for the current catalogue, serves it over the
 * local HTTP endpoint, pushes it as a required pack and tracks the status the client reports.
 *
 * <p>Only {@link PackState#LOADED} enables the pack-shim classification: until the client says
 * SUCCESSFULLY_LOADED, its answers to shim keys are meaningless.</p>
 */
public final class PackShimService implements PacketListener {

    private final Plugin plugin;
    private final SessionRegistry sessions;
    private final AntiHideConfig config;
    private byte[] packBytes;
    private String sha1;
    private PackHttpServer http;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    private record Pending(UUID packId, UUID player, long deadlineTick, Consumer<PackState> callback) {
    }

    public PackShimService(Plugin plugin, SessionRegistry sessions, AntiHideConfig config) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.config = config;
    }

    public boolean enabledAndUsable() {
        return config.probes().pack().mode() != dev.serverdev.antihide.config.PackMode.OFF;
    }

    /** Serves and pushes the pack to the player. Returns false when the pack service is not usable. */
    public synchronized boolean push(Player player, ClientSession session, List<ProbeKey> keys, long nowTick,
                                     Consumer<PackState> onResult) {
        if (!enabledAndUsable()) {
            return false;
        }
        try {
            ensurePack(keys);
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Pack shim could not start: " + error.getMessage());
            return false;
        }
        User user = user(player);
        if (user == null) {
            return false;
        }
        UUID packId = UUID.randomUUID();
        String url = http.serve(packBytes);
        pending.put(player.getUniqueId(), new Pending(packId, player.getUniqueId(),
                nowTick + config.probes().pack().waitTimeoutTicks(), onResult));
        session.setPackState(PackState.WAITING);
        user.sendPacket(new WrapperPlayServerResourcePackSend(packId, url, sha1,
                config.probes().pack().required(), null));
        return true;
    }

    private void ensurePack(List<ProbeKey> keys) {
        if (packBytes == null) {
            packBytes = PackBuilder.build(keys, config.probes().pack().silent());
            sha1 = PackBuilder.sha1(packBytes);
            http = new PackHttpServer(config.probes().pack().bind(), config.probes().pack().port(),
                    config.probes().pack().publicUrl());
            plugin.getLogger().info("Probe pack ready: " + packBytes.length + " bytes, sha1 " + sha1
                    + ", served on port " + http.boundPort());
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        UUID uuid = event.getUser() == null ? null : event.getUser().getUUID();
        if (uuid == null) {
            return;
        }
        PackStatus status;
        if (event.getPacketType() == PacketType.Play.Client.RESOURCE_PACK_STATUS) {
            WrapperPlayClientResourcePackStatus packet = new WrapperPlayClientResourcePackStatus(event);
            status = PackStatus.from(packet.getResult());
        } else if (event.getPacketType() == PacketType.Configuration.Client.RESOURCE_PACK_STATUS) {
            WrapperConfigClientResourcePackStatus packet = new WrapperConfigClientResourcePackStatus(event);
            status = PackStatus.from(switch (packet.getResult()) {
                case ACCEPTED -> WrapperPlayClientResourcePackStatus.Result.ACCEPTED;
                case DECLINED -> WrapperPlayClientResourcePackStatus.Result.DECLINED;
                case FAILED_DOWNLOAD -> WrapperPlayClientResourcePackStatus.Result.FAILED_DOWNLOAD;
                case SUCCESSFULLY_LOADED -> WrapperPlayClientResourcePackStatus.Result.SUCCESSFULLY_LOADED;
                case DOWNLOADED -> WrapperPlayClientResourcePackStatus.Result.DOWNLOADED;
                case INVALID_URL -> WrapperPlayClientResourcePackStatus.Result.INVALID_URL;
                case FAILED_RELOAD -> WrapperPlayClientResourcePackStatus.Result.FAILED_RELOAD;
                case DISCARDED -> WrapperPlayClientResourcePackStatus.Result.DISCARDED;
            });
        } else {
            return;
        }
        Pending current = pending.get(uuid);
        if (current == null) {
            return;
        }
        ClientSession session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        PackState next = PackShimState.next(session.packState(), status);
        if (next == session.packState() && next == PackState.WAITING) {
            return;
        }
        session.setPackState(next);
        if (next != PackState.WAITING) {
            pending.remove(uuid, current);
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (current.packId() != null) {
                    removePack(uuid, current.packId());
                }
                current.callback().accept(next);
            });
        }
    }

    /** Marks pending pushes whose timeout elapsed as bypassed. Called every tick. */
    public void tick(long nowTick) {
        for (Map.Entry<UUID, Pending> entry : pending.entrySet()) {
            Pending current = entry.getValue();
            if (nowTick <= current.deadlineTick()) {
                continue;
            }
            if (!pending.remove(entry.getKey(), current)) {
                continue;
            }
            ClientSession session = sessions.get(current.player());
            if (session != null) {
                session.setPackState(PackState.BYPASSED);
            }
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                removePack(current.player(), current.packId());
                current.callback().accept(PackState.BYPASSED);
            });
        }
    }

    private void removePack(UUID player, UUID packId) {
        if (config.probes().pack().keepAfterProbe()) {
            return;
        }
        Player online = plugin.getServer().getPlayer(player);
        User user = online == null ? null : user(online);
        if (user != null) {
            user.sendPacket(new WrapperPlayServerResourcePackRemove(packId));
        }
    }

    public void forget(UUID player) {
        pending.remove(player);
    }

    public synchronized void stop() {
        if (http != null) {
            http.stop();
            http = null;
        }
        packBytes = null;
        pending.clear();
    }

    private static User user(Player player) {
        try {
            return PacketEvents.getAPI().getPlayerManager().getUser(player);
        } catch (Throwable error) {
            return null;
        }
    }
}