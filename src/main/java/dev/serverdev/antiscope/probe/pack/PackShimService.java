package dev.serverdev.antiscope.probe.pack;

import dev.serverdev.antiscope.config.AntiScopeConfig;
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
public final class PackShimService implements Listener {

    private final Plugin plugin;
    private final SessionRegistry sessions;
    private final AntiScopeConfig config;
    private byte[] packBytes;
    private String sha1;
    private PackHttpServer http;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    private record Pending(UUID packId, UUID player, long deadlineTick, Consumer<PackState> callback) {
    }

    public PackShimService(Plugin plugin, SessionRegistry sessions, AntiScopeConfig config) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.config = config;
    }

    public boolean enabledAndUsable() {
        return config.probes().pack().mode() != dev.serverdev.antiscope.config.PackMode.OFF;
    }

    /** Serves and pushes the pack to the player. Returns false when the pack service is not usable. */
    public synchronized boolean push(Player player, ClientSession session, List<ProbeKey> keys, long nowTick,
                                     Consumer<PackState> onResult) {
        if (!enabledAndUsable()) {
            return false;
        }
        String url;
        try {
            ensurePack(keys);
            if (staticUrl()) {
                url = config.probes().pack().publicUrl();
            } else {
                String playerHost = null;
                java.net.InetSocketAddress virtualHost = player.getVirtualHost();
                if (virtualHost != null) {
                    playerHost = virtualHost.getHostString();
                }
                url = http.serve(packBytes, playerHost);
            }
        } catch (RuntimeException error) {
            plugin.getLogger().warning("Pack shim could not start: " + error.getMessage());
            return false;
        }
        UUID packId = UUID.randomUUID();
        pending.put(player.getUniqueId(), new Pending(packId, player.getUniqueId(),
                nowTick + config.probes().pack().waitTimeoutTicks(), onResult));
        session.setPackState(PackState.WAITING);
        // addResourcePack keeps a server resource-pack slot (if any) intact;
        // setResourcePack would replace it.
        player.addResourcePack(packId, url, HexFormat.of().parseHex(sha1), (String) null,
                config.probes().pack().required());
        if (config.debug().logProbePayloads()) {
            plugin.getLogger().info("Probe pack pushed to " + player.getName() + ": " + url);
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
        if (packBytes == null) {
            packBytes = PackBuilder.build(keys, config.probes().pack().silent(),
                    config.probes().pack().protection());
            sha1 = PackBuilder.sha1(packBytes);
            if (staticUrl()) {
                http = null;
                plugin.getLogger().info("Probe pack ready: " + packBytes.length + " bytes, sha1 " + sha1
                        + ", static-url " + config.probes().pack().publicUrl());
            } else {
                http = new PackHttpServer(config.probes().pack().bind(), config.probes().pack().port(),
                        config.probes().pack().publicUrl());
                plugin.getLogger().info("Probe pack ready: " + packBytes.length + " bytes, sha1 " + sha1
                        + ", bound on " + config.probes().pack().bind() + ":" + http.boundPort()
                        + (config.probes().pack().publicUrl().isEmpty()
                                ? " (URL uses the player's server hostname)" : " (public-url "
                                + config.probes().pack().publicUrl() + ")"));
                if (config.probes().pack().publicUrl().isEmpty() && config.probes().pack().port() == 0) {
                    plugin.getLogger().warning("Probe pack uses a random local port because"
                            + " probes.pack.public-url is empty and probes.pack.port is 0; set public-url or"
                            + " a fixed port exposed to players (server.properties resource-pack is not used)");
                }
            }
        }
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Pending current = pending.get(uuid);
        if (current == null || !current.packId().equals(event.getID())) {
            return;
        }
        PackStatus status = switch (event.getStatus()) {
            case ACCEPTED -> PackStatus.ACCEPTED;
            case DOWNLOADED -> PackStatus.DOWNLOADED;
            case SUCCESSFULLY_LOADED -> PackStatus.SUCCESSFULLY_LOADED;
            case DECLINED -> PackStatus.DECLINED;
            case FAILED_DOWNLOAD -> PackStatus.FAILED_DOWNLOAD;
            case INVALID_URL -> PackStatus.INVALID_URL;
            case FAILED_RELOAD -> PackStatus.FAILED_RELOAD;
            case DISCARDED -> PackStatus.DISCARDED;
        };
        ClientSession session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        PackState next = PackShimState.next(session.packState(), status);

        session.setPackState(next);
        if (next == PackState.BYPASSED || next == PackState.FAILED) {
            plugin.getLogger().warning("Probe pack " + status + " for " + event.getPlayer().getName()
                    + " (pack " + current.packId() + "); check probes.pack.public-url / port"
                    + " reachability and probes.pack.protection");
        }
        if (next != PackState.WAITING) {
            pending.remove(uuid, current);
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                removePack(uuid, current.packId());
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
            plugin.getLogger().warning("Probe pack push timed out for " + entry.getKey()
                    + " (pack " + current.packId() + "); the client did not answer in "
                    + config.probes().pack().waitTimeoutTicks() + " ticks (prompt declined/unanswered"
                    + " or URL unreachable)");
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
        if (online != null) {
            online.removeResourcePack(packId);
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
}