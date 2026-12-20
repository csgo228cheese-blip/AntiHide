package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertPolicyTest {

    private static AlertPolicy policy(boolean punish, int cooldownSeconds, boolean alertSuspicious) {
        return new AlertPolicy(new AntiScopeConfig.Scoring(alertSuspicious, cooldownSeconds, punish,
                "kick %player% test"));
    }

    private static Classification classification(ClientClass clientClass) {
        return new Classification(clientClass, List.of(), Set.of(), 1, "detail");
    }

    @Test
    void cleanNeverAlerts() {
        AlertPolicy.Decision decision = policy(false, 0, true)
                .decide(classification(ClientClass.CLEAN), UUID.randomUUID(), 1000);

        assertFalse(decision.alert());
        assertFalse(decision.forward());
        assertFalse(decision.punish());
    }

    @Test
    void evasionNeverPunishedAndNeverForwarded() {
        AlertPolicy.Decision decision = policy(true, 0, true)
                .decide(classification(ClientClass.EVASION), UUID.randomUUID(), 1000);

        assertTrue(decision.alert());
        assertFalse(decision.forward());
        assertFalse(decision.punish());
    }

    @Test
    void confirmedCheatForwardsAndPunishesOnlyWhenOptedIn() {
        UUID uuid = UUID.randomUUID();
        AlertPolicy.Decision off = policy(false, 0, true)
                .decide(classification(ClientClass.CONFIRMED_CHEAT), uuid, 1000);
        assertTrue(off.alert());
        assertTrue(off.forward());
        assertFalse(off.punish());

        AlertPolicy.Decision on = policy(true, 0, true)
                .decide(classification(ClientClass.CONFIRMED_CHEAT), UUID.randomUUID(), 1000);
        assertTrue(on.punish());
    }

    @Test
    void confirmedModNeverPunished() {
        AlertPolicy.Decision decision = policy(true, 0, true)
                .decide(classification(ClientClass.CONFIRMED_MOD), UUID.randomUUID(), 1000);

        assertTrue(decision.alert());
        assertTrue(decision.forward());
        assertFalse(decision.punish());
    }

    @Test
    void cooldownSuppressesSecondAlert() {
        AlertPolicy policy = policy(false, 60, true);
        UUID uuid = UUID.randomUUID();

        assertTrue(policy.decide(classification(ClientClass.CONFIRMED_CHEAT), uuid, 1_000).alert());
        assertFalse(policy.decide(classification(ClientClass.CONFIRMED_CHEAT), uuid, 30_000).alert());
        assertTrue(policy.decide(classification(ClientClass.CONFIRMED_CHEAT), uuid, 61_001).alert());
    }

    @Test
    void suspiciousAlertIsConfigurable() {
        UUID uuid = UUID.randomUUID();
        assertFalse(policy(false, 0, false)
                .decide(classification(ClientClass.SUSPICIOUS), uuid, 1).alert());
        assertTrue(policy(false, 0, true)
                .decide(classification(ClientClass.SUSPICIOUS), UUID.randomUUID(), 1).alert());
    }

    @Test
    void likelyModIsLoggedOnly() {
        AlertPolicy.Decision decision = policy(false, 0, true)
                .decide(classification(ClientClass.LIKELY_MOD), UUID.randomUUID(), 1);

        assertFalse(decision.alert());
        assertFalse(decision.forward());
    }
}