package net.modfingerprint.detection;

import net.modfingerprint.check.CheckSession;

import java.util.List;

/**
 * Pure function: given a check outcome, decide which {@link Severity} it falls under.
 * <p>The subtype-to-severity table is intentionally not user-editable — operators tune
 * behavior via {@code config.actions.bySeverity} (severity-to-action), which is
 * configurable. The mapping here is the single source of truth for what each subtype
 * <em>means</em>.
 *
 * <p><b>Table:</b>
 * <pre>
 *   any session, CLEAN                              → CLEAN
 *   any session, TIMEOUT                            → SUSPICIOUS
 *   NORMAL,      DETECTED, hits contain "match"     → CONFIRMED_MOD
 *   PACK_SHIM,   DETECTED, hits contain "mod-label" → CONFIRMED_MOD  (wins over bypass)
 *   PACK_SHIM,   DETECTED, hits contain "translation-interceptor" only → EVASION
 *   PACK_SHIM,   DETECTED, hits contain "pack-bypass" only            → SUSPICIOUS
 *   gate-only path (no session, pack failed to load)                  → SUSPICIOUS
 * </pre>
 */
public final class Classifier {

    private Classifier() {}

    public static Severity classify(CheckSession.Kind kind,
                                    CheckSession.Result result,
                                    List<DetectionHit> hits) {
        if (result == CheckSession.Result.CLEAN) return Severity.CLEAN;
        if (result == CheckSession.Result.TIMEOUT) return Severity.SUSPICIOUS;
        if (result == CheckSession.Result.PENDING) return Severity.CLEAN;
        if (hits == null || hits.isEmpty()) return Severity.CLEAN;

        boolean hasMatch = hits.stream().anyMatch(h -> "match".equals(h.subtype()));
        if (hasMatch) return Severity.CONFIRMED_MOD;

        boolean hasModLabel = hits.stream().anyMatch(h -> "mod-label".equals(h.subtype()));
        if (hasModLabel) return Severity.CONFIRMED_MOD;

        boolean hasInterceptor = hits.stream().anyMatch(h -> "translation-interceptor".equals(h.subtype()));
        if (hasInterceptor) return Severity.EVASION;

        boolean hasBypass = hits.stream().anyMatch(h -> "pack-bypass".equals(h.subtype()));
        if (hasBypass) return Severity.SUSPICIOUS;

        return Severity.CLEAN;
    }

    /**
     * Severity for the {@code JoinScheduler} pack-status gate path, where there is no
     * {@link CheckSession} at all — the forced pack never reached
     * {@code SUCCESSFULLY_LOADED} within the configured window, or the client declined
     * the pack outright.
     */
    public static Severity classifyGateBypass() {
        return Severity.SUSPICIOUS;
    }
}
