package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.DefenderMode;

/**
 * Decides whether a classification carries a defender / anti-detection signal and which action
 * the {@code defender} config applies to it.
 *
 * <p>Hard signals (translation filter, pack spoof, known defender evidence) trigger the configured
 * action. A sign probe with no valid reply only triggers when {@code defender.no-reply} is on, and
 * a declined/failed pack only when {@code defender.pack-bypass} is on.</p>
 */
public final class DefenderPolicy {

    public record Decision(boolean triggered, DefenderMode mode, String reason, String banDuration,
                           String trigger) {
    }

    private DefenderPolicy() {
    }

    public static Decision decide(AntiScopeConfig.Defender config, Classification classification) {
        if (config == null || classification == null || config.mode() == DefenderMode.OFF) {
            return new Decision(false, DefenderMode.OFF, "", "", "");
        }
        String trigger = trigger(config, classification);
        if (trigger == null) {
            return new Decision(false, DefenderMode.OFF, config.reason(), config.banDuration(), "");
        }
        return new Decision(true, config.mode(), config.reason(), config.banDuration(), trigger);
    }

    private static String trigger(AntiScopeConfig.Defender config, Classification classification) {
        boolean signBlocked = false;
        for (Evidence evidence : classification.evidence()) {
            String kind = evidence.kind();
            String detail = evidence.detail();
            if ("filter".equals(kind)) {
                return "filter:" + detail;
            }
            if ("defender".equals(kind)) {
                if ("sign-blocked".equals(detail)) {
                    signBlocked = true;
                    continue;
                }
                return "defender:" + detail;
            }
            if (config.packBypass() && "pack".equals(kind)
                    && ("bypassed".equals(detail) || "failed".equals(detail))) {
                return "pack:" + detail;
            }
        }
        if (signBlocked && config.noReply()) {
            return "defender:sign-blocked";
        }
        return null;
    }
}
