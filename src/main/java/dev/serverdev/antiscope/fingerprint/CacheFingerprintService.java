package dev.serverdev.antiscope.fingerprint;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Runs the TrackPack cache probe: the client is asked for fixed packs with a dead URL. A pack it
 * already has in its shared downloads cache answers {@code DISCARDED} (bit 1); a missing one fails
 * to download (bit 0). The bits form the device id. A new device (mask 0) is enrolled by sending
 * real URLs for half of the packs once, so the next join has a non-zero mask.
 *
 * <p>Packs are pushed one at a time: the 1.21.11 client answers the last push of a burst and drops
 * the earlier ones (observed live), so a batch of pushes never produced a complete status set.</p>
 *
 * <p>Only active when {@code fingerprint.cache.enabled} and the privacy acknowledgement are set;
 * the configuration loader enforces both.</p>
 */
public final class CacheFingerprintService implements Listener {

    private static final String BAD_URL = "http://127.0.0.1:0/";

    private final Plugin plugin;
    private final AntiScopeConfig config;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public CacheFingerprintService(Plugin plugin, AntiScopeConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    private static final class Session {
        final List<AntiScopeConfig.CachePackConfig> packs;
        final Map<UUID, Boolean> hits = new ConcurrentHashMap<>();
        final Consumer<String> onDevice;
        final long deadlineTick;
        final List<AntiScopeConfig.CachePackConfig> enrollPacks = new ArrayList<>();
        int index;
        int enrollIndex;
        volatile boolean enrolling;

        Session(List<AntiScopeConfig.CachePackConfig> packs, Consumer<String> onDevice, long deadlineTick) {
            this.packs = packs;
            this.onDevice = onDevice;
            this.deadlineTick = deadlineTick;
        }

        AntiScopeConfig.CachePackConfig current() {
            return index < packs.size() ? packs.get(index) : null;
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
        List<AntiScopeConfig.CachePackConfig> packs = config.fingerprint().cache().packs();
        Session session = new Session(packs, onDevice,
                nowTick + config.fingerprint().cache().timeoutTicks());
        sessions.put(player.getUniqueId(), session);
        debug("probe start for " + player.getName() + " with " + packs.size() + " packs");
        sendCurrent(player, session);
        return true;
    }

    private void sendCurrent(Player player, Session session) {
        AntiScopeConfig.CachePackConfig pack = session.current();
        if (pack == null) {
            finish(player, session);
            return;
        }
        sendPack(player, pack.id(), badUrl(pack), pack.sha1(), true);
    }

    /**
     * A distinct dead URL per pack: the client download queue keys work by URL, so a shared dead URL
     * would make it skip the other packs.
     */
    static String badUrl(AntiScopeConfig.CachePackConfig pack) {
        return BAD_URL + pack.id() + ".zip";
    }

    @EventHandler
    public void onResourcePackStatus(PlayerResourcePackStatusEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Session session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        UUID packId = event.getID();
        debug("status " + event.getStatus() + " for pack " + packId + " (enrolling=" + session.enrolling + ")");
        if (session.enrolling) {
            if (session.enrollIndex >= session.enrollPacks.size()
                    || !session.enrollPacks.get(session.enrollIndex).id().equals(packId)) {
                return;
            }
            if (isFinal(event.getStatus())) {
                event.getPlayer().removeResourcePack(packId);
                session.enrollIndex++;
                if (session.enrollIndex >= session.enrollPacks.size()) {
                    sessions.remove(uuid, session);
                    session.onDevice.accept(null);
                } else {
                    sendEnroll(event.getPlayer(), session);
                }
            }
            return;
        }
        AntiScopeConfig.CachePackConfig current = session.current();
        if (current == null || !current.id().equals(packId)) {
            return;
        }
        switch (event.getStatus()) {
            // 1.21.11: a pack found in the downloads cache goes ACCEPTED -> DOWNLOADED ->
            // SUCCESSFULLY_LOADED without any network access (the dead URL is never fetched), while
            // a missing pack ends in FAILED_DOWNLOAD. DISCARDED is kept as a cached signal too.
            case DISCARDED, SUCCESSFULLY_LOADED -> {
                session.hits.put(packId, true);
                event.getPlayer().removeResourcePack(packId);
            }
            case FAILED_DOWNLOAD, INVALID_URL, DECLINED, FAILED_RELOAD -> {
                session.hits.put(packId, false);
                event.getPlayer().removeResourcePack(packId);
            }
            default -> {
                return;
            }
        }
        session.index++;
        sendCurrent(event.getPlayer(), session);
    }

    private static boolean isFinal(PlayerResourcePackStatusEvent.Status status) {
        return status == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED
                || status == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
                || status == PlayerResourcePackStatusEvent.Status.DECLINED
                || status == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD;
    }

    private void sendEnroll(Player player, Session session) {
        if (player == null || session.enrollIndex >= session.enrollPacks.size()) {
            return;
        }
        AntiScopeConfig.CachePackConfig pack = session.enrollPacks.get(session.enrollIndex);
        debug("enroll pack " + pack.id() + " url=" + pack.url());
        sendPack(player, pack.id(), pack.url(), pack.sha1(), true);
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
        debug("finish hits=" + session.hits);
        List<CacheFingerprint.Pack> maskPacks = session.packs.stream()
                .map(pack -> new CacheFingerprint.Pack(pack.id(), pack.sha1(), pack.url()))
                .toList();
        long mask = CacheFingerprint.mask(maskPacks, session.hits);
        debug("mask=" + mask);
        if (mask != 0L) {
            String device = CacheFingerprint.fingerprint(mask, session.packs.size());
            if (sessions.remove(player.getUniqueId(), session)) {
                session.onDevice.accept(device);
            }
            return;
        }
        if (config.fingerprint().cache().enroll()) {
            List<AntiScopeConfig.CachePackConfig> subset = enrollSubset(session.packs, player.getUniqueId());
            if (!subset.isEmpty()) {
                session.enrolling = true;
                session.enrollPacks.addAll(subset);
                session.enrollIndex = 0;
                sendEnroll(player, session);
                return;
            }
        }
        if (sessions.remove(player.getUniqueId(), session)) {
            session.onDevice.accept(null);
        }
    }

    /** Deterministic per-account subset: half of the packs (at least one). */
    static List<AntiScopeConfig.CachePackConfig> enrollSubset(List<AntiScopeConfig.CachePackConfig> packs,
                                                              UUID account) {
        int count = Math.max(1, packs.size() / 2);
        List<AntiScopeConfig.CachePackConfig> ordered = new ArrayList<>(packs);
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

    private void debug(String message) {
        if (config.debug().logProbePayloads()) {
            plugin.getLogger().info("cache fingerprint: " + message);
        }
    }

    private static void sendPack(Player player, UUID id, String url, String sha1, boolean required) {
        byte[] hash;
        try {
            hash = HexFormat.of().parseHex(sha1.trim());
        } catch (IllegalArgumentException error) {
            hash = new byte[0];
        }
        // addResourcePack, not setResourcePack: setResourcePack replaces the server's single resource
        // pack slot and would drop the shim pack the mod probes rely on.
        player.addResourcePack(id, url, hash, (String) null, required);
    }
}