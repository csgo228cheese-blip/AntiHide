package dev.serverdev.antiscope.eval;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.DefenderMode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefenderPolicyTest {

    private static AntiScopeConfig.Defender config(DefenderMode mode, boolean noReply, boolean packBypass) {
        return new AntiScopeConfig.Defender(mode, "30d", "Remove defender mods", noReply, packBypass);
    }

    private static Classification classification(ClientClass clientClass, Evidence... evidence) {
        return new Classification(clientClass, List.of(evidence), Set.of(), 10, "test");
    }

    @Test
    void translationFilterTriggersKick() {
        Classification c = classification(ClientClass.EVASION, new Evidence("filter", "key.x=RAW_KEY", 5));

        DefenderPolicy.Decision decision = DefenderPolicy.decide(config(DefenderMode.KICK, true, true), c);

        assertTrue(decision.triggered());
        assertEquals(DefenderMode.KICK, decision.mode());
        assertEquals("Remove defender mods", decision.reason());
        assertTrue(decision.trigger().startsWith("filter:"));
    }

    @Test
    void packSpoofTriggersEvenWhenOptionalFlagsAreOff() {
        Classification c = classification(ClientClass.EVASION, new Evidence("defender", "pack-spoofed", 5));

        DefenderPolicy.Decision decision = DefenderPolicy.decide(config(DefenderMode.BAN, false, false), c);

        assertTrue(decision.triggered());
        assertEquals(DefenderMode.BAN, decision.mode());
        assertEquals("30d", decision.banDuration());
        assertEquals("defender:pack-spoofed", decision.trigger());
    }

    @Test
    void signBlockedRespectsNoReplyFlag() {
        Classification c = classification(ClientClass.EVASION, new Evidence("defender", "sign-blocked", 5));

        assertTrue(DefenderPolicy.decide(config(DefenderMode.KICK, true, true), c).triggered());
        assertFalse(DefenderPolicy.decide(config(DefenderMode.KICK, false, true), c).triggered());
    }

    @Test
    void packBypassRespectsPackBypassFlag() {
        Classification c = classification(ClientClass.SUSPICIOUS, new Evidence("pack", "bypassed", 2));

        DefenderPolicy.Decision decision = DefenderPolicy.decide(config(DefenderMode.KICK, true, true), c);
        assertTrue(decision.triggered());
        assertEquals("pack:bypassed", decision.trigger());

        assertFalse(DefenderPolicy.decide(config(DefenderMode.KICK, true, false), c).triggered());
    }

    @Test
    void cleanAndUnrelatedSuspiciousDoNotTrigger() {
        assertFalse(DefenderPolicy.decide(config(DefenderMode.KICK, true, true),
                classification(ClientClass.CLEAN)).triggered());
        assertFalse(DefenderPolicy.decide(config(DefenderMode.KICK, true, true),
                classification(ClientClass.SUSPICIOUS, new Evidence("brand", "vanilla", 2))).triggered());
    }

    @Test
    void offModeNeverTriggers() {
        Classification c = classification(ClientClass.EVASION, new Evidence("filter", "x=RAW_KEY", 5));

        assertFalse(DefenderPolicy.decide(config(DefenderMode.OFF, true, true), c).triggered());
    }
}
