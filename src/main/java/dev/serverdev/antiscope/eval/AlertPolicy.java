package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.config.AntiScopeConfig;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides what a classification is allowed to do: alert, forward to AntiCheat, punish.
 *
 * <p>Punishment is opt-in and only ever applies to {@link ClientClass#CONFIRMED_CHEAT}. Evasion
 * (a translation filter) and suspicious results are never forwarded or punished: they are
 * privacy signals and no-reply noise, not proof of cheating.</p>
 */
public final class AlertPolicy {

    public record Decision(boolean alert, boolean forward, boolean punish, String detail) {
    }

    private final AntiScopeConfig.Scoring config;
    private final Map<UUID, Long> lastAlert = new ConcurrentHashMap<>();

    public AlertPolicy(AntiScopeConfig.Scoring config) {
        this.config = config;
    }

    public Decision decide(Classification classification, UUID uuid, long nowMillis) {
        ClientClass clientClass = classification.clientClass();
        boolean alert;
        boolean forward;
        boolean punish = false;
        switch (clientClass) {
            case CONFIRMED_CHEAT -> {
                alert = true;
                forward = true;
                punish = config.punishEnabled();
            }
            case CONFIRMED_MOD -> {
                alert = true;
                forward = true;
            }
            case EVASION -> {
                alert = true;
                forward = false;
            }
            case SUSPICIOUS -> {
                alert = config.alertSuspicious();
                forward = false;
            }
            default -> {
                alert = false;
                forward = false;
            }
        }
        if (alert && !cooldownElapsed(uuid, nowMillis)) {
            alert = false;
            forward = false;
            punish = false;
        }
        if (alert) {
            lastAlert.put(uuid, nowMillis);
        }
        return new Decision(alert, forward, punish, classification.detail());
    }

    private boolean cooldownElapsed(UUID uuid, long nowMillis) {
        long cooldownMillis = config.alertCooldownSeconds() * 1000L;
        if (cooldownMillis <= 0) {
            return true;
        }
        Long previous = lastAlert.get(uuid);
        return previous == null || nowMillis - previous >= cooldownMillis;
    }

    public void reset(UUID uuid) {
        lastAlert.remove(uuid);
    }
}