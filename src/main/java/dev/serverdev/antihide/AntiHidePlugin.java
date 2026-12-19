package dev.serverdev.antihide;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import dev.serverdev.antihide.api.AntiHideApi;
import dev.serverdev.antihide.api.PlayerClientClassifiedEvent;
import dev.serverdev.antihide.command.AntiHideCommand;
import dev.serverdev.antihide.config.AntiHideConfig;
import dev.serverdev.antihide.config.ConfigLoader;
import dev.serverdev.antihide.config.PackMode;
import dev.serverdev.antihide.eval.AlertPolicy;
import dev.serverdev.antihide.eval.Classification;
import dev.serverdev.antihide.eval.ClientClassifier;
import dev.serverdev.antihide.fingerprint.CacheFingerprintService;
import dev.serverdev.antihide.fingerprint.DeviceStore;
import dev.serverdev.antihide.integration.BanDuration;
import dev.serverdev.antihide.integration.BedrockDetector;
import dev.serverdev.antihide.integration.DeviceBanStore;
import dev.serverdev.antihide.integration.EssentialsIntegration;
import dev.serverdev.antihide.integration.GrimIntegration;
import dev.serverdev.antihide.keys.KeyCatalog;
import dev.serverdev.antihide.keys.ProbeKey;
import dev.serverdev.antihide.policy.ModPolicy;
import dev.serverdev.antihide.probe.ProbeOrchestrator;
import dev.serverdev.antihide.probe.SignalKind;
import dev.serverdev.antihide.probe.anvil.AnvilProbeService;
import dev.serverdev.antihide.probe.passive.PassiveListener;
import dev.serverdev.antihide.probe.pack.PackShimService;
import dev.serverdev.antihide.probe.sign.SignBatch;
import dev.serverdev.antihide.probe.sign.SignProbeListener;
import dev.serverdev.antihide.probe.sign.SignProbeService;
import dev.serverdev.antihide.session.ClientSession;
import dev.serverdev.antihide.session.SessionRegistry;
import dev.serverdev.antihide.session.SessionSnapshot;
import dev.serverdev.antihide.text.Messages;
import org.bukkit.BanList;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AntiHide entry point: owns the services, wires PacketEvents listeners and drives the per-tick
 * orchestrator.
 */
public final class AntiHidePlugin extends JavaPlugin implements Listener {

    private final AtomicReference<AntiHideConfig> config = new AtomicReference<>();
    private final SessionRegistry sessions = new SessionRegistry();
    private final Map<UUID, Classification> classifications = new ConcurrentHashMap<>();
    private final Map<UUID, CompletableFuture<Classification>> scanFutures = new ConcurrentHashMap<>();
    private final AtomicInteger probed = new AtomicInteger();
    private final AtomicInteger confirmed = new AtomicInteger();
    private final AtomicInteger alerts = new AtomicInteger();

    private volatile KeyCatalog keys = KeyCatalog.builtIn();
    private Messages messages;
    private BedrockDetector bedrock;
    private GrimIntegration grim;
    private SignProbeService signService;
    private SignProbeListener signListener;
    private PassiveListener passiveListener;
    private PackShimService packShim;
    private AnvilProbeService anvil;
    private ProbeOrchestrator orchestrator;
    private AlertPolicy alertPolicy;
    private AntiHideApi api;
    private PacketListenerCommon signToken;
    private PacketListenerCommon passiveToken;
    private PacketListenerCommon anvilToken;
    private volatile ModPolicy modPolicy = ModPolicy.empty();
    private DeviceStore deviceStore;
    private DeviceBanStore deviceBanStore;
    private EssentialsIntegration essentials;
    private CacheFingerprintService cacheFingerprint;
    private final Set<String> seenBanKeys = ConcurrentHashMap.newKeySet();
    private volatile long tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "keys.yml").exists()) {
            saveResource("keys.yml", false);
        }
        if (!new File(getDataFolder(), "mods.yml").exists()) {
            saveResource("mods.yml", false);
        }
        messages = new Messages(this);
        reloadConfigs();
        deviceStore = new DeviceStore(new File(getDataFolder(), "devices.json"));
        deviceBanStore = new DeviceBanStore(new File(getDataFolder(), "device-bans.json"));
        essentials = new EssentialsIntegration(this);
        primeSeenBans();
        bedrock = new BedrockDetector();
        sessions.clear();
        grim = new GrimIntegration(this);
        getServer().getPluginManager().registerEvents(grim, this);
        getServer().getPluginManager().registerEvents(this, this);
        if (!initialisePacketServices()) {
            return;
        }
        AntiHideCommand command = new AntiHideCommand(this);
        if (getCommand("antihide") != null) {
            getCommand("antihide").setExecutor(command);
            getCommand("antihide").setTabCompleter(command);
        }
        api = new PluginApi();
        getServer().getServicesManager().register(AntiHideApi.class, api, this, ServicePriority.Normal);
        getServer().getScheduler().runTaskTimer(this, this::onServerTick, 1L, 1L);
        getLogger().info("AntiHide " + getPluginMeta().getVersion() + " enabled: " + keys.enabledCount()
                + " keys, sign probe " + (config().probes().sign().enabled() ? "on" : "off")
                + ", pack " + config().probes().pack().mode()
                + ", anvil " + (config().probes().anvil().enabled() ? "on" : "off")
                + ", mods policy " + (modPolicy.whitelistEnabled() ? "whitelist" : "blacklist only")
                + ", Essentials " + (essentials.isAvailable() ? "active" : "unavailable")
                + ", AntiCheat " + grim.status());
    }

    private boolean initialisePacketServices() {
        try {
            PacketEvents.getAPI();
        } catch (Throwable error) {
            getLogger().severe("PacketEvents is required but not initialised: " + error.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return false;
        }
        signService = new SignProbeService(this, message -> {
            if (config().debug().logProbePayloads()) {
                getLogger().info(message);
            }
        });
        signListener = new SignProbeListener(this, signService, this::onSignReply);
        passiveListener = new PassiveListener(sessions, config().probes().brand().enabled(),
                config().probes().knownPacks().enabled());
        packShim = new PackShimService(this, sessions, config());
        anvil = new AnvilProbeService(this);
        orchestrator = new ProbeOrchestrator(config(), keys, new Transport(), this::onClassified,
                this::modPolicy);
        alertPolicy = new AlertPolicy(config().scoring());
        if (config().fingerprint().cache().enabled()) {
            cacheFingerprint = new CacheFingerprintService(this, config());
            getServer().getPluginManager().registerEvents(cacheFingerprint, this);
        }
        grim.reload(config().integrations().grim().enabled(),
                config().integrations().grim().suppressNativeAlerts());

        signToken = PacketEvents.getAPI().getEventManager().registerListener(signListener, PacketListenerPriority.NORMAL);
        passiveToken = PacketEvents.getAPI().getEventManager().registerListener(passiveListener, PacketListenerPriority.NORMAL);
        getServer().getPluginManager().registerEvents(packShim, this);
        anvilToken = PacketEvents.getAPI().getEventManager().registerListener(anvil, PacketListenerPriority.NORMAL);
        return true;
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
        unregister(signToken);
        unregister(passiveToken);
        unregister(anvilToken);
        if (packShim != null) {
            packShim.stop();
        }
        if (grim != null) {
            grim.shutdown();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (signService != null) {
                signService.clear(player);
            }
        }
        sessions.clear();
        classifications.clear();
        scanFutures.clear();
    }

    private void unregister(PacketListenerCommon token) {
        if (token == null) {
            return;
        }
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(token);
        } catch (Throwable ignored) {
            // PacketEvents may already be shutting down.
        }
    }

    private void onServerTick() {
        long current = ++tick;
        if (packShim != null) {
            packShim.tick(current);
        }
        if (cacheFingerprint != null) {
            cacheFingerprint.tick(current);
        }
        if (current % 100 == 0) {
            pollBans();
        }
        if (orchestrator != null) {
            orchestrator.onTick(current);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        sessions.getOrCreate(player, currentTick());
        if (!config().enabled() || !eligible(player)) {
            return;
        }
        long delay = config().evaluation().joinDelayTicks();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) {
                begin(player, false);
            }
        }, Math.max(1L, delay));
        if (cacheFingerprint != null) {
            getServer().getScheduler().runTaskLater(this, () -> {
                if (player.isOnline()) {
                    cacheFingerprint.probe(player, currentTick(), device -> onDevice(player.getUniqueId(), device));
                }
            }, Math.max(1L, delay + 60L));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (orchestrator != null) {
            orchestrator.forget(player.getUniqueId());
        }
        if (signService != null) {
            signService.clear(player);
        }
        if (anvil != null) {
            anvil.clear(player);
        }
        if (packShim != null) {
            packShim.forget(player.getUniqueId());
        }
        if (cacheFingerprint != null) {
            cacheFingerprint.forget(player.getUniqueId());
        }
        CompletableFuture<Classification> future = scanFutures.remove(player.getUniqueId());
        if (future != null) {
            future.cancel(false);
        }
        sessions.remove(player.getUniqueId());
    }

    public CompletableFuture<Classification> scan(Player player, boolean force) {
        CompletableFuture<Classification> future = new CompletableFuture<>();
        CompletableFuture<Classification> previous = scanFutures.put(player.getUniqueId(), future);
        if (previous != null) {
            previous.cancel(false);
        }
        getServer().getScheduler().runTask(this, () -> begin(player, force));
        return future;
    }

    private void begin(Player player, boolean force) {
        ClientSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            session = sessions.getOrCreate(player, currentTick());
        }
        if (!force && !eligible(player)) {
            return;
        }
        boolean pushPack = config().probes().pack().mode() == PackMode.JOIN
                || (force && config().probes().pack().mode() == PackMode.MANUAL);
        if (pushPack) {
            ClientSession target = session;
            boolean pushed = packShim.push(player, target, keys.enabled(), currentTick(),
                    state -> orchestrator.begin(target, currentTick()));
            if (pushed) {
                return;
            }
        }
        orchestrator.begin(session, currentTick());
    }

    private boolean eligible(Player player) {
        if (player.hasPermission("antihide.bypass")) {
            return false;
        }
        if (config().evaluation().skipBedrock() && bedrock.isBedrock(player)) {
            return false;
        }
        for (String mode : config().evaluation().skipGamemodes()) {
            if (player.getGameMode().name().equalsIgnoreCase(mode)) {
                return false;
            }
        }
        return Bukkit.getTPS()[0] >= config().evaluation().minTps();
    }

    private void onSignReply(Player player, SignProbeListener.Reply reply) {
        ClientSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        orchestrator.onSignReply(player.getUniqueId(), reply.batch(), reply.lines(), currentTick());
        if (config().debug().logProbePayloads()) {
            getLogger().info("sign reply from " + player.getName() + ": " + java.util.Arrays.toString(reply.lines()));
        }
        signService.finish(player);
    }

    private void onClassified(ClientSession session, Classification classification) {
        classifications.put(session.uuid(), classification);
        probed.incrementAndGet();
        if (classification.clientClass() == dev.serverdev.antihide.eval.ClientClass.CONFIRMED_CHEAT
                || classification.clientClass() == dev.serverdev.antihide.eval.ClientClass.CONFIRMED_MOD) {
            confirmed.incrementAndGet();
        }
        long now = System.currentTimeMillis();
        AlertPolicy.Decision decision = alertPolicy.decide(classification, session.uuid(), now);
        if (decision.forward()) {
            grim.forward(session.uuid(), classification);
        }
        if (decision.alert()) {
            alerts.incrementAndGet();
            if (!grim.suppressesNativeAlerts()) {
                alert(session.name(), classification);
            }
        }
        ModPolicy.Decision policyDecision = modPolicy.evaluate(classification.mods());
        boolean policyPunished = false;
        if (policyDecision.hasViolation()) {
            ModPolicy.Violation worst = policyDecision.highestViolation();
            if (worst != null) {
                switch (worst.action()) {
                    case KICK -> {
                        Player online = Bukkit.getPlayer(session.uuid());
                        if (online != null) {
                            online.kick(Component.text("[AntiHide] " + worst.reason()));
                        }
                        policyPunished = true;
                    }
                    case BAN -> {
                        String duration = worst.duration().isBlank()
                                ? config().integrations().essentials().banDuration() : worst.duration();
                        policyPunished = banPlayer(session.name(), duration, "[AntiHide] " + worst.reason());
                    }
                    default -> {
                        // ALERT is emitted by the classification alert above.
                    }
                }
            }
        }
        if (decision.punish() && !policyPunished) {
            punish(session);
        }
        if (config().debug().dumpProfiles()) {
            dumpProfile(session.uuid(), session.name());
        }
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            if (isEnabled()) {
                Bukkit.getPluginManager().callEvent(
                        new PlayerClientClassifiedEvent(session.uuid(), session.name(), classification));
            }
        });
        CompletableFuture<Classification> future = scanFutures.remove(session.uuid());
        if (future != null) {
            future.complete(classification);
        }
    }

    private void alert(String playerName, Classification classification) {
        var message = messages.get("alert", Map.of(
                "player", playerName,
                "class", classification.clientClass().name(),
                "detail", classification.detail()));
        if (config().alerts().console()) {
            Bukkit.getConsoleSender().sendMessage(message);
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission(config().alerts().permission())) {
                online.sendMessage(message);
            }
        }
    }

    /** Punishes a confirmed cheat: Essentials ban when available and configured, else the command. */
    private void punish(ClientSession session) {
        if (config().integrations().essentials().enabled()
                && config().integrations().essentials().banOnPunish()) {
            String duration = config().integrations().essentials().banDuration();
            String reason = "[AntiHide] Cheat client detected";
            if (banPlayer(session.name(), duration, reason)) {
                return;
            }
        }
        String command = config().scoring().punishCommand().replace("%player%", session.name());
        getServer().getScheduler().runTask(this,
                () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }

    /**
     * Bans an account through EssentialsX (same ban list its commands use) and mirrors the ban onto
     * the account's device id, so other accounts on the same device are banned on join.
     */
    public boolean banPlayer(String name, String duration, String reason) {
        long millis = BanDuration.parseMillis(duration);
        if (millis < 0) {
            millis = 0;
        }
        long now = System.currentTimeMillis();
        long expires = millis == 0 ? 0L : now + millis;
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        UUID uuid = offline == null ? null : offline.getUniqueId();
        boolean banned = banAccountUntil(uuid, name, reason, expires);
        if (banned && uuid != null && deviceBanStore != null) {
            String device = deviceStore == null ? null : deviceStore.deviceOf(uuid);
            if (device != null) {
                deviceBanStore.add(device, uuid, name, reason, "AntiHide", expires, now);
            }
        }
        return banned;
    }

    /** Bans only the account (Essentials API when available, vanilla ban list otherwise). */
    private boolean banAccountUntil(UUID uuid, String name, String reason, long expires) {
        if (config().integrations().essentials().enabled() && essentials.isAvailable()) {
            return essentials.banUntil(uuid, name, reason, expires);
        }
        Date expiry = expires > 0 ? new Date(expires) : null;
        Bukkit.getServer().getBanList(BanList.Type.NAME).addBan(name, reason, expiry, "AntiHide");
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            online.kick(Component.text("[AntiHide] " + reason));
        }
        return true;
    }

    /** Lifts the account ban and any device ban attached to that account. */
    public boolean unbanPlayer(String name) {
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        UUID uuid = offline == null ? null : offline.getUniqueId();
        boolean account = false;
        if (config().integrations().essentials().enabled() && essentials.isAvailable()) {
            account = essentials.unban(name);
        } else {
            BanList list = Bukkit.getServer().getBanList(BanList.Type.NAME);
            if (list.isBanned(name)) {
                list.pardon(name);
                account = true;
            }
        }
        int deviceBans = 0;
        if (deviceBanStore != null && uuid != null) {
            deviceBans += deviceBanStore.removeByAccount(uuid);
            String device = deviceStore == null ? null : deviceStore.deviceOf(uuid);
            if (device != null && deviceBanStore.removeByDevice(device)) {
                deviceBans++;
            }
        }
        return account || deviceBans > 0;
    }

    private void onDevice(UUID uuid, String device) {
        if (device == null || device.isBlank() || deviceBanStore == null) {
            return;
        }
        Player player = Bukkit.getPlayer(uuid);
        String name = player != null ? player.getName() : deviceStore.nameOf(uuid);
        long now = System.currentTimeMillis();
        deviceStore.record(uuid, name, device, now);
        DeviceBanStore.BanRecord ban = deviceBanStore.active(device, now);
        if (ban == null) {
            return;
        }
        if (player != null && player.isOnline() && !essentials.isBanned(player.getName())) {
            getLogger().info("Device " + device + " is banned (" + ban.reason + "): banning " + player.getName());
            banAccountUntil(uuid, player.getName(), "[AntiHide] " + ban.reason + " (device ban)", ban.expires);
        }
    }

    /**
     * Polls the server ban list (the same list EssentialsX /ban writes to) for bans that were not
     * there on the previous poll, and mirrors each new ban onto the target's device id. Polling
     * covers console, RCON, in-game commands and other plugins, none of which fire a ban event.
     */
    private void pollBans() {
        BanList list = Bukkit.getServer().getBanList(BanList.Type.NAME);
        Set<String> present = new java.util.HashSet<>();
        for (Object raw : list.getBanEntries()) {
            BanEntry entry = (BanEntry) raw;
            String key = entry.getTarget() + "|" + entry.getCreated() + "|" + entry.getExpiration();
            present.add(key);
            if (seenBanKeys.add(key) && config().integrations().essentials().enabled()
                    && config().integrations().essentials().captureNativeBans()) {
                mirrorBan(entry);
            }
        }
        seenBanKeys.retainAll(present);
    }

    private void mirrorBan(BanEntry entry) {
        String target = entry.getTarget();
        OfflinePlayer offline = Bukkit.getOfflinePlayer(target);
        if (offline == null) {
            return;
        }
        String device = deviceStore == null ? null : deviceStore.deviceOf(offline.getUniqueId());
        if (config().debug().logProbePayloads()) {
            getLogger().info("ban poll: target=" + target + " reason=" + entry.getReason() + " device=" + device);
        }
        if (device == null) {
            return;
        }
        long expires = entry.getExpiration() == null ? 0L : entry.getExpiration().getTime();
        deviceBanStore.add(device, offline.getUniqueId(), target,
                entry.getReason() == null ? "Banned" : entry.getReason(), "Essentials", expires,
                System.currentTimeMillis());
        getLogger().info("Mirrored Essentials ban of " + target + " to device " + device);
    }

    private void primeSeenBans() {
        seenBanKeys.clear();
        for (Object raw : Bukkit.getServer().getBanList(BanList.Type.NAME).getBanEntries()) {
            BanEntry entry = (BanEntry) raw;
            seenBanKeys.add(entry.getTarget() + "|" + entry.getCreated() + "|" + entry.getExpiration());
        }
    }
    public void reloadPlugin() {
        reloadConfig();
        reloadConfigs();
        messages.reload();
        unregister(passiveToken);
        passiveListener = new PassiveListener(sessions, config().probes().brand().enabled(),
                config().probes().knownPacks().enabled());
        passiveToken = PacketEvents.getAPI().getEventManager().registerListener(passiveListener, PacketListenerPriority.NORMAL);
        if (orchestrator != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                orchestrator.forget(player.getUniqueId());
            }
        }
        orchestrator = new ProbeOrchestrator(config(), keys, new Transport(), this::onClassified,
                this::modPolicy);
        alertPolicy = new AlertPolicy(config().scoring());
        if (packShim != null) {
            org.bukkit.event.HandlerList.unregisterAll(packShim);
            packShim.stop();
        }
        packShim = new PackShimService(this, sessions, config());
        getServer().getPluginManager().registerEvents(packShim, this);
        if (cacheFingerprint != null) {
            org.bukkit.event.HandlerList.unregisterAll(cacheFingerprint);
            cacheFingerprint.clear();
            cacheFingerprint = null;
        }
        if (config().fingerprint().cache().enabled()) {
            cacheFingerprint = new CacheFingerprintService(this, config());
            getServer().getPluginManager().registerEvents(cacheFingerprint, this);
        }
        grim.reload(config().integrations().grim().enabled(),
                config().integrations().grim().suppressNativeAlerts());
    }

    private void reloadConfigs() {
        AntiHideConfig loaded = ConfigLoader.load(getConfig());
        for (String warning : loaded.warnings()) {
            getLogger().warning(warning);
        }
        config.set(loaded);
        File keysFile = new File(getDataFolder(), "keys.yml");
        YamlConfiguration keysYaml = YamlConfiguration.loadConfiguration(keysFile);
        keys = KeyCatalog.load(keysYaml);
        File modsFile = new File(getDataFolder(), "mods.yml");
        modPolicy = ModPolicy.load(YamlConfiguration.loadConfiguration(modsFile));
    }

    public ModPolicy modPolicy() {
        return modPolicy;
    }

    public void setModPolicy(ModPolicy policy) {
        modPolicy = policy;
        policy.save(new File(getDataFolder(), "mods.yml"));
    }

    public DeviceStore deviceStore() {
        return deviceStore;
    }

    public DeviceBanStore deviceBanStore() {
        return deviceBanStore;
    }

    public EssentialsIntegration essentials() {
        return essentials;
    }

    private final class Transport implements ProbeOrchestrator.Transport {
        @Override
        public boolean sendSign(UUID uuid, List<ProbeKey> batch, long nowTick) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                return false;
            }
            SignBatch sent = signService.probe(player, batch, config().probes().sign().wrap(),
                    config().probes().sign().probeYOffset(), nowTick,
                    config().probes().sign().timeoutTicks());
            return sent != null;
        }

        @Override
        public boolean pollSignTimeout(UUID uuid, long nowTick) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) {
                return true;
            }
            return signService.tick(player, nowTick) != null;
        }

        @Override
        public void cancelSign(UUID uuid) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                signService.clear(player);
            }
        }

        @Override
        public boolean sendAnvil(UUID uuid, List<ProbeKey> batch, long nowTick) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || batch.isEmpty()) {
                return false;
            }
            ProbeKey key = batch.get(0);
            return anvil.probe(player, key, config().probes().anvil().timeoutTicks(),
                    (replyPlayer, kind) -> orchestrator.onAnvilReply(uuid, Map.<String, SignalKind>of(key.id(), kind),
                            currentTick()));
        }
    }

    private final class PluginApi implements AntiHideApi {
        @Override
        public Classification classification(UUID uuid) {
            return classifications.get(uuid);
        }

        @Override
        public Optional<SessionSnapshot> profile(UUID uuid) {
            ClientSession session = sessions.get(uuid);
            return session == null ? Optional.empty() : Optional.of(session.snapshot(currentTick()));
        }

        @Override
        public CompletableFuture<Classification> scan(Player player) {
            return AntiHidePlugin.this.scan(player, true);
        }

        @Override
        public Classification classifyNow(Player player) {
            ClientSession session = sessions.get(player.getUniqueId());
            if (session == null) {
                return null;
            }
            return ClientClassifier.classify(session.snapshot(currentTick()), keys, modPolicy);
        }
    }

    public String dumpProfile(UUID uuid, String name) {
        ClientSession session = sessions.get(uuid);
        Classification classification = classifications.get(uuid);
        SessionSnapshot snapshot = session == null ? null : session.snapshot(currentTick());
        Path directory = getDataFolder().toPath().resolve("profiles");
        Path file = directory.resolve(uuid + ".json");
        StringBuilder json = new StringBuilder("{\n");
        json.append("  \"name\": \"").append(escape(name)).append("\",\n");
        json.append("  \"uuid\": \"").append(uuid).append("\",\n");
        json.append("  \"class\": \"")
                .append(classification == null ? "PENDING" : classification.clientClass().name()).append("\",\n");
        json.append("  \"score\": ").append(classification == null ? 0 : classification.score()).append(",\n");
        json.append("  \"mods\": ").append(jsonArray(classification == null
                ? List.of() : classification.mods().stream().sorted().toList())).append(",\n");
        if (snapshot != null) {
            json.append("  \"brand\": \"").append(escape(snapshot.brand())).append("\",\n");
            json.append("  \"pack\": \"").append(snapshot.pack().name()).append("\",\n");
            json.append("  \"channels\": ").append(jsonArray(snapshot.channelList())).append(",\n");
            json.append("  \"knownPacks\": ").append(jsonArray(snapshot.modPacks())).append(",\n");
            json.append("  \"observations\": ");
            List<String> observations = snapshot.observations().values().stream()
                    .sorted(Comparator.comparing(o -> o.key().id()))
                    .map(o -> "\"" + escape(o.key().id()) + "\":\"" + o.kind().name() + "\"")
                    .toList();
            json.append("{").append(String.join(",", observations)).append("},\n");
        }
        if (classification != null) {
            json.append("  \"evidence\": ");
            List<String> evidence = classification.evidence().stream()
                    .map(e -> "\"" + escape(e.kind()) + ":" + escape(e.detail()) + "\"")
                    .toList();
            json.append("[").append(String.join(",", evidence)).append("],\n");
        }
        json.append("  \"timestamp\": ").append(System.currentTimeMillis()).append("\n}\n");
        try {
            Files.createDirectories(directory);
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            getLogger().warning("Could not write profile " + file + ": " + error.getMessage());
        }
        return file.toString();
    }

    private static String jsonArray(List<String> values) {
        return "[" + values.stream().map(value -> "\"" + escape(value) + "\"")
                .reduce((a, b) -> a + "," + b).orElse("") + "]";
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public AntiHideConfig config() {
        return config.get();
    }

    public KeyCatalog keys() {
        return keys;
    }

    public Messages messages() {
        return messages;
    }

    public SessionRegistry sessions() {
        return sessions;
    }

    public GrimIntegration grim() {
        return grim;
    }

    public long currentTick() {
        return tick;
    }

    public int probedCount() {
        return probed.get();
    }

    public int confirmedCount() {
        return confirmed.get();
    }

    public int alertCount() {
        return alerts.get();
    }

    public Classification lastClassification(UUID uuid) {
        return classifications.get(uuid);
    }

    public AntiHideApi api() {
        return api;
    }
}
