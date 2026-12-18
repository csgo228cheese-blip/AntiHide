# ModFingerprint

Server-side Fabric mod for **Minecraft 1.21.11** that detects client-side mods
(including cheat clients and anti-detection mods) on joining players, without
requiring anything to be installed on the client. Built as one layer of a
layered-defense anti-cheat stack — not a complete solution on its own.

## Detection vectors

ModFingerprint runs three complementary detection vectors. Each catches a
different class of mod; together they cover plain mods, anti-detection mods
that strip channels, and anti-detection mods that intercept translation
lookups.

1. **Sign-translation probe (MC-265322).** Sends an invisible phantom sign at
   the player's feet with `Text.keybind(...)` / `Text.translatable(...)` lines
   for known cheat-client keys, forces the editor open for one tick, and
   inspects the resolved strings the client echoes back. Any non-raw echo means
   the mod that owns that key is installed. Catches Meteor, Wurst, Freecam,
   Baritone, Xaero's Minimap, and anything else with a `key.<modid>.*` keybind.
   ([deep dive](#sign-translation-probe-mc-265322))
2. **Channel fingerprinting.** Records every `minecraft:register` /
   `minecraft:unregister` channel a client announces during the configuration
   phase. Matches the resulting set against an operator-built fingerprint
   database (`required` / `forbidden` channel lists). Catches anti-detection
   mods (OpSec, ExploitPreventer) that strip mod channels to a recognizable
   subset of the stock Fabric set. ([deep dive](#channel-fingerprint-detection-v011))
3. **Pack-shim probe (requires forced server pack).** When the server forces a
   resource pack containing a tiny `lang/en_us.json` overlay with shim
   translations for mod-namespaced keys, the sign-probe reply shape changes
   diagnostically: vanilla returns the shim, real mods return their own label,
   translation-intercepting mods return the raw key. A canary probe runs
   alongside to disambiguate "pack didn't load" from "pack loaded but client
   intercepted the lookup." Catches OpSec-style translation interceptors that
   the bare sign vector cannot distinguish from vanilla.
   ([deep dive](#pack-shim-detection-v013))

## Features

- **Unified severity model.** Every outcome collapses to one of five severities
  (`CLEAN` / `SUSPICIOUS` / `LIKELY_MOD` / `CONFIRMED_MOD` / `EVASION`). One
  config table maps severity → action.
- **Six action policies.** `IGNORE`, `LOG_ONLY`, `ALERT_STAFF`, `KICK`, `BAN`,
  `WARN_AND_COUNT` (per-severity persistent counter with optional auto-ban
  threshold). Conservative defaults: a fresh install never auto-bans.
- **Per-severity counters.** Persistent across server restarts, visible in
  `/modcheck status`, resettable from chat.
- **Live chat config.** `/modcheck config` lets operators edit settings,
  severity policies, excluded players, and message templates without touching
  JSON. Every change is written to disk and hot-reloaded into the live
  pipeline.
- **Hot reload.** `/modcheck admin reload` re-reads `config.json`,
  `detections.json`, and `channel_fingerprints.json` and swaps the live refs —
  no server restart required.
- **Auto-check-on-join.** Configurable delay, optional periodic re-checks.
- **Permission integration via fabric-permissions-api.** Four nodes
  (`admin`, `admin.debug`, `notify`, `bypass`) with OP-level fallbacks.
- **Bedrock-aware.** Floodgate-bridged Bedrock players (UUID upper 64 bits ==
  0) are skipped by default; permission node and name list also exempt.
- **Dedicated audit log.** Programmatic Log4j2 rolling appender at
  `logs/modfingerprint.log` (10 MB rotation, gzip-compressed) with structured
  per-event lines including the severity.
- **Hidden debug subtree.** PoC phantom-sign probe lives behind a separate
  permission node so casual ops can't fire it.
- **Auto-migration from v0.1.x.** First boot with an old config backs up the
  file and rewrites it in the v2 shape.

## Sign-translation probe (MC-265322)

The original detection vector. When the vanilla sign editor opens on the
client, it eagerly resolves `translatable` and `keybind` text components to
their localized strings, **provided the corresponding translation resource is
installed on the client**. The server sends a phantom sign with hand-crafted
keys, forces the client's editor open for a single tick, captures the
`UpdateSignC2SPacket` reply, and compares the resolved strings to the raw keys.

Per check, the server sends the following packet sequence to the player:

1. `BlockUpdateS2CPacket(pos, OAK_SIGN)` — places a fake sign in the client's view
2. `BlockEntityUpdateS2CPacket` — populates the sign with `Text.keybind(...)` /
   `Text.translatable(...)` lines, one per detection
3. `SignEditorOpenS2CPacket(pos, true)` — forces the client to open the editor and
   resolve the components
4. `CloseScreenS2CPacket(0)` — closes the editor immediately; the client sends the
   resolved strings back as `UpdateSignC2SPacket`
5. `BlockUpdateS2CPacket(pos, originalState)` — restores the original block

The whole sequence fits within one tick. The player sees nothing.

A Mixin on `ServerPlayNetworkHandler#onUpdateSign` intercepts the reply, routes
it to the main thread via `server.execute(...)`, and feeds it to the
`CheckManager`. If a returned string differs from the raw key (or matches a
configured expected value), the corresponding mod is flagged.

## Setup

1. Install Fabric Loader **0.19.2+** for Minecraft 1.21.11 on your server.
2. Install **Fabric API** (`fabric_version=0.141.4+1.21.11`).
3. Install **fabric-permissions-api 0.6.1** (or compatible). ModFingerprint already
   includes this dependency via `modImplementation include(...)`, but if you use
   another Fabric mod that requires a different version, that one wins.
4. Drop the ModFingerprint jar into `mods/`.
5. Start the server once. Configs are written to:
   - `config/modfingerprint/config.json` — main configuration
   - `config/modfingerprint/detections.json` — detection database (editable)
   - `config/modfingerprint/severity_counters.json` — persistent per-severity counters
   - `config/modfingerprint/channel_fingerprints.json` — saved channel fingerprints

## Migrating from v0.1.x

v0.2.0 is a breaking config change, but the upgrade is automatic. On the first boot
with a v0.1.x install:

1. The existing `config.json` is copied to `config.v1.bak.json` (or
   `config.v1.bak.1.json`, etc. if a backup already exists).
2. A new v2 `config.json` is written, mapping your v1 actions to the new
   severity-keyed `actions.bySeverity` table:
   - `actions.onDetection` → `bySeverity.CONFIRMED_MOD.action`
   - `actions.onTimeout` and `packShim.onPackBypassAction` → `bySeverity.SUSPICIOUS.action`
     (if they differed, the pack-bypass value wins and the log warns; review and adjust)
   - `actions.timeoutBanThreshold` → `bySeverity.SUSPICIOUS.counterThreshold`
   - `packShim.onInterceptorAction` → `bySeverity.EVASION.action`
3. If `timeout_counts.json` existed, it is migrated into `severity_counters.json` as
   `SUSPICIOUS` counters, and the legacy file is renamed to `.bak`.
4. The command surface is restructured — see the [Commands](#commands) section. Old
   command shapes like `/modcheck <player>` or `/modcheck poc <player>` no longer work;
   use `/modcheck run <player>` and `/modcheck admin debug poc <player>`.

**Rollback:** stop the server, restore `config.v1.bak.json` → `config.json`, restore
`timeout_counts.json.bak` → `timeout_counts.json`, downgrade the jar to v0.1.3.

## Configuration

Default `config.json` (v2):

```json
{
  "configVersion": 2,
  "checkOnJoin": true,
  "joinCheckDelayMs": 2000,
  "periodicCheck": false,
  "periodicCheckIntervalMinutes": 60,
  "checkTimeoutMs": 5000,
  "signsPerCheck": 3,
  "signSendDelayMs": 200,
  "actions": {
    "bySeverity": {
      "CLEAN":         { "action": "IGNORE",         "counterThreshold": 0 },
      "SUSPICIOUS":    { "action": "WARN_AND_COUNT", "counterThreshold": 5 },
      "LIKELY_MOD":    { "action": "ALERT_STAFF",    "counterThreshold": 0 },
      "CONFIRMED_MOD": { "action": "LOG_ONLY",       "counterThreshold": 0 },
      "EVASION":       { "action": "ALERT_STAFF",    "counterThreshold": 0 }
    }
  },
  "messages": {
    "kick": "Disconnected: Modified client detected.",
    "ban": "Banned: Use of unauthorized client modifications.",
    "staffAlert": "§c[ModFingerprint] §f%player% §7flagged for §c%mod%",
    "timeoutAlert": "§c[ModFingerprint] §f%player% §7timed out during a mod check"
  },
  "excludedPlayers": [],
  "excludedPermission": "modfingerprint.bypass",
  "skipBedrockPlayers": true,
  "staffNotifyOpLevel": 2,
  "logging": {
    "logDetections": true,
    "logTimeouts": true,
    "logAllChecks": false,
    "logFile": "logs/modfingerprint.log"
  },
  "packShim": {
    "enabled": false,
    "gateTimeoutMs": 10000
  }
}
```

### Severity-driven action routing

Every check outcome collapses to one of five severities. Each severity has its own
configurable action and (for `WARN_AND_COUNT`) its own persistent counter.

| Severity | What triggers it |
|---|---|
| `CLEAN` | No hit. |
| `SUSPICIOUS` | A timeout (normal or pack-shim), or a pack-bypass alone. |
| `LIKELY_MOD` | Reserved for future heuristic detections. Not produced by the current Classifier. |
| `CONFIRMED_MOD` | A normal-check match, or pack-shim `mod-label` (real mod present, with or without bypass). |
| `EVASION` | Pack-shim `translation-interceptor` — client returned raw key with the pack loaded. |

The subtype-to-severity mapping is hard-coded (it's the single source of truth for
what a hit *means*). What you tune in config is the **severity-to-action** mapping
under `actions.bySeverity`.

### Actions

| Action          | Behavior                                                                                            |
|-----------------|-----------------------------------------------------------------------------------------------------|
| `IGNORE`        | Silent. Useful for `CLEAN`, or for muting a severity while you investigate.                         |
| `LOG_ONLY`      | Server console + audit log only. **Conservative default for `CONFIRMED_MOD`.**                      |
| `ALERT_STAFF`   | Notifies online players with permission `modfingerprint.notify` (default OP ≥ `staffNotifyOpLevel`).|
| `KICK`          | Disconnects the player with `messages.kick`. Also alerts staff.                                     |
| `BAN`           | Adds the player to `banned-players.json` with `messages.ban`. Disconnects them.                     |
| `WARN_AND_COUNT`| Increments the severity's persistent counter; bans at `counterThreshold` (set 0 to count without banning).|

`WARN_AND_COUNT` is per-severity in v2 — a `SUSPICIOUS` counter doesn't interact with
a `CONFIRMED_MOD` counter. Reset with `/modcheck admin reset <player> [all|<severity>]`.

The conservative defaults never auto-ban; `CONFIRMED_MOD = LOG_ONLY` lets you observe
real detections for a week before escalating. Once you trust the baseline, flip
`CONFIRMED_MOD` to `KICK` or `BAN`.

### Detection database

`detections.json` ships with five entries (Meteor, Wurst, Freecam, Baritone, Xaero's
Minimap) — all `KEYBIND`-based. To add your own:

```json
{
  "id": "unique-id",
  "displayName": "Human-readable name",
  "type": "KEYBIND",
  "key": "key.modid.something",
  "expectedNonVanilla": null,
  "matchMode": "NOT_RAW_KEY"
}
```

`type` can be `KEYBIND` or `TRANSLATION_KEY`. `matchMode` can be:

- `EQUALS` — exact match against `expectedNonVanilla`
- `NOT_RAW_KEY` — flag if the returned string is anything except the raw key
- `CONTAINS` — flag if the returned string contains `expectedNonVanilla`
- `REGEX` — flag if the returned string matches `expectedNonVanilla` as a regex

**KEYBIND keys are more reliable than TRANSLATION_KEY** for cheat-client detection in
practice — most cheat clients register their hotkeys via the standard Fabric/Forge
keybind system, while their translation files may not be loaded eagerly. Where both
are available, prefer KEYBIND.

### Finding new detection keys

For any client-side mod you want to detect:

1. Open the mod's jar with an archive viewer.
2. Look in `assets/<modid>/lang/en_us.json` for keys like `key.<modid>.something`.
3. Add a detection entry with that key and `matchMode: NOT_RAW_KEY`.

## Commands

All commands sit under `/modcheck` with grouped subcommands. Tab-complete works
throughout — type a partial command and press Tab to discover the tree.

**See [`docs/COMMANDS.md`](docs/COMMANDS.md) for the full per-subcommand reference**
(every flag, every tab-completion source, every example workflow). The summary
below is enough to find what you need; the linked doc is where you go for
specifics.

### Permissions

| Node | Default | Grants |
|---|---|---|
| `modfingerprint.admin` | OP level 2 | Every `/modcheck` subcommand except the debug subtree. |
| `modfingerprint.admin.debug` | OP level 4 | The `admin debug *` subtree (PoC diagnostics). |
| `modfingerprint.notify` | OP level 2 (via `staffNotifyOpLevel`) | Receive in-chat staff alerts when checks trigger. |
| `modfingerprint.bypass` | not granted | Marks a player as exempt from all checks regardless of `excludedPlayers`. |

### Quick reference

| Command | Effect |
|---|---|
| `/modcheck` | Print the help page (also `/modcheck help`). |
| `/modcheck run <player> [normal\|pack\|both]` | Run a check immediately. Default `both`. |
| `/modcheck status <player>` | Unified status: active checks, last results, pack status, counters. |
| `/modcheck channels list\|save\|delete\|check\|show` | Manage and use channel fingerprints. |
| `/modcheck config …` | View and edit settings from chat (v0.2.1+). |
| `/modcheck admin reload` | Reload config + detection DB + fingerprint DB from disk. |
| `/modcheck admin reset <player> [all\|<SEVERITY>]` | Reset severity counters. |
| `/modcheck admin debug poc <player> [key]` | Phantom-sign PoC probe (requires `admin.debug`). |

For a worked example of any of these, the four scalar setters, every severity
policy form, message templates, the channel-fingerprint workflow, and the
debug subtree, see [`docs/COMMANDS.md`](docs/COMMANDS.md).

## Logging

Two parallel sinks:

- **Server console** via SLF4J (`modfingerprint` logger). Every check, detection,
  timeout, and ban is logged.
- **Audit log** at `logs/modfingerprint.log` via a dedicated Log4j2 rolling file
  appender (10MB rotation, gzip-compressed). Controlled by the `logging` block in
  `config.json`:
  - `logDetections` — write DETECTION events
  - `logTimeouts` — write TIMEOUT events
  - `logAllChecks` — also write CLEAN events (off by default; can be noisy)

Audit-log format (v0.2.0):

```
2026-05-18 14:00:54 [WARN ] [DETECTION] Player=NorkelL UUID=... Severity=CONFIRMED_MOD Mods=[pack-shim-meteor(mod-label)] Action=LOG_ONLY Duration=312ms
2026-05-18 14:00:54 [WARN ] [TIMEOUT]   Player=NorkelL UUID=... Severity=SUSPICIOUS Action=WARN_AND_COUNT Duration=5031ms
```

The `Severity=` field is new in v0.2.0 — it's the routing decision the Classifier made
for this hit, regardless of how the operator's policy maps it to an action.

## Channel-fingerprint detection (v0.1.1+)

In addition to the sign-translation vector, ModFingerprint captures every
`minecraft:register` / `minecraft:unregister` payload the client sends and matches
the resulting channel set against a configurable list of fingerprints in
`config/modfingerprint/channel_fingerprints.json`.

This is aimed at **anti-detection mods** (e.g. OpSec, ExploitPreventer) that strip
mod channels from the registration payload to hide installed mods. A stock Fabric
client registers a recognizable set of Fabric API channels; an anti-detection mod
filters that down to a smaller, distinct subset. The pattern is detectable.

### How to build fingerprints

The mod ships with an empty fingerprint database. You build it empirically:

1. Have a known-vanilla player connect → `/modcheck channels show <player>` → record the set (often empty).
2. Have a known-stock-Fabric player connect → `/modcheck channels show <player>` → record the set.
3. Have a player using each anti-detection mod connect → `/modcheck channels show <player>` → save with `/modcheck channels save opsec-default <player>`.
4. Edit `channel_fingerprints.json` directly to refine rules. The format is:

```json
{
  "fingerprints": [
    {
      "id": "opsec-default",
      "displayName": "OpSec (default Fabric mode)",
      "description": "Strips non-DEFAULT_FABRIC_MODS channels",
      "requiredChannels": [
        "fabric-resource-loader-v0:foo",
        "fabric-registry-sync-v0:bar"
      ],
      "forbiddenChannels": [
        "fabric-networking-api-v1:keepalive",
        "fabric-message-api-v1:message"
      ]
    }
  ]
}
```

A fingerprint **matches** if all `requiredChannels` are present in the player's
captured set AND no `forbiddenChannels` are present.

`/modcheck admin reload` picks up changes without a server restart.

### Action on match

For v0.1.1 channel-fingerprint matches log a warning to the console and write to
the audit log (`logs/modfingerprint.log`) under the `[CHANNEL-DETECTION]` tag.
Online staff with permission `modfingerprint.notify` (default: OP level
`staffNotifyOpLevel`) receive an in-game alert. Auto-kick / auto-ban are
intentionally NOT wired up — fingerprints are still being collected
community-wide and false positives are likely. Treat matches as one signal among
several.

## Pack-shim detection (v0.1.3+)

Detects translation-interceptor mods like **OpSec** that otherwise produce raw-key
echoes indistinguishable from a vanilla client. Requires a **forced server resource
pack** that ships a tiny `lang/en_us.json` overlay.

### How it works

Normally a sign probe for `key.meteor-client.open-gui` echoes:

- The raw key on vanilla (no translation exists)
- The mod's label on Meteor (e.g. `"Open GUI"`)
- The raw key again on OpSec (interceptor returns raw)

→ vanilla and OpSec are indistinguishable.

If the server's forced pack provides a translation for that key, the picture changes:

| Pack status | `key.meteor-client.open-gui` echoes | Diagnosis |
|---|---|---|
| `SUCCESSFULLY_LOADED` | the shim string (e.g. `MFP_PROBE_meteor_open`) | **CLEAN** |
| `SUCCESSFULLY_LOADED` | the mod's real label (e.g. `"Open GUI"`) | **mod-label** (real mod present) |
| `SUCCESSFULLY_LOADED` | raw `key.meteor-client.open-gui` | **translation-interceptor** (OpSec-like) |
| `DECLINED` / `FAILED_DOWNLOAD` / no status within gate | n/a | **pack-bypass** |

A canary probe (`modfingerprint.probe.alive` → `MFP_PROBE_pack_loaded`) runs alongside
and disambiguates wholesale-pack-stripping interceptors from pattern-based ones.

### Integration

1. Build the probe pack: `./gradlew probePackZip`. Output:
   `build/libs/modfingerprint-probe-pack-<version>.zip`.
2. **Either** distribute that zip as the forced pack directly, **or** merge its
   contents into your existing pack. The critical entries are in
   `assets/minecraft/lang/en_us.json` — merge them (do not replace).
3. Re-zip the pack (if you merged) and host it where your server's `resource-pack`
   URL points.
4. Recompute the SHA-1 and update `server.properties`:
   ```
   resource-pack=<your URL>
   resource-pack-sha1=<new hash>
   require-resource-pack=true
   ```
5. Set `packShim.enabled=true` in `config/modfingerprint/config.json`:
   ```json
   "packShim": {
     "enabled": true,
     "gateTimeoutMs": 10000
   }
   ```
6. Restart the server (or `/modcheck admin reload`).
7. Test: `/modcheck run <yourname> pack` should report `CLEAN` after a fresh login on
   a vanilla client.

### Commands

- `/modcheck run <player> pack` — run the pack-shim probe immediately
- `/modcheck status <player>` — shows pack status + last pack-shim result

### Severity mapping

Pack-shim no longer has its own action table in v2. Outcomes feed the same
severity model as the rest of the pipeline:

- `mod-label` (real mod present) → `CONFIRMED_MOD`
- `mod-label` + `pack-bypass` → `CONFIRMED_MOD` (more info wins)
- `translation-interceptor` (raw key with pack loaded) → `EVASION`
- `pack-bypass` alone (pack failed to load or declined) → `SUSPICIOUS`
- pack-shim TIMEOUT → `SUSPICIOUS`

Tune the action for each via `actions.bySeverity`. The defaults route bypasses to
`WARN_AND_COUNT` (threshold 5) and evasions to `ALERT_STAFF` — start there, observe
the audit log, then escalate. **`BAN` is risky during bake-in** — proxies, network
issues, or pack hash mismatches can produce pack-bypass false positives.

### Caveats

- The pack-shim values clobber the matching mod's UI strings for players who legitimately
  run those mods. On a server where the probed mods (Meteor / Wurst / Freecam /
  Baritone by default) are banned anyway, that's a non-issue.
- If the pack's SHA-1 in `server.properties` is wrong, **every** client gets
  `FAILED_DOWNLOAD` = pack-bypass false-positive flood. Verify the hash.
- The whole vector rests on an empirical assumption about where OpSec's interceptor
  runs in the translation pipeline. If a future OpSec version pattern-matches the
  probe keys and passes them through unmodified, this discriminator fails closed. The
  arms-race expectation applies.
- Pack-shim probes do not run for players who decline the pack, are Bedrock-bridged,
  or are listed in `excludedPlayers`.

## Known limitations

1. **ModDetectionPreventer bypasses this.** That mod injects an `@Redirect` into
   `AbstractSignEditScreen.<init>` and prevents the client from resolving the keys.
   The client then sends a normal reply, but with **raw keys**, indistinguishable
   from a vanilla client. ModFingerprint cannot tell them apart and will report
   `CLEAN`. Use this mod alongside other layers (behavioral analysis, server-side
   movement checks, etc.).

2. **Naive anti-detection produces TIMEOUT, not CLEAN.** Mods that simply cancel the
   sign-editor-open packet (e.g. Meteor's built-in toggle) will trigger the check
   timeout. `WARN_AND_COUNT` with a moderate threshold is the recommended response.

3. **Proxies can break this.** Velocity / BungeeCord setups that filter or reorder
   packets between the proxy and the backend can cause silent check failures or
   timeouts. Test in your specific topology before enabling auto-actions.

4. **Auto-ban is risky.** The v2 defaults already keep `CONFIRMED_MOD = LOG_ONLY` and
   `EVASION = ALERT_STAFF` to avoid auto-bans on a fresh install. Observe the audit
   log for a week or two before flipping any severity to `KICK` or `BAN`. False
   positives are possible with locales, proxy delays, and edge cases.

5. **Detection database goes stale.** Each mod update can change the keys. Use
   `/modcheck admin reload` to hot-swap a new `detections.json`.

6. **Bedrock players are skipped.** Floodgate-bridged Bedrock players (UUIDs whose
   upper 64 bits are zero) are detected and skipped by default
   (`skipBedrockPlayers: true`). Standalone Geyser players have regular Java UUIDs
   and must be added to `excludedPlayers` manually.

## Building from source

Requirements: JDK 21, Gradle (wrapper included), internet access for the first build
to pull dependencies.

```
./gradlew build
```

Output jar will be in `build/libs/`.

For local testing:

```
./gradlew runServer
```

This launches a Fabric dev server on port 25565 with the mod loaded. Configure your
test client to connect to `localhost`.

## License & disclaimer

This mod exploits a Minecraft client vulnerability (MC-265322) for defensive purposes
on servers you operate. Do not deploy it against servers you don't control. The author
makes no guarantee of completeness or accuracy — use as part of a layered defense.
