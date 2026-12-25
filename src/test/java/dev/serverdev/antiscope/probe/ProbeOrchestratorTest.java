package dev.serverdev.antiscope.probe;

import com.github.retrooper.packetevents.util.Vector3i;
import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.config.ConfigLoader;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.ClientClass;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.probe.sign.SignBatch;
import dev.serverdev.antiscope.session.ClientSession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProbeOrchestratorTest {

    private static final class FakeTransport implements ProbeOrchestrator.Transport {
        final List<List<ProbeKey>> batches = new ArrayList<>();
        final Set<UUID> pending = new HashSet<>();
        boolean timeout;
        int anvilCalls;
        int resends;

        @Override
        public boolean sendSign(UUID uuid, List<ProbeKey> keys, long nowTick) {
            batches.add(List.copyOf(keys));
            pending.add(uuid);
            return true;
        }

        @Override
        public boolean resendSign(UUID uuid, long nowTick) {
            resends++;
            pending.add(uuid);
            return true;
        }

        @Override
        public boolean pollSignTimeout(UUID uuid, long nowTick) {
            return timeout && pending.remove(uuid);
        }

        @Override
        public void cancelSign(UUID uuid) {
            pending.remove(uuid);
        }

        @Override
        public boolean sendAnvil(UUID uuid, List<ProbeKey> keys, long nowTick) {
            anvilCalls++;
            return true;
        }
    }

    private static AntiScopeConfig config(int maxConcurrent, boolean anvil, boolean retry, int maxKeys) {
        return config(maxConcurrent, anvil, retry, maxKeys, true);
    }

    private static AntiScopeConfig config(int maxConcurrent, boolean anvil, boolean retry, int maxKeys,
                                          boolean signOnJoin) {
        AntiScopeConfig base = ConfigLoader.defaults();
        AntiScopeConfig.Sign sign = new AntiScopeConfig.Sign(true, signOnJoin, 3, 40, retry,
                base.probes().sign().wrap(), "key.forward", maxKeys, -3);
        AntiScopeConfig.Anvil anvilConfig = new AntiScopeConfig.Anvil(anvil, true, 40, 3);
        AntiScopeConfig.Evaluation evaluation = new AntiScopeConfig.Evaluation(40, 2, maxConcurrent, 16.0,
                true, List.of("CREATIVE", "SPECTATOR"), 2);
        AntiScopeConfig.Probes probes = new AntiScopeConfig.Probes(sign, anvilConfig, base.probes().pack(),
                base.probes().localhost(), base.probes().knownPacks(), base.probes().modChannels(),
                base.probes().brand(), base.probes().stealth());
        return new AntiScopeConfig(true, evaluation, probes, base.fingerprint(), base.scoring(),
                base.integrations(), base.alerts(), base.debug(), base.defender(), List.of());
    }

    private static SignBatch replyBatch(List<ProbeKey> keys, String nonce) {
        return new SignBatch(new Vector3i(0, 60, 0), keys, nonce,
                keys.stream().map(k -> "fb").toList(), 100);
    }

    private static void replyAll(ProbeOrchestrator orchestrator, FakeTransport transport, ClientSession session,
                                 long nowTick, String nonce) {
        List<ProbeKey> keys = transport.batches.get(transport.batches.size() - 1);
        String[] lines = new String[4];
        for (int i = 0; i < keys.size(); i++) {
            lines[i] = keys.get(i).mod().equals("control") ? "W" : "fb";
        }
        lines[3] = nonce;
        orchestrator.onSignReply(session.uuid(), replyBatch(keys, nonce), lines, nowTick);
    }

    @Test
    void advancesAfterReply() {
        FakeTransport transport = new FakeTransport();
        List<Classification> results = new ArrayList<>();
        ProbeOrchestrator orchestrator = new ProbeOrchestrator(config(8, false, false, 6),
                KeyCatalog.builtIn(), transport, (s, c) -> results.add(c));
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 0);

        orchestrator.begin(session, 0);
        orchestrator.onTick(0);
        assertEquals(1, transport.batches.size());

        replyAll(orchestrator, transport, session, 0, "nonce1234");
        orchestrator.onTick(1);
        assertEquals(1, transport.batches.size());

        orchestrator.onTick(2);
        assertEquals(2, transport.batches.size());

        replyAll(orchestrator, transport, session, 2, "nonce1234");
        orchestrator.onTick(4);
        assertEquals(1, results.size());
        assertEquals(ClientClass.CLEAN, results.get(0).clientClass());
    }

    @Test
    void joinCanSkipSignWhileManualScanStillProbes() {
        FakeTransport transport = new FakeTransport();
        List<Classification> results = new ArrayList<>();
        ProbeOrchestrator orchestrator = new ProbeOrchestrator(config(8, false, false, 6, false),
                KeyCatalog.builtIn(), transport, (s, c) -> results.add(c));
        ClientSession joinSession = new ClientSession(UUID.randomUUID(), "Join", 0);

        orchestrator.begin(joinSession, 0, true);
        assertEquals(0, transport.batches.size(), "join must not send a sign batch");
        assertEquals(1, results.size(), "join still classifies without the sign probe");

        ClientSession manualSession = new ClientSession(UUID.randomUUID(), "Manual", 0);
        orchestrator.begin(manualSession, 0, false);
        assertEquals(1, transport.batches.size(), "manual scan still uses the sign probe");
    }

    @Test
    void timeoutClosesBatchAndMarksNoReply() {
        FakeTransport transport = new FakeTransport();
        transport.timeout = true;
        List<Classification> results = new ArrayList<>();
        ProbeOrchestrator orchestrator = new ProbeOrchestrator(config(8, false, true, 3),
                KeyCatalog.builtIn(), transport, (s, c) -> results.add(c));
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 0);

        orchestrator.begin(session, 0);
        assertEquals(1, transport.batches.size());

        orchestrator.onTick(41);
        assertEquals(1, transport.batches.size(), "retry resends the same batch instead of a new one");
        assertEquals(1, transport.resends, "one retry resend is sent");

        orchestrator.onTick(82);
        assertEquals(1, transport.resends, "only one resend per batch");
        assertEquals(1, results.size());
        assertEquals(ClientClass.SUSPICIOUS, results.get(0).clientClass());
        assertTrue(session.observations().values().stream()
                .anyMatch(o -> o.kind() == SignalKind.NO_REPLY));
    }

    @Test
    void respectsMaxConcurrentPlayers() {
        FakeTransport transport = new FakeTransport();
        ProbeOrchestrator orchestrator = new ProbeOrchestrator(config(1, false, false, 1),
                KeyCatalog.builtIn(), transport, (s, c) -> { });
        ClientSession first = new ClientSession(UUID.randomUUID(), "First", 0);
        ClientSession second = new ClientSession(UUID.randomUUID(), "Second", 0);

        orchestrator.begin(first, 0);
        orchestrator.begin(second, 0);
        orchestrator.onTick(0);
        assertEquals(1, transport.batches.size());

        replyAll(orchestrator, transport, first, 0, "nonce1234");
        orchestrator.onTick(2);
        assertEquals(2, transport.batches.size());
        assertTrue(orchestrator.isRunning(second.uuid()));
    }

    @Test
    void anvilOnlyAfterBlockedSign() {
        FakeTransport clean = new FakeTransport();
        ProbeOrchestrator cleanOrchestrator = new ProbeOrchestrator(config(8, true, false, 3),
                KeyCatalog.builtIn(), clean, (s, c) -> { });
        ClientSession cleanSession = new ClientSession(UUID.randomUUID(), "Clean", 0);
        cleanOrchestrator.begin(cleanSession, 0);
        cleanOrchestrator.onTick(0);
        replyAll(cleanOrchestrator, clean, cleanSession, 0, "nonce1234");
        cleanOrchestrator.onTick(2);
        assertEquals(0, clean.anvilCalls);

        FakeTransport blocked = new FakeTransport();
        blocked.timeout = true;
        List<Classification> results = new ArrayList<>();
        ProbeOrchestrator blockedOrchestrator = new ProbeOrchestrator(config(8, true, false, 3),
                KeyCatalog.builtIn(), blocked, (s, c) -> results.add(c));
        ClientSession blockedSession = new ClientSession(UUID.randomUUID(), "Blocked", 0);
        blockedOrchestrator.begin(blockedSession, 0);
        blockedOrchestrator.onTick(0);
        blockedOrchestrator.onTick(41);
        assertEquals(1, blocked.anvilCalls);

        blockedOrchestrator.onAnvilReply(blockedSession.uuid(), java.util.Map.of(), 42);
        assertEquals(1, results.size());
    }

    @Test
    void forgetCancelsThePendingBatch() {
        FakeTransport transport = new FakeTransport();
        ProbeOrchestrator orchestrator = new ProbeOrchestrator(config(8, false, false, 3),
                KeyCatalog.builtIn(), transport, (s, c) -> { });
        ClientSession session = new ClientSession(UUID.randomUUID(), "Steve", 0);

        orchestrator.begin(session, 0);
        orchestrator.onTick(0);
        orchestrator.forget(session.uuid());

        assertTrue(transport.pending.isEmpty());
        assertNotNull(session);
    }
}