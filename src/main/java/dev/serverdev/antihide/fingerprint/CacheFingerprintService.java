package dev.serverdev.antihide.fingerprint;

import dev.serverdev.antihide.config.AntiHideConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Runs the TrackPack cache probe: the client is asked for fixed packs with a dead URL. A pack it
 * already has in its shared downloads cache answers {@code DISCARDED} (bit 1); a missing one fails
 * to download (bit 0). The bits form the device id. A new device (mask 0) is enrolled by sending
 * real URLs for half of the packs once, so the next join has a non-zero mask.
 *
 * <p>Only active when {@code fingerprint.cache.enabled} and the privacy acknowledgement are set;
 * the configuration loader enforces both.</p>
 */
public final class CacheFingerprintService implements Listener {

    private static final String BAD_URL = "http://127.0.0.1:0/";

    private final Plugin plugin;
    private final AntiHideConfig config;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public CacheFingerprintService(Plugin plugin, AntiHideConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    private static final class Session {
        final List<AntiHideConfig.CachePackConfig> packs;
        final Map<UUID, Boolean> hits = new ConcurrentHashMap<>();
        final Consumer<String> onDevice;
        final long deadlineTick;
        final Set<UUID> enrollPending = ConcurrentHashMap.newKeySet();
        volatile boolean enrolling;

        Session(List<AntiHideConfig.CachePackConfig> packs, Consumer<String> onDevice, long deadlineTick) {
            this.packs = packs;
            this.onDevice = onDevice;
            this.deadlineTick = deadlineTick;
        }
    }

    public boolean enabled() {
        return config.fingerprint().cache().enabled() && !config.fingerprint().cache().packs().isEmpty();
    }

    /** Starts the cache probe. Returns false when the module is disabled or the player is busy. */
    public boolean probe(Player player, long nowTick, Consumer<String> onDevice) {
        if (!enabled() || player == null) {
            return false;
        }
        if (sessions.containsKey(player.getUniqueId())) {
            return false;
        }
        List<AntiHideConfig.CachePackConfig> packs = config.fingerprint().cache().packs();
        Session session = new Session(packs, onDevice,
                nowTick + config.fingerprint().cache().timeoutTicks());
        sessions.put(player.getUniqueId(), session);
        for (AntiHideConfig.CachePackConfig pack : packs) {
            sendPack(player, pack.id(), BAD_URL, pack.sha1(), true);
        }
        return true;
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Session session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        UUID packId = event.getID();
        if (session.enrolling) {
            if (event.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED
                    || event.getStatus() == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
                    || event.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED
                    || event.getStatus() == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD) {
                if (session.enrollPending.remove(packId)) {
                    event.getPlayer().removeResourcePack(packId);
                }
                if (session.enrollPending.isEmpty()) {
                    sessions.remove(uuid, session);
                    session.onDevice.accept(null);
                }
            }
            return;
        }
        if (session.packs.stream().noneMatch(pack -> pack.id().equals(packId))) {
            return;
        }
        switch (event.getStatus()) {
            case DISCARDED -> {
                session.hits.put(packId, true);
                event.getPlayer().removeResourcePack(packId);
            }
            case FAILED_DOWNLOAD, INVALID_URL, DECLINED -> {
                session.hits.put(packId, false);
                event.getPlayer().removeResourcePack(packId);
            }
            default -> {
                return;
            }
        }
        if (session.hits.size() == session.packs.size()) {
            finish(event.getPlayer(), session);
        }
    }

    /** Called every tick: an unanswered probe is dropped (no device id this join). */
    public void tick(long nowTick) {
        for (Map.Entry<UUID, Session> entry : sessions.entrySet()) {
            Session session = entry.getValue();
            if (nowTick > session.deadlineTick && sessions.remove(entry.getKey(), session)) {
                session.onDevice.accept(null);
            }
        }
    }

    private void finish(Player player, Session session) {
        List<CacheFingerprint.Pack> maskPacks = session.packs.stream()
                .map(pack -> new CacheFingerprint.Pack(pack.id(), pack.sha1(), pack.url()))
                .toList();
        long mask = CacheFingerprint.mask(maskPacks, session.hits);
        if (mask != 0L) {
            String device = CacheFingerprint.fingerprint(mask, session.packs.size());
            if (sessions.remove(player.getUniqueId(), session)) {
                session.onDevice.accept(device);
            }
            return;
        }
        if (config.fingerprint().cache().enroll()) {
            List<AntiHideConfig.CachePackConfig> subset = enrollSubset(session.packs, player.getUniqueId());
            if (!subset.isEmpty()) {
                session.enrolling = true;
                for (AntiHideConfig.CachePackConfig pack : subset) {
                    session.enrollPending.add(pack.id());
                    sendPack(player, pack.id(), pack.url(), pack.sha1(), true);
                }
                return;
            }
        }
        if (sessions.remove(player.getUniqueId(), session)) {
            session.onDevice.accept(null);
        }
    }

    /** Deterministic per-account subset: half of the packs (at least one). */
    static List<AntiHideConfig.CachePackConfig> enrollSubset(List<AntiHideConfig.CachePackConfig> packs,
                                                              UUID account) {
        int count = Math.max(1, packs.size() / 2);
        List<AntiHideConfig.CachePackConfig> ordered = new ArrayList<>(packs);
        long seed = account.getLeastSignificantBits() ^ account.getMostSignificantBits();
        java.util.Random random = new java.util.Random(seed);
        java.util.Collections.shuffle(ordered, random);
        return new ArrayList<>(ordered.subList(0, Math.min(count, ordered.size())));
    }

    public void forget(UUID uuid) {
        sessions.remove(uuid);
    }

    public void clear() {
        sessions.clear();
    }

    private static void sendPack(Player player, UUID id, String url, String sha1, boolean required) {
        byte[] hash;
        try {
            hash = HexFormat.of().parseHex(sha1.trim());
        } catch (IllegalArgumentException error) {
            hash = new byte[0];
        }
        player.setResourcePack(id, url, hash, (net.kyori.adventure.text.Component) null, required);
    }
}