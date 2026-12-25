# AntiScope

Server-side **client mod and translation-filter detection** for **Paper 1.21.0–26.4.0**. AntiScope asks the
client's own language and keybind tables which mods it has, without any client-side mod: a phantom
sign (MC-265322), an optional anvil fallback, an optional silent probe pack, and the passive signals
every client already sends (brand, channels, known packs). Results are classified with evidence and
forwarded to AntiCheat as one external check. Server-side mod whitelist/blacklist policies turn a
detection into an alert, kick or ban. Every join, resolved mod, detection, brand, channel, known
pack, device id, IP and session is also kept in persistent per-account statistics under
`plugins/AntiScope/stats/`; `/antiscope stats <player>` works for online and offline accounts,
and AntiEvasion's `/chain` uses `AntiScopeApi#chain` to show accounts linked through shared
devices or IPs. The cache-fingerprint device id is exposed through `AntiScopeApi#deviceId` and
`PlayerDeviceIdentifiedEvent` for `/ban-device` and super-ban evasion propagation. AntiScope never
modifies the world and never cancels gameplay packets.

AntiScope is the client-identification module of the ServerDev stack. Like AntiBaritone it is
standalone and only shares the PacketEvents runtime:

| Module | Responsibility |
|---|---|
| [AntiCore](https://github.com/csgo228cheese-blip/AntiCore) | Terrain cache, ray tracing and visibility core |
| [AntiFreecam](https://github.com/csgo228cheese-blip/AntiFreecam) | Terrain and block visibility |
| [AntiESP](https://github.com/csgo228cheese-blip/AntiESP) | Entity visibility |
| [AntiXray](https://github.com/csgo228cheese-blip/AntiXray) | Ray-traced ore hiding |
| [AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone) | Baritone and pathfinding-automation detection |
| **AntiScope** (this plugin) | Client mod detection, device ids and persistent player statistics |
| [AntiCheat](https://github.com/csgo228cheese-blip/AntiCheat) | Simulation anticheat with ServerDev detection extensions |

## Requirements

* Paper 1.21.0–26.4.0 (or a compatible fork)
* Java 21 for 1.21.x, Java 25 for 26.x
* PacketEvents 2.15.1 (installed as a server plugin)
* Optional: AntiCheat with the external-check API for alert forwarding
* Optional: AntiEvasion 1.2.0 for account/IP/device bans
* Optional: AuthMe 5.7.0 for super-ban propagation on completed login
* Optional: EssentialsX for native name-ban mirroring
* Optional: Floodgate/Geyser (Bedrock players are excluded when present)

## Build

```bash
mvn clean package
```

The plugin is written to `target/AntiScope-2.5.0.jar`.

```bash
mvn test
```

210 unit tests covering NBT encoding for both protocol branches, batch/nonce matching, key parsing,
the classifier and alert policy, brand rules, passive mod-channel payloads, message catalogs, the
pack builder (including the extraction-protected ZIP reader and per-push nonce), pack HTTP request
accounting, mod whitelist/blacklist policy, the cache fingerprint state machine and device stores,
the orchestrator state machine and the Grim bridge.

## Install

1. Put `packetevents-spigot-2.15.1.jar` and `AntiScope-2.5.0.jar` in `plugins/`.
2. Restart the server. `plugins/AntiScope/config.yml`, `keys.yml`, `mods.yml` and `messages.yml` are
   created on first start.
3. Give staff `antiscope.alerts`; the console receives alerts by default.
4. Optional AntiCheat: add a group with `checks: ["AntiScope"]` to `plugins/AntiCheat/punishments.yml`.

AntiScope does not require AntiCore, AntiCheat or Floodgate. PacketEvents is its only required external
plugin.

## How it works

The player is probed once after `evaluation.join-delay-ticks`:

* **Sign probe** — a phantom oak sign is sent only to that client with 1–3 probe keys, each wrapped
  in `translate("%s", translatable(key).fallback(random))`, followed by a nonce line. Open-sign-editor
  and close-window go out in the same tick; the `Update Sign` reply is matched by position and nonce,
  cancelled, and the real block is restored. The reply tells whether the key resolved (mod present),
  came back as the fallback (no mod), or came back raw (a translation filter). The control key
  (`key.forward`) detects filters that block everything.
* **Anvil fallback** (off by default) — a virtual anvil with a translatable item name for clients
  whose sign probe was blocked.
* **Silent pack shim** (off by default) — a generated server pack whose language files answer the
  probed keys themselves. With it, a shim value proves the pack applied and nothing filtered it, the
  mod's own label proves the mod won over the pack, and a missing canary means the pack was bypassed.
  The pack carries no visuals, blanks the resource-pack notification strings and ships a transparent
  toast sprite, so the player sees no plaque. With `probes.pack.protection: OBFUSCATED` (default) the
  pack is stored as an extraction-protected ZIP: local headers carry no names, sizes or checksums,
  central checksums are XORed, disk numbers are invalid and a fake signature prefix is prepended.
  Minecraft reads it through the central directory; `Expand-Archive`, `tar`, Python `zipfile` and
  similar tools reject it. This is obfuscation in the spirit of PackSquash's `disregard` level, not
  encryption: the vanilla client must be able to read every file without a mod, so perfect secrecy
  is impossible server-side. In `JOIN`/`MANUAL` mode every push gets a fresh URL and a fresh SHA-1
  (random nonce entry), and the embedded HTTP server records whether the client actually requested
  that URL. `SUCCESSFULLY_LOADED` without a request marks the session with `defender:pack-not-downloaded`
  (a spoofed pack status such as Meteor ServerSpoof) and classifies it as `EVASION`; static `.zip`
  URLs and `SERVER` mode have no request accounting and skip that check.
* **Passive signals** - `minecraft:brand`, `minecraft:register` channels, the configuration-phase
  known packs, and custom payloads of known mods (`probes.mod-channels.enabled`, on by default):
  Simple Voice Chat `voicechat:request_secret` (mod + compatibility version), its other client
  channels, Emotecraft `emotecraft:emote`/`stream` (mod + protocol version). A server-to-client-only
  SVC channel sent by the client (for example `voicechat:secret`) is a direction violation and
  classifies as `CONFIRMED_CHEAT`. Vanilla, mod loaders (Fabric, Forge, NeoForge, Quilt, ...), `fml,forge` combinations
  and well-known legitimate clients are expected brands. A known cheat brand (`CumClient`, `Wurst`,
  ...) or - with `probes.brand.strict: true` - any other non-empty brand (for example
  `TotallyCustomClient`) becomes `CONFIRMED_CHEAT` and raises a **critical alert immediately** when
  the brand packet arrives, without waiting for probes; the later classification adds evidence and
  does not repeat the alert. Hard-coded spoof brands and a `vanilla` brand with Fabric channels are
  still flagged.
* **Optional privacy vectors** (off by default) — a localhost pack URL for LiquidBounce Nextgen and a
  cache fingerprint; both require the silent pack, and the cache fingerprint additionally requires
  `fingerprint.cache.acknowledge-privacy: true`.

### Classification

| Class | Meaning | Alert | AntiCheat | Punishable |
|---|---|---|---|---|
| `CLEAN` | control resolved, every probe fallback, no anomaly | no | no | no |
| `LIKELY_MOD` | only utility keys, or a single cheat key without a second signal | no | no | no |
| `SUSPICIOUS` | no reply, blank line, bypassed pack, contradictory brand | yes | no | no |
| `CONFIRMED_MOD` | a disallowed utility resolved (freecam, xray, baritone, …) | yes | yes | no |
| `CONFIRMED_CHEAT` | a cheat/unexpected client brand, or a cheat key resolved with at least two independent signals | yes (brand: immediate critical alert) | yes | opt-in |
| `EVASION` | a raw key or a filtered control line (translation filter) | yes | no | no |

See [`docs/DETECTION.md`](docs/DETECTION.md) for the exact rules and
[`docs/VECTORS.md`](docs/VECTORS.md) for every vector and its limits, and
[`docs/VALIDATION.md`](docs/VALIDATION.md) for the live runs on Paper 1.21.11.

### Mod lists (`mods.yml`)

* **Strict whitelist** (`whitelist.enabled: true`): any detected mod that is not in `whitelist.allowed`
  is a violation (default action `ALERT`; `KICK` and `BAN` available). Whitelisted mods are ignored
  completely: their resolved keys are not evidence.
* **Blacklist**: a mod with its own action, reason and optional duration. A resolved key of a
  blacklisted mod confirms `CONFIRMED_CHEAT` even without a second signal.
* Managed in game with `/antiscope whitelist …` and `/antiscope blacklist …`; changes are saved to
  `mods.yml` immediately. `KICK` kicks the player with the reason; `BAN` is handled by
  AntiEvasion when installed, or by the
  configured punishment command otherwise.

### Mandatory pack through `server.properties`

To let Paper deliver the shim pack itself, add to `server.properties`:

```properties
resource-pack=https://github.com/csgo228cheese-blip/AntiScope/releases/download/v2.1.3/antiscope-probe-pack.zip
resource-pack-sha1=869ee64ee14e5c255aada74a7fc7e2d2d99187d7
resource-pack-id=6f2c1d3a-4b5e-4c7d-9e8f-0a1b2c3d4e5f
require-resource-pack=true
```

and set `probes.pack.mode: SERVER`, `probes.pack.server-id: 6f2c1d3a-4b5e-4c7d-9e8f-0a1b2c3d4e5f`
in AntiScope's config. Do not also use `JOIN`/`MANUAL`: there must be exactly one owner of the
pack. AntiScope tracks the configuration-phase status via PacketEvents (Paper's Bukkit event is
not fired for those on 26.3), waits for the state before the sign probe, and classifies a
declined/failed pack, a spoofed `LOADED` status (no `AH_*` shim answers) or blocked sign replies
as defender signals handled by the `defender` section. `KICK` blocks play until the offending
mod is removed; the next join without it is allowed.

### Device ids and AntiEvasion

With the cache fingerprint enabled, AntiScope records a per-device id and exposes it to
AntiEvasion through `AntiScopeApi#deviceId(UUID)`; when a device is first identified it fires the
async `PlayerDeviceIdentifiedEvent`. AntiEvasion owns `/ban-device` and `/superban`; AntiScope does
not write or enforce its own device bans. See [`docs/PRIVACY.md`](docs/PRIVACY.md) for the privacy
gate.

`AntiScopeApi` (Bukkit `ServicesManager`) provides `classification(UUID)`, `profile(UUID)`,
`deviceId(UUID)`, `scan(Player)`, `classifyNow(Player)`, `statistics(UUID)`, `statisticsByName(String)`,
`accountIdByName(String)`, `chain(UUID)` and `chainByDevice(String)`; its listener contract is
documented in [`docs/GRIM.md`](docs/GRIM.md).

## Configuration

`config.yml` is documented inline and carries `config-version`. The main knobs:

| Key | Default | Meaning |
|---|---|---|
| `evaluation.join-delay-ticks` | 40 | delay before probing after join |
| `evaluation.max-concurrent-players` | 8 | players in an active probe sequence |
| `evaluation.min-tps` | 16.0 | probing pauses below this TPS |
| `evaluation.inter-batch-ticks` | 4 | pause between sign batches |
| `probes.sign.enabled` | true | sign probe (global, including `/antiscope scan`) |
| `probes.sign.on-join` | true | run the virtual-sign probe on normal join; false keeps the pack check and manual scan while skipping the sign table at join |
| `probes.sign.keys-per-sign` | 3 | probe keys per sign (nonce follows) |
| `probes.sign.timeout-ticks` | 120 | reply deadline; the timed-out batch is re-sent once with the same nonce/fallbacks |
| `probes.sign.retry-on-no-reply` | true | retry a timed-out batch once |
| `probes.sign.wrap` | `PERCENT_S` | `PLAIN`, `PERCENT_S`, `WITH` |
| `probes.sign.control-key` | `key.forward` | filter control line |
| `probes.sign.max-keys` | 48 | catalogue keys per join |
| `probes.anvil.enabled` | false | anvil fallback (visible screen) |
| `probes.pack.mode` | `OFF` | `OFF`, `JOIN`, `SERVER`, `MANUAL`; `SERVER` expects the pack from `server.properties` and does not push it |
| `probes.pack.server-id` | empty | UUID matching `server.properties` `resource-pack-id` in `SERVER` mode; empty accepts the first pack status per player |
| `probes.pack.required` | true | push the pack as required |
| `probes.pack.bind` / `port` | `0.0.0.0` / 0 | embedded HTTP endpoint (0 = ephemeral; use a fixed exposed port behind NAT/panel) |
| `probes.pack.public-url` | empty | reachable URL prefix (`http(s)://...`), or empty to use the player's server hostname + fixed `port`; a complete URL ending in `.zip` pushes that static pack and skips the embedded HTTP server; `server.properties` `resource-pack` is not required |
| `probes.pack.wait-timeout-ticks` | 300 | wait for `SUCCESSFULLY_LOADED`; a fresh client profile first shows the vanilla server-pack prompt |
| `probes.pack.keep-after-probe` | true | keep the pack applied |
| `probes.pack.verify-download` | true | `JOIN`/`MANUAL`: require an HTTP request for the unique per-push URL before accepting `SUCCESSFULLY_LOADED`; a missing request is `defender:pack-not-downloaded` |
| `probes.pack.silent` | true | blank notification strings + transparent toast sprite |
| `probes.pack.protection` | `OBFUSCATED` | `OBFUSCATED` (extraction-protected ZIP) or `NONE` (debug) |
| `probes.localhost.enabled` | false | localhost pack URL probe |
| `probes.localhost.port` | 15000 | LiquidBounce local HTTP port |
| `probes.known-packs.enabled` | true | known-pack signal |
| `probes.brand.enabled` | true | brand + channel signals and immediate critical brand alerts |
| `probes.brand.strict` | true | treat every non-empty brand outside `allow` as a cheat client (`brand-unexpected`, critical alert) |
| `probes.brand.allow` | vanilla, loaders, known clients | case-insensitive allowed brand components (`fml,forge`, `lunarclient:v2...`, `forge 47.2.0`) |
| `probes.brand.cheat` | built-in list | cheat brand words checked before `allow` (`brand-cheat`, critical alert) |
| `probes.stealth.allow-without-pack` | false | allow localhost/cache probes without the silent pack |
| `defender.mode` | `KICK` | `OFF`, `ALERT`, `KICK`, `BAN` for defender/anti-detection signals (filters, pack spoof/bypass, blocked sign probes) |
| `defender.ban-duration` | empty | duration for `defender.mode: BAN` (empty = permanent) |
| `defender.reason` | see config | kick/ban message shown to the player |
| `defender.no-reply` | true | count a sign probe with no valid reply (pack loaded) as a defender signal |
| `defender.pack-bypass` | true | count a declined/failed/timed-out required pack as a defender signal |
| `fingerprint.cache.enabled` | false | cache fingerprint (device id) |
| `fingerprint.cache.acknowledge-privacy` | false | required to enable the cache fingerprint |
| `fingerprint.cache.enroll` | true | enroll a new device by sending real pack URLs once |
| `fingerprint.cache.packs` | `[]` | fixed packs `{uuid, sha1, url}` |
| `integrations.essentials.enabled` | true | add the device id as a third ban parameter |
| `integrations.essentials.capture-native-bans` | true | mirror staff /ban and /tempban to device bans |
| `scoring.alert-suspicious` | true | alert on SUSPICIOUS |
| `scoring.alert-cooldown-seconds` | 120 | per-player alert cooldown |
| `scoring.punish.enabled` | false | opt-in punishment for CONFIRMED_CHEAT |
| `scoring.punish.command` | kick … | command with `%player%` |
| `alerts.permission` | `antiscope.alerts` | who receives alerts |
| `integrations.grim.enabled` | true | forward confirmed results to AntiCheat |
| `integrations.grim.suppress-native-alerts` | false | let AntiCheat own alerts and punishments |
| `debug.log-probe-payloads` | false | log every probe line and reply |
| `debug.dump-profiles` | true | write `profiles/<uuid>.json` per classification |

`keys.yml` overrides or extends the built-in key catalogue: an entry with the same `id` replaces the
built-in one; `enabled: false` removes it from probing while keeping it visible.

## AntiCheat integration

When the ServerDev AntiCheat build with `ExternalCheckApi` is installed, AntiScope registers one
external check, `antiscope` (`AntiScope`). Every `CONFIRMED_CHEAT` and `CONFIRMED_MOD` result records
one violation; the verbose text names the class, the resolved mods and the evidence. `EVASION` and
`SUSPICIOUS` stay on native alerts. A stock GrimAC without the API is skipped with one informational
log line and detection continues.

```yaml
Punishments:
  AntiScope:
    remove-violations-after: 3600
    checks:
      - "AntiScope"
    commands:
      - "1:1 [alert]"
      - "1:1 [log]"
      - "3:1 kick %player% [AntiScope] Cheat client detected"
```

See [`docs/GRIM.md`](docs/GRIM.md) for the contract and the public `AntiScopeApi` service.

## Localization

`language: en_EN|ru_RU` selects `messages.yml` or `messages_ru_RU.yml`.
`player-locale: true` follows each player's `Player#locale()` (`ru` → Russian, any other
locale → English); console and non-player senders use `language`. A file in `plugins/AntiScope/`
overrides the bundled catalog; without one, the bundled catalog of the selected language is used,
and missing RU keys fall back to bundled English. Multi-line templates are sent as separate chat
lines, so every line must carry its own balanced MiniMessage tags.

## Commands and permissions

| Command | Permission | Description |
|---|---|---|
| `/antiscope status [player]` | `antiscope.admin` | plugin status (sessions, probed, confirmed, alerts, AntiCheat, TPS) or a player card with class, mods, client, pack, observations and joins (online or stored) |
| `/antiscope stats <player>` | `antiscope.admin` | persisted class, mods, detections, devices, linked accounts and joins (online or offline) |
| `/antiscope check <player>` | `antiscope.admin` | evidence list for the last classification |
| `/antiscope scan <player>` | `antiscope.scan` | start an on-demand probe run |
| `/antiscope profile <player>` | `antiscope.admin` | write the JSON profile, print its path and the player card |
| `/antiscope whitelist <add\|remove\|list\|enable\|disable> [mod]` | `antiscope.admin` | manage the strict whitelist |
| `/antiscope blacklist <add\|remove\|list> [mod] [action] [duration] [reason...]` | `antiscope.admin` | manage blacklisted mods |
| `/antiscope reload` | `antiscope.admin` | reload `config.yml`, `keys.yml`, `mods.yml`, `messages.yml` |

`antiscope.bypass` (default `false`) excludes a player from every probe. The console receives alerts
by default; staff need `antiscope.alerts` for chat alerts.

## Privacy

The cache fingerprint and the localhost probe are disabled by default and refuse to run without the
silent pack; the cache fingerprint additionally requires a privacy acknowledgement. Neither is used
for bans. See [`docs/PRIVACY.md`](docs/PRIVACY.md).

## Compatibility notes

* **Bedrock players** (Floodgate/Geyser) are excluded; creative and spectator are skipped.
* **Protocol branches**: NBT is JSON strings up to 1.21.4 and structured components from 1.21.5, chosen
  per `User#getClientVersion()`.
* **Wurst 7.41+** keeps its strings outside the language system and is not visible to translation
  probes; its brand and channels still contribute.
* **ExploitPreventer 1.2.0** resolves filtered keys to the probe fallback, so a non-allowed mod looks
  like an absent one even with the shim pack; a raw-key filter (OpSec and legacy Meteor protection)
  is still detected as `EVASION`.
* **A required shim pack** shows the vanilla confirmation screen once for a client that has never
  accepted a server pack on that server; after one acceptance the client applies it automatically.
* AntiScope reports installed mods and translation filters. A mod resolved from a key is not proof of
  cheating on its own: `CONFIRMED_CHEAT` needs a cheat key and a second independent signal, and the
  alert carries the evidence for staff.
* No packet is cancelled except the probe replies (`Update Sign`, `Name Item`).

## License

MIT - see `LICENSE`.