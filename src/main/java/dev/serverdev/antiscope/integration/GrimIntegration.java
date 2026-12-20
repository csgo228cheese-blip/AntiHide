package dev.serverdev.antiscope.integration;

import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.Evidence;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Optional AntiCheat integration: confirmed AntiScope results become one violation on the
 * {@code antiscope} check, so AntiCheat owns alerts, VL, history and punishments. Without the
 * external-check API the integration stays inactive and AntiScope keeps its own alerts.
 */
public final class GrimIntegration implements Listener {

    public static final String PLUGIN_NAME = "AntiCheat";
    public static final String LEGACY_PLUGIN_NAME = "GrimAC";

    private final Plugin plugin;
    private volatile GrimBridge bridge;
    private volatile boolean warnedUnsupported;
    private volatile String target = PLUGIN_NAME;
    private volatile boolean enabled = true;
    private volatile boolean suppressNative;

    public GrimIntegration(Plugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void reload(boolean enabled, boolean suppressNativeAlerts) {
        this.enabled = enabled;
        this.suppressNative = suppressNativeAlerts;
        if (!enabled) {
            shutdown();
            return;
        }
        if (bridge != null && bridge.isActive()) {
            return;
        }
        activate();
    }

    private synchronized void activate() {
        Plugin anticheat = resolvePlugin();
        if (anticheat == null) {
            return;
        }
        target = anticheat.getName();
        GrimBridge candidate = new GrimBridge(anticheat.getClass().getClassLoader(), plugin.getLogger());
        try {
            if (!candidate.activate(GrimCheck.INSTANCE)) {
                logUnsupportedOnce();
                return;
            }
        } catch (ClassNotFoundException | NoSuchMethodException error) {
            logUnsupportedOnce();
            return;
        } catch (IllegalStateException error) {
            plugin.getLogger().info(target + " API is not initialised yet; the integration will retry on the"
                    + " next reload or " + target + " enable event.");
            return;
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().log(Level.WARNING, target + " integration could not be activated: "
                    + error.getMessage(), error);
            return;
        }

        bridge = candidate;
        warnedUnsupported = false;
        plugin.getLogger().info(target + " integration enabled: check '" + GrimCheck.INSTANCE.id()
                + "' (" + GrimCheck.INSTANCE.name() + "). Add a group with checks: ["
                + GrimCheck.INSTANCE.name() + "] to " + target + "'s punishments.yml to enable punishment"
                + " commands.");
    }

    private static Plugin resolvePlugin() {
        Plugin anticheat = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        return anticheat != null ? anticheat : Bukkit.getPluginManager().getPlugin(LEGACY_PLUGIN_NAME);
    }

    private static boolean isAnticheatPlugin(String name) {
        return name.equalsIgnoreCase(PLUGIN_NAME) || name.equalsIgnoreCase(LEGACY_PLUGIN_NAME);
    }

    private void logUnsupportedOnce() {
        if (warnedUnsupported) {
            return;
        }
        warnedUnsupported = true;
        plugin.getLogger().info(target + " is installed but does not expose the external-check API; "
                + "AntiScope keeps using its own alerts. Install the ServerDev AntiCheat build to forward"
                + " detections to " + target + ".");
    }

    /** Forwards one confirmed result. Returns 1 when AntiCheat accepted it. */
    public int forward(UUID uuid, Classification classification) {
        GrimBridge active = bridge;
        if (active == null || !active.isActive() || classification == null) {
            return 0;
        }
        return active.flag(uuid, GrimCheck.INSTANCE.id(), verbose(classification)) ? 1 : 0;
    }

    static String verbose(Classification classification) {
        String evidence = classification.evidence().stream()
                .map(item -> item.kind() + ":" + item.detail())
                .collect(Collectors.joining(", "));
        String suffix = String.format(Locale.ROOT, " [class %s, mods %s, score %d]",
                classification.clientClass(), classification.mods(), classification.score());
        int budget = Math.max(0, GrimBridge.MAX_VERBOSE - suffix.length());
        if (evidence.length() > budget) {
            evidence = evidence.substring(0, budget);
        }
        return evidence + suffix;
    }

    public boolean isActive() {
        GrimBridge active = bridge;
        return active != null && active.isActive();
    }

    public boolean suppressesNativeAlerts() {
        return isActive() && suppressNative;
    }

    /** {@code active}, {@code unavailable} or {@code disabled}; used by /antiscope status. */
    public String status() {
        if (!enabled) {
            return "disabled";
        }
        return isActive() ? "active" : "unavailable";
    }

    public synchronized void shutdown() {
        GrimBridge active = bridge;
        bridge = null;
        if (active != null) {
            active.deactivate();
            plugin.getLogger().info(target + " integration disabled: external check unregistered.");
        }
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (isAnticheatPlugin(event.getPlugin().getName()) && enabled) {
            warnedUnsupported = false;
            activate();
        }
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (isAnticheatPlugin(event.getPlugin().getName())) {
            shutdown();
        }
    }
}