package dev.serverdev.antiscope.probe;

import dev.serverdev.antiscope.config.AntiScopeConfig;
import dev.serverdev.antiscope.eval.BrandPolicy;
import dev.serverdev.antiscope.eval.Classification;
import dev.serverdev.antiscope.eval.ClientClassifier;
import dev.serverdev.antiscope.keys.KeyCatalog;
import dev.serverdev.antiscope.keys.ProbeKey;
import dev.serverdev.antiscope.policy.ModPolicy;
import dev.serverdev.antiscope.probe.sign.SignBatch;
import dev.serverdev.antiscope.probe.sign.SignResponseEvaluator;
import dev.serverdev.antiscope.session.ClientSession;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Drives one player's probe sequence: sign batches, an optional anvil batch when the sign probe was
 * blocked, then the classification. All timing is expressed in server ticks and injected through
 * {@link #onTick(long)}, so the whole state machine is testable without a server.
 */
public final class ProbeOrchestrator {

    /** Sends the actual packets; the Bukkit implementation lives in {@code SignProbeService}. */
    public interface Transport {
        boolean sendSign(UUID uuid, List<ProbeKey> keys, long nowTick);

        /**
         * Re-sends the timed-out batch with the same position, nonce and fallbacks and a fresh
         * deadline; returns true when it was sent.
         */
        boolean resendSign(UUID uuid, long nowTick);

        /** True when the in-flight sign batch passed its deadline without a reply. */
        boolean pollSignTimeout(UUID uuid, long nowTick);

        void cancelSign(UUID uuid);

        boolean sendAnvil(UUID uuid, List<ProbeKey> keys, long nowTick);
    }

    private enum Phase {
        WAITING, SIGN, ANVIL, DONE
    }

    private static final class Run {
        final ClientSession session;
        final Deque<List<ProbeKey>> batches;
        Phase phase = Phase.WAITING;
        List<ProbeKey> current;
        boolean retried;
        boolean signBlocked;
        long nextActionTick;
        long anvilDeadline;

        Run(ClientSession session, Deque<List<ProbeKey>> batches) {
            this.session = session;
            this.batches = batches;
        }
    }

    private final AntiScopeConfig config;
    private final KeyCatalog catalog;
    private final Transport transport;
    private final BiConsumer<ClientSession, Classification> onClassified;
    private final java.util.function.Supplier<ModPolicy> policy;
    private final BrandPolicy brandPolicy;
    private final Map<UUID, Run> runs = new LinkedHashMap<>();
    private final Deque<Run> waiting = new ArrayDeque<>();

    public ProbeOrchestrator(AntiScopeConfig config, KeyCatalog catalog, Transport transport,
                             BiConsumer<ClientSession, Classification> onClassified) {
        this(config, catalog, transport, onClassified, ModPolicy::empty);
    }

    public ProbeOrchestrator(AntiScopeConfig config, KeyCatalog catalog, Transport transport,
                             BiConsumer<ClientSession, Classification> onClassified,
                             java.util.function.Supplier<ModPolicy> policy) {
        this.config = config;
        this.catalog = catalog;
        this.transport = transport;
        this.onClassified = onClassified;
        this.policy = policy;
        this.brandPolicy = BrandPolicy.from(config.probes().brand());
    }

    public void begin(ClientSession session, long nowTick) {
        begin(session, nowTick, true);
    }

    /**
     * Starts the probe sequence.
     *
     * @param join true for a normal player join, false for a manual scan. A
     *             join respects {@code probes.sign.on-join}; a manual scan only
     *             respects the global {@code probes.sign.enabled}.
     */
    public void begin(ClientSession session, long nowTick, boolean join) {
        if (runs.containsKey(session.uuid())) {
            return;
        }
        boolean signEnabled = config.probes().sign().enabled()
                && (!join || config.probes().sign().onJoin());
        boolean includeControl = signEnabled;
        List<List<ProbeKey>> plan = signEnabled
                ? ProbePlan.build(catalog, config.probes().sign().maxKeys(),
                        config.probes().sign().keysPerSign(), config.probes().sign().controlKey(), includeControl)
                : List.of();
        Run run = new Run(session, new ArrayDeque<>(plan));
        runs.put(session.uuid(), run);
        waiting.add(run);
        tryStart(nowTick);
    }

    public void onTick(long nowTick) {
        tryStart(nowTick);
        List<Run> finished = new ArrayList<>();
        for (Run run : runs.values()) {
            if (run.phase == Phase.DONE || run.phase == Phase.WAITING) {
                continue;
            }
            if (nowTick < run.nextActionTick) {
                continue;
            }
            switch (run.phase) {
                case SIGN -> advanceSign(run, nowTick);
                case ANVIL -> {
                    if (nowTick > run.anvilDeadline) {
                        finish(run, nowTick);
                    }
                }
                default -> {
                }
            }
            if (run.phase == Phase.DONE) {
                finished.add(run);
            }
        }
        for (Run run : finished) {
            runs.remove(run.session.uuid());
            tryStart(nowTick);
        }
    }

    private void advanceSign(Run run, long nowTick) {
        if (run.current != null) {
            if (!transport.pollSignTimeout(run.session.uuid(), nowTick)) {
                return;
            }
            if (config.probes().sign().retryOnNoReply() && !run.retried
                    && transport.resendSign(run.session.uuid(), nowTick)) {
                run.retried = true;
                return;
            }
            markNoReply(run, nowTick);
        }
        List<ProbeKey> next = run.batches.poll();
        if (next == null) {
            afterSign(run, nowTick);
            return;
        }
        run.current = next;
        if (!transport.sendSign(run.session.uuid(), next, nowTick)) {
            run.current = null;
            run.signBlocked = true;
            run.nextActionTick = nowTick + config.evaluation().interBatchTicks();
            return;
        }
        run.retried = false;
    }

    private void afterSign(Run run, long nowTick) {
        if (run.signBlocked && config.probes().anvil().enabled()) {
            int max = Math.min(config.probes().anvil().maxKeys(), catalog.enabled().size());
            if (max > 0 && transport.sendAnvil(run.session.uuid(),
                    catalog.enabled().subList(0, max), nowTick)) {
                run.phase = Phase.ANVIL;
                run.anvilDeadline = nowTick + config.probes().anvil().timeoutTicks();
                return;
            }
        }
        finish(run, nowTick);
    }

    /** Called from the sign listener on the main thread when a reply matched the batch in flight. */
    public void onSignReply(UUID uuid, SignBatch batch, String[] lines, long nowTick) {
        Run run = runs.get(uuid);
        if (run == null || run.phase != Phase.SIGN) {
            return;
        }
        String controlReply = null;
        int controlIndex = -1;
        for (int i = 0; i < batch.keys().size(); i++) {
            if (batch.keys().get(i).id().equals(config.probes().sign().controlKey())) {
                controlIndex = i;
            }
        }
        if (controlIndex >= 0 && controlIndex < lines.length) {
            String raw = lines[controlIndex] == null ? "" : lines[controlIndex].strip();
            if (!raw.isEmpty() && raw.equalsIgnoreCase(config.probes().sign().controlKey())) {
                controlReply = raw;
            }
        }
        List<KeyObservation> raw = SignResponseEvaluator.evaluate(batch, lines, controlReply, nowTick);
        boolean packLoaded = run.session.packState() == dev.serverdev.antiscope.session.PackState.LOADED;
        for (int i = 0; i < raw.size(); i++) {
            KeyObservation observation = raw.get(i);
            SignalKind kind = observation.kind();
            if (kind != SignalKind.FILTERED_CONTROL) {
                String fallback = i < batch.fallbacks().size() ? batch.fallbacks().get(i) : "";
                kind = dev.serverdev.antiscope.probe.pack.PackReplyClassifier.classify(
                        observation.key(), observation.reply(), fallback, packLoaded);
            }
            run.session.record(new KeyObservation(observation.key(), kind, observation.reply(), nowTick));
        }
        run.session.incrementProbedBatches();
        run.current = null;
        run.nextActionTick = nowTick + config.evaluation().interBatchTicks();
    }

    public void onAnvilReply(UUID uuid, Map<String, SignalKind> results, long nowTick) {
        Run run = runs.get(uuid);
        if (run == null || run.phase != Phase.ANVIL) {
            return;
        }
        for (Map.Entry<String, SignalKind> entry : results.entrySet()) {
            ProbeKey key = catalog.byId(entry.getKey());
            if (key != null) {
                run.session.record(new KeyObservation(key, entry.getValue(), "", nowTick));
            }
        }
        finish(run, nowTick);
    }

    private void markNoReply(Run run, long nowTick) {
        if (run.current == null) {
            return;
        }
        for (ProbeKey key : run.current) {
            run.session.record(new KeyObservation(key, SignalKind.NO_REPLY, "", nowTick));
        }
        transport.cancelSign(run.session.uuid());
        run.current = null;
        run.signBlocked = true;
        run.nextActionTick = nowTick + config.evaluation().interBatchTicks();
    }

    private void finish(Run run, long nowTick) {
        if (run.phase == Phase.DONE) {
            return;
        }
        run.phase = Phase.DONE;
        ClientSession session = run.session;
        Classification classification = ClientClassifier.classify(session.snapshot(nowTick), catalog,
                policy.get(), brandPolicy);
        onClassified.accept(session, classification);
    }

    private void tryStart(long nowTick) {
        while (!waiting.isEmpty()
                && activeCount() < config.evaluation().maxConcurrentPlayers()) {
            Run run = waiting.poll();
            run.phase = Phase.SIGN;
            run.nextActionTick = nowTick;
            runs.put(run.session.uuid(), run);
            advanceSign(run, nowTick);
            if (run.phase == Phase.DONE) {
                runs.remove(run.session.uuid());
            }
        }
    }

    private int activeCount() {
        return (int) runs.values().stream()
                .filter(run -> run.phase == Phase.SIGN || run.phase == Phase.ANVIL)
                .count();
    }

    public boolean isRunning(UUID uuid) {
        Run run = runs.get(uuid);
        return run != null && (run.phase == Phase.SIGN || run.phase == Phase.ANVIL);
    }

    public void forget(UUID uuid) {
        Run run = runs.remove(uuid);
        if (run != null) {
            waiting.remove(run);
            if (run.current != null) {
                transport.cancelSign(uuid);
            }
        }
    }
}