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
import dev.serverdev.antihide.integration.BedrockDetector;
import dev.serverdev.antihide.integration.GrimIntegration;
import dev.serverdev.antihide.keys.KeyCatalog;
import dev.serverdev.antihide.keys.ProbeKey;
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
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
    private PacketListenerCommon packToken;
    private PacketListenerCommon anvilToken;
    private volatile long tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "keys.yml").exists()) {
            saveResource("keys.yml", false);
        }
        messages = new Messages(this);
        reloadConfigs();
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
        signService = new SignProbeService(this);
        signListener = new SignProbeListener(this, signService, this::onSignReply);
        passiveListener = new PassiveListener(sessions, config().probes().brand().enabled(),
                config().probes().knownPacks().enabled());
        packShim = new PackShimService(this, sessions, config());
        anvil = new AnvilProbeService(this);
        orchestrator = new ProbeOrchestrator(config(), keys, new Transport(), this::onClassified);
        alertPolicy = new AlertPolicy(config().scoring());
        grim.reload(config().integrations().grim().enabled(),
                config().integrations().grim().suppressNativeAlerts());

        signToken = PacketEvents.getAPI().getEventManager().registerListener(signListener, PacketListenerPriority.NORMAL);
        passiveToken = PacketEvents.getAPI().getEventManager().registerListener(passiveListener, PacketListenerPriority.NORMAL);
        packToken = PacketEvents.getAPI().getEventManager().registerListener(packShim, PacketListenerPriority.NORMAL);
        anvilToken = PacketEvents.getAPI().getEventManager().registerListener(anvil, PacketListenerPriority.NORMAL);
        return true;
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
        unregister(signToken);
        unregister(passiveToken);
        unregister(packToken);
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
        if (decision.punish()) {
            String command = config().scoring().punishCommand().replace("%player%", session.name());
            getServer().getScheduler().runTask(this,
                    () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
        }
        if (config().debug().dumpProfiles()) {
            dumpProfile(session.uuid(), session.name());
        }
        getServer().getScheduler().runTask(this, () -> {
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
        orchestrator = new ProbeOrchestrator(config(), keys, new Transport(), this::onClassified);
        alertPolicy = new AlertPolicy(config().scoring());
        unregister(packToken);
        if (packShim != null) {
            packShim.stop();
        }
        packShim = new PackShimService(this, sessions, config());
        packToken = PacketEvents.getAPI().getEventManager().registerListener(packShim, PacketListenerPriority.NORMAL);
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
            return ClientClassifier.classify(session.snapshot(currentTick()), keys);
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

    public List<String> describeConfig() {
        return List.of(String.format(Locale.ROOT, "keys=%d pack=%s", keys.enabledCount(),
                config().probes().pack().mode()));
    }
}