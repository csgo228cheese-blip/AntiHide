# AntiHide

Server-side **client mod and translation-filter detection** for **Paper 1.21.11**. AntiHide asks the
client's own language and keybind tables which mods it has, without any client-side mod: a phantom
sign (MC-265322), an optional anvil fallback, an optional silent probe pack, and the passive signals
every client already sends (brand, channels, known packs). Results are classified with evidence and
forwarded to AntiCheat as one external check. Server-side mod whitelist/blacklist policies turn a
detection into an alert, kick or ban, and the cache-fingerprint device id extends EssentialsX bans
with a third identifier so alt accounts on the same computer are banned on join. AntiHide never
modifies the world and never cancels gameplay packets.

AntiHide is the client-identification module of the ServerDev stack. Like AntiBaritone it is
standalone and only shares the PacketEvents runtime:

| Module | Responsibility |
|---|---|
| [AntiCore](https://github.com/csgo228cheese-blip/AntiCore) | Terrain cache, ray tracing and visibility core |
| [AntiFreecam](https://github.com/csgo228cheese-blip/AntiFreecam) | Terrain and block visibility |
| [AntiESP](https://github.com/csgo228cheese-blip/AntiESP) | Entity visibility |
| [AntiOre](https://github.com/csgo228cheese-blip/AntiOre) | Ore hiding |
| [AntiBaritone](https://github.com/csgo228cheese-blip/AntiBaritone) | Baritone and pathfinding-automation detection |
| **AntiHide** (this plugin) | Client mod and translation-filter detection (standalone) |

## Requirements

* Paper 1.21.11 (or a compatible fork)
* Java 21
* PacketEvents 2.15.1 (installed as a server plugin)
* Optional: AntiCheat with the external-check API for alert forwarding
* Optional: EssentialsX for bans (a missing plugin falls back to the vanilla ban list)
* Optional: Floodgate/Geyser (Bedrock players are excluded when present)

## Build

```bash
mvn clean package
```

The plugin is written to `target/AntiHide-1.1.0.jar`.

```bash
mvn test
```

152 unit tests covering NBT encoding for both protocol branches, batch/nonce matching, key parsing,
the classifier and alert policy, the pack builder (including the extraction-protected ZIP reader),
mod whitelist/blacklist policy, the cache fingerprint state machine and device stores, the
orchestrator state machine and the Grim bridge.

## Install

1. Put `packetevents-spigot-2.15.1.jar` and `AntiHide-1.1.0.jar` in `plugins/`.
2. Restart the server. `plugins/AntiHide/config.yml`, `keys.yml`, `mods.yml` and `messages.yml` are
   created on first start.
3. Give staff `antihide.alerts`; the console receives alerts by default.
4. Optional AntiCheat: add a group with `checks: ["AntiHide"]` to `plugins/AntiCheat/punishments.yml`.

AntiHide does not require AntiCore, AntiCheat or Floodgate. PacketEvents is its only required external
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
  is impossible server-side.
* **Passive signals** — `minecraft:brand`, `minecraft:register` channels and the configuration-phase
  known packs. Hard-coded spoof brands and a `vanilla` brand with Fabric channels are flagged.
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
| `CONFIRMED_CHEAT` | a cheat key resolved with at least two independent signals | yes | yes | opt-in |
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
* Managed in game with `/antihide whitelist …` and `/antihide blacklist …`; changes are saved to
  `mods.yml` immediately. `KICK` kicks the player with the reason; `BAN` uses the Essentials
  integration (or the vanilla ban list when Essentials is absent).

### EssentialsX bans with the device id

With `integrations.essentials.enabled` and the cache fingerprint enabled, the device id becomes the
third ban identifier next to account and IP:

* `/antihide ban <player> [duration] [reason...]` bans through EssentialsX (`IEssentials` user
  lookup + the same server ban list its `/ban` uses), kicks the player and stores a device ban.
* Automatic punishment (`scoring.punish.enabled`) bans through Essentials with
  `integrations.essentials.ban-duration` and stores the device ban.
* Staff `/ban` and `/tempban` (in-game, console, RCON, other plugins) are detected by polling the
  ban list and mirrored to the target's device id when it is known.
* On join, a player whose device id has an active device ban is banned through Essentials with the
  original reason and expiry and kicked.
* `/antihide unban <player>` lifts the account ban and the device bans linked to that account;
  `/antihide device <player>` shows the id, the accounts seen on it and an active ban.

See [`docs/ESSENTIALS.md`](docs/ESSENTIALS.md) for the flow and data files, and
[`docs/PRIVACY.md`](docs/PRIVACY.md) for the privacy gate.

## Configuration

`config.yml` is documented inline and carries `config-version`. The main knobs:

| Key | Default | Meaning |
|---|---|---|
| `evaluation.join-delay-ticks` | 40 | delay before probing after join |
| `evaluation.max-concurrent-players` | 8 | players in an active probe sequence |
| `evaluation.min-tps` | 16.0 | probing pauses below this TPS |
| `evaluation.inter-batch-ticks` | 4 | pause between sign batches |
| `probes.sign.enabled` | true | sign probe |
| `probes.sign.keys-per-sign` | 3 | probe keys per sign (nonce follows) |
| `probes.sign.timeout-ticks` | 40 | reply deadline |
| `probes.sign.retry-on-no-reply` | true | retry a timed-out batch once |
| `probes.sign.wrap` | `PERCENT_S` | `PLAIN`, `PERCENT_S`, `WITH` |
| `probes.sign.control-key` | `key.forward` | filter control line |
| `probes.sign.max-keys` | 48 | catalogue keys per join |
| `probes.anvil.enabled` | false | anvil fallback (visible screen) |
| `probes.pack.mode` | `OFF` | `OFF`, `JOIN`, `MANUAL` |
| `probes.pack.required` | true | push the pack as required |
| `probes.pack.bind` / `port` | `0.0.0.0` / 0 | embedded HTTP endpoint (0 = ephemeral) |
| `probes.pack.public-url` | empty | URL prefix behind a proxy |
| `probes.pack.wait-timeout-ticks` | 200 | wait for `SUCCESSFULLY_LOADED` |
| `probes.pack.keep-after-probe` | true | keep the pack applied |
| `probes.pack.silent` | true | blank notification strings + transparent toast sprite |
| `probes.pack.protection` | `OBFUSCATED` | `OBFUSCATED` (extraction-protected ZIP) or `NONE` (debug) |
| `probes.localhost.enabled` | false | localhost pack URL probe |
| `probes.localhost.port` | 15000 | LiquidBounce local HTTP port |
| `probes.known-packs.enabled` | true | known-pack signal |
| `probes.brand.enabled` | true | brand + channel signals |
| `probes.stealth.allow-without-pack` | false | allow localhost/cache probes without the silent pack |
| `fingerprint.cache.enabled` | false | cache fingerprint (device id) |
| `fingerprint.cache.acknowledge-privacy` | false | required to enable the cache fingerprint |
| `fingerprint.cache.enroll` | true | enroll a new device by sending real pack URLs once |
| `fingerprint.cache.packs` | `[]` | fixed packs `{uuid, sha1, url}` |
| `integrations.essentials.enabled` | true | ban through EssentialsX when present |
| `integrations.essentials.capture-native-bans` | true | mirror staff /ban and /tempban to device bans |
| `integrations.essentials.ban-on-punish` | true | automatic punishment bans through Essentials |
| `integrations.essentials.ban-duration` | `30d` | duration for `/antihide ban` and punishment |
| `scoring.alert-suspicious` | true | alert on SUSPICIOUS |
| `scoring.alert-cooldown-seconds` | 120 | per-player alert cooldown |
| `scoring.punish.enabled` | false | opt-in punishment for CONFIRMED_CHEAT |
| `scoring.punish.command` | kick … | command with `%player%` |
| `alerts.permission` | `antihide.alerts` | who receives alerts |
| `integrations.grim.enabled` | true | forward confirmed results to AntiCheat |
| `integrations.grim.suppress-native-alerts` | false | let AntiCheat own alerts and punishments |
| `debug.log-probe-payloads` | false | log every probe line and reply |
| `debug.dump-profiles` | true | write `profiles/<uuid>.json` per classification |

`keys.yml` overrides or extends the built-in key catalogue: an entry with the same `id` replaces the
built-in one; `enabled: false` removes it from probing while keeping it visible.

## AntiCheat integration

When the ServerDev AntiCheat build with `ExternalCheckApi` is installed, AntiHide registers one
external check, `antihide` (`AntiHide`). Every `CONFIRMED_CHEAT` and `CONFIRMED_MOD` result records
one violation; the verbose text names the class, the resolved mods and the evidence. `EVASION` and
`SUSPICIOUS` stay on native alerts. A stock GrimAC without the API is skipped with one informational
log line and detection continues.

```yaml
Punishments:
  AntiHide:
    remove-violations-after: 3600
    checks:
      - "AntiHide"
    commands:
      - "1:1 [alert]"
      - "1:1 [log]"
      - "3:1 kick %player% [AntiHide] Cheat client detected"
```

See [`docs/GRIM.md`](docs/GRIM.md) for the contract and the public `AntiHideApi` service.

## Commands and permissions

| Command | Permission | Description |
|---|---|---|
| `/antihide status` | `antihide.admin` | sessions, probed, confirmed, alerts, AntiCheat state, TPS |
| `/antihide stats <player>` | `antihide.admin` | class, mods, score, brand, channel count, pack state |
| `/antihide check <player>` | `antihide.admin` | evidence list for the last classification |
| `/antihide scan <player>` | `antihide.scan` | start an on-demand probe run |
| `/antihide profile <player>` | `antihide.admin` | write and print the JSON profile path |
| `/antihide whitelist <add\|remove\|list\|enable\|disable> [mod]` | `antihide.admin` | manage the strict whitelist |
| `/antihide blacklist <add\|remove\|list> [mod] [action] [duration] [reason...]` | `antihide.admin` | manage blacklisted mods |
| `/antihide ban <player> [duration] [reason...]` | `antihide.admin` | EssentialsX ban + device ban |
| `/antihide unban <player>` | `antihide.admin` | lift the account ban and its device bans |
| `/antihide device <player>` | `antihide.admin` | device id, accounts on it, active device ban |
| `/antihide reload` | `antihide.admin` | reload `config.yml`, `keys.yml`, `mods.yml`, `messages.yml` |

`antihide.bypass` (default `false`) excludes a player from every probe. The console receives alerts
by default; staff need `antihide.alerts` for chat alerts.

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
* AntiHide reports installed mods and translation filters. A mod resolved from a key is not proof of
  cheating on its own: `CONFIRMED_CHEAT` needs a cheat key and a second independent signal, and the
  alert carries the evidence for staff.
* No packet is cancelled except the probe replies (`Update Sign`, `Name Item`).

## License

MIT - see `LICENSE`.