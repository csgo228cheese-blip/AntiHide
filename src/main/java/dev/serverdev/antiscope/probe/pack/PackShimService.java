package dev.serverdev.antiscope.probe.pack;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.configuration.client.WrapperConfigClientResourcePackStatus;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientResourcePackStatus;
import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.PackMode;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.session.ClientSession;
import dev.serverdev.antiscope.session.PackState;
import dev.serverdev.antiscope.session.SessionRegistry;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.Plugin;

import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Owns the probe pack lifecycle: builds it once for the current catalogue, serves it over the
 * local HTTP endpoint, pushes it as a required pack and tracks the status the client reports.
 *
 * <p>Only {@link PackState#LOADED} makes the shim classification meaningful: until the client says
 * SUCCESSFULLY_LOADED, its answers to shim keys are indistinguishable from a missing mod.</p>
 */
public final class PackShimService implements Listener, PacketListener {

    private final Plugin plugin;
    private final SessionRegistry sessions;
    private final AntiScopeConfig config;
    private byte[] packBytes;
    private String sha1;
    private boolean initialized;
    private PackHttpServer http;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Map<UUID, ServerWait> serverWaits = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> serverPackIds = new ConcurrentHashMap<>();
    private final UUID configuredServerPackId;

    private record Pending(UUID packId, UUID player, long deadlineTick, Consumer<PackState> callback,
                           String downloadToken) {
    }

    private record ServerWait(UUID player, long deadlineTick, Consumer<PackState> callback) {
    }

    public PackShimService(Plugin plugin, SessionRegistry sessions, AntiScopeConfig config) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.config = config;
        String raw = config.probes().pack().serverId();
        UUID parsed = null;
        if (raw != null && !raw.isBlank()) {
            try {
                parsed = UUID.fromString(raw.trim());
            } catch (RuntimeException ignored) {
                // ConfigLoader already warned; behave as if no id was configured.
            }
        }
        this.configuredServerPackId = parsed;
    }

    public boolean enabledAndUsable() {
        return config.probes().pack().mode() != dev.serverdev.antiscope.config.PackMode.OFF;
    }

    /**
     * In {@link PackMode#SERVER} the pack is pushed by {@code server.properties}. This waits for
     * the client's status reports (possibly already received before PlayerJoinEvent) and calls
     * {@code onResult} once the state is final, or marks it BYPASSED after the wait timeout.
     * Returns false in every other mode.
     */
    public boolean awaitServerPack(Player player, ClientSession session, long nowTick,
                                   Consumer<PackState> onResult) {
        if (config.probes().pack().mode() != PackMode.SERVER) {
            return false;
        }
        PackState state = session.packState();
        if (state == PackState.LOADED || state == PackState.BYPASSED || state == PackState.FAILED) {
            onResult.accept(state);
            return true;
        }
        UUID uuid = player.getUniqueId();
        if (serverWaits.containsKey(uuid)) {
            return true;
        }
        session.setPackState(PackState.WAITING);
        serverWaits.put(uuid, new ServerWait(uuid, nowTick + config.probes().pack().waitTimeoutTicks(), onResult));
        if (config.debug().logProbePayloads()) {
            plugin.getLogger().info("Waiting for server probe pack status of " + player.getName()
                    + " (wait-timeout-ticks=" + config.probes().pack().waitTimeoutTicks() + ")");
        }
        return true;
    }

    /** Serves and pushes the pack to the player. Returns false when the pack service is not usable. */
    public synchronized boolean push(Player player, ClientSession session, List<ProbeKey> keys, long nowTick,
                                     Consumer<PackState> onResult) {
        if (!enabledAndUsable()) {
            return false;
        }
        PackMode mode = config.probes().pack().mode();
        if (mode != PackMode.JOIN && mode != PackMode.MANUAL) {
            return false;
        }
        String url;
        byte[] pushBytes;
        String pushSha1;
        String downloadToken = null;
        try {
            ensurePack(keys);
            if (staticUrl()) {
                pushBytes = packBytes;
                pushSha1 = sha1;
                url = config.probes().pack().publicUrl();
            } else {
                String playerHost = null;
                java.net.InetSocketAddress virtualHost = player.getVirtualHost();
                if (virtualHost != null) {
                    playerHost = virtualHost.getHostString();
                }
                // A fresh nonce changes the SHA-1 as well as the URL, so the client cannot answer
                // from its resource-pack cache and the HTTP request proves this exact push loaded.
                pushBytes = PackBuilder.build(keys, config.probes().pack().silent(),
                        config.probes().pack().protection(), UUID.randomUUID().toString());
                pushSha1 = PackBuilder.sha1(pushBytes);
                PackHttpServer.ServedPack served = http.servePack(pushBytes, playerHost);
                url = served.url();
                downloadToken = served.token();
            }
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Pack shim could not start: " + error.getMessage());
            return false;
        }
        UUID packId = UUID.randomUUID();
        Pending previous = pending.put(player.getUniqueId(), new Pending(packId, player.getUniqueId(),
                nowTick + config.probes().pack().waitTimeoutTicks(), onResult, downloadToken));
        if (previous != null && previous.downloadToken() != null && http != null) {
            http.release(previous.downloadToken());
        }
        session.setPackState(PackState.WAITING);
        session.setPackDownloadMissing(false);
        // addResourcePack keeps a server resource-pack slot (if any) intact;
        // setResourcePack would replace it.
        player.addResourcePack(packId, url, HexFormat.of().parseHex(pushSha1), (String) null,
                config.probes().pack().required());
        if (config.debug().logProbePayloads()) {
            plugin.getLogger().info("Probe pack pushed to " + player.getName() + ": " + url
                    + " (sha1 " + pushSha1 + ")");
        }
        return true;
    }

    /** True when {@code public-url} points straight at a static pack zip instead of a base URL. */
    public static boolean isStaticPackUrl(String publicUrl) {
        return publicUrl != null && publicUrl.trim().toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    private boolean staticUrl() {
        return isStaticPackUrl(config.probes().pack().publicUrl());
    }

    private void ensurePack(List<ProbeKey> keys) {
        if (initialized) {
            return;
        }
        initialized = true;
        if (staticUrl()) {
            packBytes = PackBuilder.build(keys, config.probes().pack().silent(),
                    config.probes().pack().protection());
            sha1 = PackBuilder.sha1(packBytes);
            http = null;
            plugin.getLogger().info("Probe pack ready: " + packBytes.length + " bytes, sha1 " + sha1
                    + ", static-url " + config.probes().pack().publicUrl());
            return;
        }
        http = new PackHttpServer(config.probes().pack().bind(), config.probes().pack().port(),
                config.probes().pack().publicUrl());
        plugin.getLogger().info("Probe pack endpoint ready: fresh URL and SHA-1 per push, bound on "
                + config.probes().pack().bind() + ":" + http.boundPort()
                + (config.probes().pack().publicUrl().isEmpty()
                        ? " (URL uses the player's server hostname)" : " (public-url "
                        + config.probes().pack().publicUrl() + ")"));
        if (config.probes().pack().publicUrl().isEmpty() && config.probes().pack().port() == 0) {
            plugin.getLogger().warning("Probe pack uses a random local port because"
                    + " probes.pack.public-url is empty and probes.pack.port is 0; set public-url or"
                    + " a fixed port exposed to players (server.properties resource-pack is not used)");
        }
    }

    private static PackStatus toStatus(PlayerResourcePackStatusEvent.Status status) {
        return switch (status) {
            case ACCEPTED -> PackStatus.ACCEPTED;
            case DOWNLOADED -> PackStatus.DOWNLOADED;
            case SUCCESSFULLY_LOADED -> PackStatus.SUCCESSFULLY_LOADED;
            case DECLINED -> PackStatus.DECLINED;
            case FAILED_DOWNLOAD -> PackStatus.FAILED_DOWNLOAD;
            case INVALID_URL -> PackStatus.INVALID_URL;
            case FAILED_RELOAD -> PackStatus.FAILED_RELOAD;
            case DISCARDED -> PackStatus.DISCARDED;
        };
    }

    /**
     * Server-delivered packs are acknowledged during the configuration phase on 26.x, before
     * PlayerJoinEvent; Paper's PlayerResourcePackStatusEvent is not delivered for those. Read the
     * client packets directly in both configuration and play states.
     */
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (config.probes().pack().mode() != PackMode.SERVER || event.getUser() == null) {
            return;
        }
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) {
            return;
        }
        UUID packId;
        PackStatus status;
        if (event.getPacketType() == PacketType.Configuration.Client.RESOURCE_PACK_STATUS) {
            WrapperConfigClientResourcePackStatus packet = new WrapperConfigClientResourcePackStatus(event);
            packId = packet.getPackId();
            status = PackStatus.valueOf(packet.getResult().name());
        } else if (event.getPacketType() == PacketType.Play.Client.RESOURCE_PACK_STATUS) {
            WrapperPlayClientResourcePackStatus packet = new WrapperPlayClientResourcePackStatus(event);
            packId = packet.getPackId();
            status = PackStatus.valueOf(packet.getResult().name());
        } else {
            return;
        }
        String name = event.getUser().getProfile() == null ? "?" : event.getUser().getProfile().getName();
        handleServerStatus(uuid, name, packId, status);
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        if (config.probes().pack().mode() == PackMode.SERVER) {
            // Handled by onPacketReceive (configuration-phase statuses never reach Bukkit events).
            return;
        }
        UUID uuid = event.getPlayer().getUniqueId();
        Pending current = pending.get(uuid);
        if (current == null || !current.packId().equals(event.getID())) {
            return;
        }
        PackStatus status = toStatus(event.getStatus());
        ClientSession session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        PackState next = PackShimState.next(session.packState(), status);
        if (status == PackStatus.SUCCESSFULLY_LOADED && next == PackState.LOADED
                && current.downloadToken() != null && http != null
                && config.probes().pack().verifyDownload()
                && !http.wasFetched(current.downloadToken())) {
            session.setPackDownloadMissing(true);
            plugin.getLogger().warning("Probe pack reported SUCCESSFULLY_LOADED for "
                    + event.getPlayer().getName() + " without an HTTP request to "
                    + current.downloadToken() + " (spoofed pack status)");
        }

        session.setPackState(next);
        if (next == PackState.BYPASSED || next == PackState.FAILED) {
            plugin.getLogger().warning("Probe pack " + status + " for " + event.getPlayer().getName()
                    + " (pack " + current.packId() + "); check probes.pack.public-url / port"
                    + " reachability and probes.pack.protection");
        }
        if (next != PackState.WAITING) {
            pending.remove(uuid, current);
            if (current.downloadToken() != null && http != null) {
                http.release(current.downloadToken());
            }
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                removePack(uuid, current.packId());
                current.callback().accept(next);
            });
        }
    }

    private void handleServerStatus(UUID uuid, String playerName, UUID id, PackStatus status) {
        if (uuid == null || id == null || status == null) {
            return;
        }
        if (configuredServerPackId != null) {
            if (!configuredServerPackId.equals(id)) {
                return;
            }
        } else {
            UUID previous = serverPackIds.putIfAbsent(uuid, id);
            if (previous != null && !previous.equals(id)) {
                return;
            }
        }
        ClientSession session = sessions.get(uuid);
        if (session == null) {
            // The server pack is delivered during the configuration phase on 26.x, before
            // PlayerJoinEvent; keep a pre-join session so the loaded state survives the join.
            session = sessions.getOrCreate(uuid, playerName, 0);
        }
        PackState next = PackShimState.next(session.packState(), status);
        session.setPackState(next);
        if (config.debug().logProbePayloads()) {
            plugin.getLogger().info("Server probe pack " + status + " for " + playerName
                    + " (pack " + id + ") -> " + next);
        }
        if (next == PackState.BYPASSED || next == PackState.FAILED) {
            plugin.getLogger().warning("Server probe pack " + status + " for " + playerName
                    + " (pack " + id + "); required resource pack was not loaded");
        }
        if (next != PackState.WAITING) {
            ServerWait wait = serverWaits.remove(uuid);
            if (wait != null) {
                plugin.getServer().getScheduler().runTask(plugin, () -> wait.callback().accept(next));
            }
        }
    }

    /** Marks pending pushes and server-pack waits whose timeout elapsed as bypassed. */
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
            if (current.downloadToken() != null && http != null) {
                http.release(current.downloadToken());
            }
            plugin.getLogger().warning("Probe pack push timed out for " + entry.getKey()
                    + " (pack " + current.packId() + "); the client did not answer in "
                    + config.probes().pack().waitTimeoutTicks() + " ticks (prompt declined/unanswered"
                    + " or URL unreachable)");
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                removePack(current.player(), current.packId());
                current.callback().accept(PackState.BYPASSED);
            });
        }
        for (Map.Entry<UUID, ServerWait> entry : serverWaits.entrySet()) {
            ServerWait wait = entry.getValue();
            if (nowTick <= wait.deadlineTick()) {
                continue;
            }
            if (!serverWaits.remove(entry.getKey(), wait)) {
                continue;
            }
            ClientSession session = sessions.get(wait.player());
            if (session != null) {
                session.setPackState(PackState.BYPASSED);
            }
            plugin.getLogger().warning("Server probe pack status timed out for " + entry.getKey()
                    + " after " + config.probes().pack().waitTimeoutTicks() + " ticks"
                    + " (server.properties resource-pack not loaded or status not reported)");
            wait.callback().accept(PackState.BYPASSED);
        }
    }

    private void removePack(UUID player, UUID packId) {
        if (config.probes().pack().keepAfterProbe()) {
            return;
        }
        Player online = plugin.getServer().getPlayer(player);
        if (online != null) {
            online.removeResourcePack(packId);
        }
    }

    public void forget(UUID player) {
        Pending removed = pending.remove(player);
        if (removed != null && removed.downloadToken() != null && http != null) {
            http.release(removed.downloadToken());
        }
        serverWaits.remove(player);
        serverPackIds.remove(player);
    }

    public synchronized void stop() {
        if (http != null) {
            http.stop();
            http = null;
        }
        packBytes = null;
        sha1 = null;
        initialized = false;
        pending.clear();
        serverWaits.clear();
        serverPackIds.clear();
    }
}