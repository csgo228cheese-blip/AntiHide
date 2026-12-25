package dev.serverdev.antiscope;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import dev.serverdev.antiscope.api.AntiScopeApi;
import dev.serverdev.antiscope.api.PlayerClientClassifiedEvent;
import dev.serverdev.antiscope.command.AntiScopeCommand;
import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.ConfigLoader;
import dev.serverdev.antiscope.config.PackMode;
import dev.serverdev.antiscope.eval.AlertPolicy;
import dev.serverdev.antiscope.eval.BrandPolicy;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.ClientClassifier;
import dev.serverdev.antiscope.eval.Evidence;
import dev.serverdev.antiscope.fingerprint.CacheFingerprintService;
import dev.serverdev.antiscope.fingerprint.DeviceStore;
import dev.serverdev.antiscope.integration.BanDuration;
import dev.serverdev.antiscope.integration.BedrockDetector;
import dev.serverdev.antiscope.integration.DeviceBanStore;
import dev.serverdev.antiscope.integration.EssentialsIntegration;
import dev.serverdev.antiscope.integration.GrimIntegration;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.probe.ProbeOrchestrator;
import dev.serverdev.antiscope.probe.SignalKind;
import dev.serverdev.antiscope.probe.anvil.AnvilProbeService;
import dev.serverdev.antiscope.probe.passive.BrandNormalizer;
import dev.serverdev.antiscope.probe.passive.PassiveListener;
import dev.serverdev.antiscope.probe.pack.PackShimService;
import dev.serverdev.antiscope.probe.sign.SignBatch;
import dev.serverdev.antiscope.probe.sign.SignProbeListener;
import dev.serverdev.antiscope.probe.sign.SignProbeService;
import dev.serverdev.antiscope.session.ClientSession;
import dev.serverdev.antiscope.session.SessionRegistry;
import dev.serverdev.antiscope.session.SessionSnapshot;
import dev.serverdev.antiscope.stats.AccountChain;
import dev.serverdev.antiscope.stats.PlayerProfile;
import dev.serverdev.antiscope.stats.PlayerStatsStore;
import dev.serverdev.antiscope.text.Messages;
import dev.serverdev.antiscope.api.PlayerDeviceIdentifiedEvent;
import org.bukkit.BanList;
import org.bukkit.BanEntry;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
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
import java.util.HashMap;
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
 * AntiScope entry point: owns the services, wires PacketEvents listeners and drives the per-tick
 * orchestrator.
 */
public final class AntiScopePlugin extends JavaPlugin implements Listener {

    private final AtomicReference<AntiScopeConfig> config = new AtomicReference<>();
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
    private AntiScopeApi api;
    private PacketListenerCommon signToken;
    private PacketListenerCommon passiveToken;
    private PacketListenerCommon anvilToken;
    private PacketListenerCommon packToken;
    private volatile ModPolicy modPolicy = ModPolicy.empty();
    private DeviceStore deviceStore;
    private PlayerStatsStore stats;
    private DeviceBanStore deviceBanStore;
    private EssentialsIntegration essentials;
    private CacheFingerprintService cacheFingerprint;
    private final Set<String> seenBanKeys = ConcurrentHashMap.newKeySet();
    /** Players whose cache fingerprint probe already started this join (it runs after classification). */
    private final Set<UUID> cacheProbed = ConcurrentHashMap.newKeySet();
    /** Players already covered by an immediate critical brand alert this join. */
    private final Set<UUID> criticalBrandAlerted = ConcurrentHashMap.newKeySet();
    private volatile long tick;

    @Override
    public void onEnable() {
        migrateLegacyFolder();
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
        stats = new PlayerStatsStore(getDataFolder().toPath().resolve("stats"));
        importKnownDevices();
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
        AntiScopeCommand command = new AntiScopeCommand(this);
        if (getCommand("antiscope") != null) {
            getCommand("antiscope").setExecutor(command);
            getCommand("antiscope").setTabCompleter(command);
        }
        api = new PluginApi();
        getServer().getServicesManager().register(AntiScopeApi.class, api, this, ServicePriority.Normal);
        getServer().getScheduler().runTaskTimer(this, this::onServerTick, 1L, 1L);
        getLogger().info("AntiScope " + getPluginMeta().getVersion() + " enabled: " + keys.enabledCount()
                + " keys, sign probe " + (config().probes().sign().enabled()
                        ? (config().probes().sign().onJoin() ? "on" : "manual-only") : "off")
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
                config().probes().knownPacks().enabled(), config().probes().modChannels().enabled(),
                this::onBrandObserved);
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
        packToken = PacketEvents.getAPI().getEventManager().registerListener(packShim, PacketListenerPriority.NORMAL);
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
        unregister(packToken);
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
        if (stats != null) {
            stats.close();
        }
        sessions.clear();
        classifications.clear();
        scanFutures.clear();
        criticalBrandAlerted.clear();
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
        if (stats != null) {
            String ip = player.getAddress() == null || player.getAddress().getAddress() == null
                    ? "" : player.getAddress().getAddress().getHostAddress();
            stats.recordJoin(player.getUniqueId(), player.getName(), ip, System.currentTimeMillis());
        }
        checkBrandCritical(player.getUniqueId());
        if (!config().enabled() || !eligible(player)) {
            if (config().debug().logProbePayloads()) {
                getLogger().info("Join probe skipped for " + player.getName() + ": enabled=" + config().enabled()
                        + " bypass=" + player.hasPermission("antiscope.bypass")
                        + " bedrock=" + (config().evaluation().skipBedrock() && bedrock.isBedrock(player))
                        + " gamemode=" + player.getGameMode() + " tps=" + Bukkit.getTPS()[0]);
            }
            return;
        }
        long delay = config().evaluation().joinDelayTicks();
        if (config().debug().logProbePayloads()) {
            getLogger().info("Join probe scheduled for " + player.getName() + " in " + Math.max(1L, delay) + " ticks");
        }
        getServer().getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) {
                begin(player, false);
            }
        }, Math.max(1L, delay));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (stats != null) {
            ClientSession session = sessions.get(player.getUniqueId());
            SessionSnapshot snapshot = session == null ? null : session.snapshot(currentTick());
            stats.recordQuit(player.getUniqueId(), player.getName(), snapshot, System.currentTimeMillis());
        }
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
        cacheProbed.remove(player.getUniqueId());
        criticalBrandAlerted.remove(player.getUniqueId());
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
        boolean join = !force;
        if (config().debug().logProbePayloads()) {
            getLogger().info("begin probe for " + player.getName() + " (join=" + join + ", force=" + force
                    + ", packMode=" + config().probes().pack().mode() + ", packState=" + session.packState() + ")");
        }
        if (config().probes().pack().mode() == PackMode.SERVER && join) {
            ClientSession target = session;
            packShim.awaitServerPack(player, target, currentTick(), state -> {
                if (player.isOnline()) {
                    orchestrator.begin(target, currentTick(), true);
                }
            });
            return;
        }
        boolean pushPack = config().probes().pack().mode() == PackMode.JOIN
                || (force && config().probes().pack().mode() == PackMode.MANUAL);
        if (pushPack) {
            ClientSession target = session;
            boolean pushed = packShim.push(player, target, keys.enabled(), currentTick(),
                    state -> orchestrator.begin(target, currentTick(), join));
            if (pushed) {
                return;
            }
        }
        orchestrator.begin(session, currentTick(), join);
    }

    private boolean eligible(Player player) {
        if (player.hasPermission("antiscope.bypass")) {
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
        if (classification.clientClass() == dev.serverdev.antiscope.eval.ClientClass.CONFIRMED_CHEAT
                || classification.clientClass() == dev.serverdev.antiscope.eval.ClientClass.CONFIRMED_MOD) {
            confirmed.incrementAndGet();
        }
        long now = System.currentTimeMillis();
        if (stats != null) {
            stats.recordClassification(session.uuid(), session.name(), classification,
                    session.snapshot(currentTick()), now);
        }
        String brandEvidenceKind = null;
        for (Evidence item : classification.evidence()) {
            if ("brand-cheat".equals(item.kind()) || "brand-unexpected".equals(item.kind())) {
                brandEvidenceKind = item.kind();
                break;
            }
        }
        boolean criticalAlreadySent = false;
        if (brandEvidenceKind != null) {
            if (criticalBrandAlerted.add(session.uuid())) {
                sendCriticalBrandAlert(session.name(), session.brand(), brandEvidenceKind);
            }
            criticalAlreadySent = true;
        }
        AlertPolicy.Decision decision = alertPolicy.decide(classification, session.uuid(), now);
        if (decision.forward()) {
            grim.forward(session.uuid(), classification);
        }
        if (decision.alert() && !criticalAlreadySent) {
            alerts.incrementAndGet();
            if (!grim.suppressesNativeAlerts()) {
                alert(session.name(), classification);
            }
        }
        boolean policyPunished = false;
        dev.serverdev.antiscope.eval.DefenderPolicy.Decision defenderDecision =
                dev.serverdev.antiscope.eval.DefenderPolicy.decide(config().defender(), classification);
        if (defenderDecision.triggered()) {
            getLogger().info("Defender signal for " + session.name() + " (" + defenderDecision.trigger()
                    + "): " + defenderDecision.mode());
            switch (defenderDecision.mode()) {
                case KICK -> {
                    Player online = Bukkit.getPlayer(session.uuid());
                    if (online != null) {
                        online.kick(Component.text("[AntiScope] " + defenderDecision.reason()));
                    }
                    policyPunished = true;
                }
                case BAN -> policyPunished = banPlayer(session.name(), defenderDecision.banDuration(),
                        "[AntiScope] " + defenderDecision.reason());
                default -> {
                    // ALERT/OFF: the normal classification alert already ran.
                }
            }
        }
        ModPolicy.Decision policyDecision = modPolicy.evaluate(classification.mods());
        if (!policyPunished && policyDecision.hasViolation()) {
            ModPolicy.Violation worst = policyDecision.highestViolation();
            if (worst != null) {
                switch (worst.action()) {
                    case KICK -> {
                        Player online = Bukkit.getPlayer(session.uuid());
                        if (online != null) {
                            online.kick(Component.text("[AntiScope] " + worst.reason()));
                        }
                        policyPunished = true;
                    }
                    case BAN -> {
                        policyPunished = banPlayer(session.name(), worst.duration(),
                                "[AntiScope] " + worst.reason());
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
        startCacheProbe(session.uuid());
    }

    /**
     * Runs the cache fingerprint probe once per join, after the shim-dependent probing finished.
     * The cache probe pushes its own packs; starting it while the shim pack is loading replaced the
     * shim in the client's single server-pack slot and left every shim key unanswered.
     */
    private void startCacheProbe(UUID uuid) {
        if (cacheFingerprint == null || !cacheProbed.add(uuid)) {
            return;
        }
        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            cacheFingerprint.probe(online, currentTick(), device -> onDevice(uuid, device));
        }
    }

    private void onBrandObserved(UUID uuid) {
        if (!isEnabled()) {
            return;
        }
        getServer().getScheduler().runTask(this, () -> checkBrandCritical(uuid));
    }

    /** Sends the critical brand alert as soon as the brand packet arrives, without waiting for probes. */
    private void checkBrandCritical(UUID uuid) {
        if (!isEnabled() || !config().enabled() || !config().probes().brand().enabled()) {
            return;
        }
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || !player.isOnline()) {
            return;
        }
        if (player.hasPermission("antiscope.bypass")) {
            return;
        }
        if (config().evaluation().skipBedrock() && bedrock != null && bedrock.isBedrock(player)) {
            return;
        }
        ClientSession session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        String brand = session.brand();
        BrandNormalizer.BrandVerdict verdict = brandVerdict(brand);
        if (!verdict.critical()) {
            return;
        }
        if (!criticalBrandAlerted.add(uuid)) {
            return;
        }
        sendCriticalBrandAlert(player.getName(), brand,
                verdict == BrandNormalizer.BrandVerdict.KNOWN_CHEAT ? "brand-cheat" : "brand-unexpected");
    }

    private BrandNormalizer.BrandVerdict brandVerdict(String brand) {
        AntiScopeConfig.Brand rules = config().probes().brand();
        return BrandNormalizer.verdict(brand, rules.strict(), rules.allow(), rules.cheat());
    }

    private void sendCriticalBrandAlert(String playerName, String brand, String evidenceKind) {
        String key = "brand-cheat".equals(evidenceKind) ? "alert-critical-cheat" : "alert-critical-unexpected";
        alerts.incrementAndGet();
        if (grim != null && grim.suppressesNativeAlerts()) {
            return;
        }
        String displayBrand = BrandNormalizer.display(brand);
        if (config().alerts().console()) {
            sendCritical(Bukkit.getConsoleSender(), key, playerName, displayBrand);
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission(config().alerts().permission())) {
                sendCritical(online, key, playerName, displayBrand);
            }
        }
    }

    private void sendCritical(CommandSender recipient, String key, String playerName, String brand) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", playerName);
        placeholders.put("brand", brand);
        String label = messages.text(recipient, "class-CONFIRMED_CHEAT");
        placeholders.put("class", label.isBlank() ? "CONFIRMED_CHEAT" : "CONFIRMED_CHEAT — " + label);
        messages.send(recipient, key, placeholders);
    }

    private void alert(String playerName, Classification classification) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", playerName);
        placeholders.put("class", classification.clientClass().name());
        placeholders.put("score", String.valueOf(classification.score()));
        placeholders.put("mods", classification.mods().isEmpty() ? "-"
                : classification.mods().stream().sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(java.util.stream.Collectors.joining(", ")));
        placeholders.put("detail", classification.detail() == null ? "-" : classification.detail());
        if (config().alerts().console()) {
            messages.send(Bukkit.getConsoleSender(), "alert", placeholders);
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission(config().alerts().permission())) {
                messages.send(online, "alert", placeholders);
            }
        }
    }

    /** Runs the configured punishment command for a confirmed cheat. */
    private void punish(ClientSession session) {
        String command = config().scoring().punishCommand().replace("%player%", session.name());
        getServer().getScheduler().runTask(this,
                () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }

    /**
     * Bans an account through EssentialsX (same ban list its commands use) and mirrors the ban onto
     * the account's device id, so other accounts on the same device are banned on join.
     */
    private boolean banPlayer(String name, String duration, String reason) {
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
                deviceBanStore.add(device, uuid, name, reason, "AntiScope", expires, now);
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
        Bukkit.getServer().getBanList(BanList.Type.NAME).addBan(name, reason, expiry, "AntiScope");
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            online.kick(Component.text("[AntiScope] " + reason));
        }
        return true;
    }

    private void onDevice(UUID uuid, String device) {
        if (device == null || device.isBlank()) {
            return;
        }
        Player player = Bukkit.getPlayer(uuid);
        String name = player != null ? player.getName() : deviceStore.nameOf(uuid);
        long now = System.currentTimeMillis();
        String previous = deviceStore.deviceOf(uuid);
        deviceStore.record(uuid, name, device, now);
        if (stats != null) {
            stats.recordDevice(uuid, name, device, now);
        }
        if (!device.equals(previous)) {
            Bukkit.getPluginManager().callEvent(new PlayerDeviceIdentifiedEvent(uuid, device));
        }
        if (deviceBanStore == null) {
            return;
        }
        DeviceBanStore.BanRecord ban = deviceBanStore.active(device, now);
        if (ban == null) {
            return;
        }
        if (player != null && player.isOnline() && !essentials.isBanned(player.getName())) {
            getLogger().info("Device " + device + " is banned (" + ban.reason + "): banning " + player.getName());
            banAccountUntil(uuid, player.getName(), "[AntiScope] " + ban.reason + " (device ban)", ban.expires);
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
                config().probes().knownPacks().enabled(), config().probes().modChannels().enabled(),
                this::onBrandObserved);
        criticalBrandAlerted.clear();
        passiveToken = PacketEvents.getAPI().getEventManager().registerListener(passiveListener, PacketListenerPriority.NORMAL);
        if (orchestrator != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                orchestrator.forget(player.getUniqueId());
            }
        }
        orchestrator = new ProbeOrchestrator(config(), keys, new Transport(), this::onClassified,
                this::modPolicy);
        alertPolicy = new AlertPolicy(config().scoring());
        unregister(packToken);
        packToken = null;
        if (packShim != null) {
            org.bukkit.event.HandlerList.unregisterAll(packShim);
            packShim.stop();
        }
        packShim = new PackShimService(this, sessions, config());
        getServer().getPluginManager().registerEvents(packShim, this);
        packToken = PacketEvents.getAPI().getEventManager().registerListener(packShim, PacketListenerPriority.NORMAL);
        if (cacheFingerprint != null) {
            org.bukkit.event.HandlerList.unregisterAll(cacheFingerprint);
            cacheFingerprint.clear();
            cacheFingerprint = null;
        }
        cacheProbed.clear();
        if (config().fingerprint().cache().enabled()) {
            cacheFingerprint = new CacheFingerprintService(this, config());
            getServer().getPluginManager().registerEvents(cacheFingerprint, this);
        }
        grim.reload(config().integrations().grim().enabled(),
                config().integrations().grim().suppressNativeAlerts());
    }

    private void reloadConfigs() {
        AntiScopeConfig loaded = ConfigLoader.load(getConfig());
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
        public boolean resendSign(UUID uuid, long nowTick) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                return false;
            }
            return signService.resendLast(player, config().probes().sign().wrap(),
                    config().probes().sign().probeYOffset(), nowTick,
                    config().probes().sign().timeoutTicks()) != null;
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

    private final class PluginApi implements AntiScopeApi {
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
        public Optional<String> deviceId(UUID uuid) {
            String device = deviceStore == null ? null : deviceStore.deviceOf(uuid);
            return device == null || device.isBlank() ? Optional.empty() : Optional.of(device);
        }

        @Override
        public CompletableFuture<Classification> scan(Player player) {
            return AntiScopePlugin.this.scan(player, true);
        }

        @Override
        public Classification classifyNow(Player player) {
            ClientSession session = sessions.get(player.getUniqueId());
            if (session == null) {
                return null;
            }
            return ClientClassifier.classify(session.snapshot(currentTick()), keys, modPolicy,
                    BrandPolicy.from(config().probes().brand()));
        }

        @Override
        public Optional<PlayerProfile> statistics(UUID uuid) {
            return stats == null ? Optional.empty() : stats.profile(uuid);
        }

        @Override
        public Optional<PlayerProfile> statisticsByName(String name) {
            return stats == null ? Optional.empty() : stats.findByName(name);
        }

        @Override
        public Optional<UUID> accountIdByName(String name) {
            return stats == null ? Optional.empty() : stats.accountIdByName(name);
        }

        @Override
        public AccountChain chain(UUID uuid) {
            return stats == null ? new AccountChain(uuid, "", null, "", List.of(), Set.of(), Set.of())
                    : stats.chain(uuid);
        }

        @Override
        public AccountChain chainByDevice(String deviceId) {
            return stats == null ? new AccountChain(null, "", null, "", List.of(), Set.of(), Set.of())
                    : stats.chainByDevice(deviceId);
        }
    }

    /** Brings device ids from the legacy devices.json into the stats store. */
    private void importKnownDevices() {
        if (deviceStore == null || stats == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<String, DeviceStore.PlayerRecord> entry : deviceStore.players().entrySet()) {
            try {
                UUID uuid = UUID.fromString(entry.getKey());
                DeviceStore.PlayerRecord record = entry.getValue();
                if (record != null && record.device != null) {
                    stats.importDevice(uuid, record.name, record.device,
                            record.updated > 0L ? record.updated : now);
                }
            } catch (IllegalArgumentException ignored) {
                // malformed legacy entry
            }
        }
    }

    /**
     * Copies data from the previous data folders (ClientScope, then AntiHide)
     * the first time AntiScope starts, so an in-place rename keeps keys, mods,
     * device fingerprints, profiles and statistics. Text configs are normalized
     * to the AntiScope command/permission names.
     */
    private void migrateLegacyFolder() {
        File current = getDataFolder();
        File parent = current.getParentFile();
        if (parent == null) {
            return;
        }
        File legacy = null;
        for (String name : List.of("ClientScope", "AntiHide")) {
            File candidate = new File(parent, name);
            if (candidate.isDirectory()) {
                legacy = candidate;
                break;
            }
        }
        if (legacy == null) {
            return;
        }
        try {
            Files.createDirectories(current.toPath());
            for (String name : List.of("config.yml", "keys.yml", "mods.yml", "devices.json",
                    "device-bans.json", "messages.yml", "messages_ru_RU.yml")) {
                Path from = legacy.toPath().resolve(name);
                Path to = current.toPath().resolve(name);
                if (Files.isRegularFile(from) && !Files.exists(to)) {
                    Files.copy(from, to);
                }
            }
            for (String name : List.of("config.yml", "keys.yml", "mods.yml",
                    "messages.yml", "messages_ru_RU.yml")) {
                Path file = current.toPath().resolve(name);
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                String text = Files.readString(file, StandardCharsets.UTF_8);
                String updated = text.replace("AntiHide", "AntiScope")
                        .replace("ClientScope", "AntiScope")
                        .replace("clientscope", "antiscope")
                        .replace("antihide", "antiscope");
                if (!updated.equals(text)) {
                    Files.writeString(file, updated, StandardCharsets.UTF_8);
                }
            }
            copyLegacyDirectory(legacy.toPath().resolve("profiles"), current.toPath().resolve("profiles"));
            copyLegacyDirectory(legacy.toPath().resolve("stats"), current.toPath().resolve("stats"));
        } catch (IOException error) {
            getLogger().warning("Could not migrate legacy data from " + legacy + ": " + error.getMessage());
        }
    }

    private static void copyLegacyDirectory(Path sourceRoot, Path targetRoot) throws IOException {
        if (!Files.isDirectory(sourceRoot) || Files.exists(targetRoot)) {
            return;
        }
        try (var walk = Files.walk(sourceRoot)) {
            for (Path source : walk.toList()) {
                Path target = targetRoot.resolve(sourceRoot.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else if (!Files.exists(target)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target);
                }
            }
        }
    }

    public PlayerStatsStore stats() {
        return stats;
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
            json.append("  \"packDownloadMissing\": ").append(snapshot.packDownloadMissing()).append(",\n");
            json.append("  \"channels\": ").append(jsonArray(snapshot.channelList())).append(",\n");
            json.append("  \"knownPacks\": ").append(jsonArray(snapshot.modPacks())).append(",\n");
            json.append("  \"passiveMods\": ").append(jsonArray(snapshot.passiveModList())).append(",\n");
            json.append("  \"channelViolations\": ").append(jsonArray(
                    snapshot.channelViolations().stream().sorted().toList())).append(",\n");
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
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    public AntiScopeConfig config() {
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

    public AntiScopeApi api() {
        return api;
    }
}
