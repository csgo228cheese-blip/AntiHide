# AntiScope architecture

AntiScope is a standalone Paper plugin on PacketEvents. It has three layers that do not share
mutable state beyond the per-player `ClientSession`:

```
PacketEvents (Netty threads)                 Main thread (Bukkit scheduler)
-----------------------------                --------------------------------
PassiveListener  ──► ClientSession.brand     ProbeOrchestrator.onTick()
                     ClientSession.channels     └─ Transport.sendSign() ──► SignProbeService
                     ClientSession.knownPacks   └─ Transport.sendAnvil() ─► AnvilProbeService
PackShimService  ──► ClientSession.pack        └─ on reply/timeout
SignProbeListener ─► cancel + runTask ──────► ProbeOrchestrator.onSignReply()
AnvilProbeService ─► cancel + runTask ──────► ProbeOrchestrator.onAnvilReply()
                                                      │
                                                      ▼
                                            ClientClassifier.classify()
                                                      │
                                                      ▼
                                            AlertPolicy.decide()
                                              ├─ GrimIntegration.forward() (AntiCheat)
                                              ├─ native alert (messages.yml)
                                              ├─ scoring.punish (opt-in)
                                              ├─ profiles/<uuid>.json
                                              └─ PlayerClientClassifiedEvent
```

## Components

| Component | Responsibility |
|---|---|
| `keys/KeyCatalog`, `BuiltInKeys` | The probe keys: built-in catalogue merged with `keys.yml` (user override by id). |
| `probe/ProbePlan` | Splits the catalogue into batches; the control key goes first. |
| `probe/ProbeOrchestrator` | Pure state machine per player: capacity, batches, timeout, retry, optional anvil, classification callback. Timing is injected as server ticks. |
| `probe/sign/SignProbeService` | Sends the phantom sign (BlockChange, BlockEntityData, OpenSignEditor, CloseWindow), remembers the real block and restores it. |
| `probe/sign/SignNbt` | Encodes the four lines as JSON strings (≤1.21.4) or component compounds (≥1.21.5). |
| `probe/sign/SignResponseEvaluator` | Turns the `Update Sign` reply into `KeyObservation`s and detects a filtered control line. |
| `probe/pack/PackBuilder` | Builds the silent probe pack in memory (deterministic bytes, stable SHA-1). |
| `probe/pack/PackHttpServer` | Serves the pack over a random path. |
| `probe/pack/PackShimService` | Pushes the pack, tracks status, times out, removes if configured. |
| `probe/pack/PackReplyClassifier` | Re-interprets sign replies while the pack is loaded (`PACK_SHIM` vs `PACK_LABEL` vs `RAW_KEY`). |
| `probe/pack/LocalhostPackProbe` | Pure logic of the localhost URL probe (LiquidBounce). |
| `fingerprint/CacheFingerprint` | Pure bit-mask logic of the cache fingerprint. |
| `probe/passive/*` | Brand normalisation, `minecraft:register` parsing, known packs, known mod custom payloads (`ModChannels`: SVC/Emotecraft versions and S2C-only direction violations). |
| `eval/ClientClassifier` | Pure classification into `CLEAN … CONFIRMED_CHEAT / EVASION`. |
| `eval/AlertPolicy` | What a class may do (alert / forward / punish), cooldown. |
| `integration/GrimBridge` | Reflection bridge to AntiCheat's `ExternalCheckApi`. |
| `integration/BedrockDetector` | Floodgate API + name/UUID heuristics. |

## Threading

* Packet listeners only copy values into the session (concurrent collections) and cancel the
  reply packets. They never run classification or Bukkit API calls.
* The orchestrator, probe services and alerting run on the main thread via the server scheduler.
* `ClientSession` uses a `ConcurrentHashMap` for observations with a strength merge
  (`FILTERED_CONTROL` > `RESOLVED` > `PACK_LABEL` > `PACK_SHIM` > `RAW_KEY` > `FALLBACK` >
  `BLANK` > `NO_REPLY`), so a late weaker signal can never overwrite a stronger one.

## Block safety

The phantom sign is sent only to the probing player. The real block state is captured before the
probe and restored by `player.sendBlockChange` (one tick after the reply, or immediately after the
answer is processed). Positions with a tile entity are never chosen, so no block entity data is
lost. `Update Sign` and `Name Item` replies are cancelled.

## Lifecycle

* Join: session is created, passive signals are collected immediately, probing starts after
  `evaluation.join-delay-ticks` if the player is eligible (not bypass, not Bedrock, game mode
  allowed, TPS above `min-tps`).
* Quit: in-flight batches are cancelled, blocks restored, pending futures cancelled, session removed.
* `/antiscope reload`: config, `keys.yml` and `messages.yml` are re-read; listeners and the
  orchestrator are rebuilt; active probe runs are forgotten.
