# Detection model

AntiScope turns observations into one of six classes. Classification is a pure function
(`eval/ClientClassifier`) over a `SessionSnapshot`; the alert policy (`eval/AlertPolicy`) then
decides what may happen.

## Observations

| Signal | Meaning |
|---|---|
| `RESOLVED` | The client answered a probe key with a translation it only has when the mod is installed. |
| `PACK_LABEL` | With the shim pack loaded, the client answered with the mod's own label (the mod's language won over the pack). |
| `PACK_SHIM` | With the shim pack loaded, the client answered with the shim value: the pack was applied and nothing filtered it. |
| `RAW_KEY` | The client echoed the key id: a translation filter (ExploitPreventer, OpSec, legacy Meteor) or a mod that keeps strings outside `lang` (Wurst). |
| `FALLBACK` | The client answered the random fallback: the key is not in its language. |
| `BLANK` | The client cleared the line. |
| `NO_REPLY` | No `Update Sign` arrived before the timeout. |
| `FILTERED_CONTROL` | The control line (`key.forward`) came back raw: every line of that batch was filtered. |

Brand and channel rules add evidence without any probe:

| Rule | Meaning |
|---|---|
| `brand-cheat:<brand>` | A word from `probes.brand.cheat` is present (`CumClient`, `Wurst`, ...): known cheat client brand. Checked before the allow list. |
| `brand-unexpected:<brand>` | A non-empty brand outside `probes.brand.allow` with `probes.brand.strict: true` (for example `TotallyCustomClient`). Vanilla, loaders (`fabric`, `quilt`, `forge`, `fml,forge`, `neoforge`, ...), versioned forms and known legitimate clients are allowed. |
| `vanilla` brand with `fabric:*`/`c:*` channels | The brand was spoofed. |
| Hard-coded client brands (`lunarclient:v2.21.33-2612`, `lunarclient:1.20.x`, `CB`) | A cheat client's fixed spoof string. |
| Lunar/Feather brand without its own channels | Contradiction. |
| Known packs with a non-`minecraft` namespace | A mod added a built-in pack (1.21.11+). |
| `pack` state `BYPASSED`/`FAILED` | The shim pack was declined, discarded or failed to load. |
| `passive-mod:<mod>:<channel>` | A known mod's client-to-server payload was seen (`voicechat:request_secret` with `compat=<int>`, `voicechat:client_state`/group actions, `emotecraft:emote`/`stream` with `protocol=<int>`). |
| `channel-direction:<channel>` | The client sent a channel registered server-to-client only (for example `voicechat:secret`). |

## Classes

| Class | Condition | Alert | Forwarded to AntiCheat | Punishable |
|---|---|---|---|---|
| `CLEAN` | Control resolved, every probe fallback, no brand/pack anomaly | no | no | no |
| `LIKELY_MOD` | Only neutral/utility keys resolved, or a single cheat key without a second signal | no | no | no |
| `SUSPICIOUS` | No reply, blank line, bypassed pack, contradictory brand | yes (`scoring.alert-suspicious`) | no | no |
| `CONFIRMED_MOD` | A `DISALLOWED` key resolved (freecam, xray, seedcracker, baritone, …) | yes | yes | no |
| `CONFIRMED_CHEAT` | A `brand-cheat`/`brand-unexpected` brand, **or** a `channel-direction` violation, **or** a `HACK` key resolved **and** at least two independent signals | yes; a critical brand alert is sent immediately on the brand packet, before probes | yes | yes (opt-in) |
| `EVASION` (pack request) | Pack state `LOADED` without an HTTP request for the unique per-push URL (`defender:pack-not-downloaded`) | yes | no | via `defender.mode` |
| `EVASION` | Any `RAW_KEY`/`FILTERED_CONTROL` observation; or pack `LOADED` with translation replies but no `PACK_SHIM` (`defender:pack-spoofed`); or pack `LOADED` with no valid sign reply (`defender:sign-blocked`) | yes | no | via `defender.mode` (`KICK`/`BAN`) |

Independent signals are: distinct resolved key ids, a brand anomaly or critical brand, a mod
known-pack entry, and a mod channel registered by the same namespace as a resolved mod. A passive
mod observation adds its mod to the detected mods set and policy checks (whitelist/blacklist), but
does not count as an independent signal for completing a single hack key. A critical
brand already confirms `CONFIRMED_CHEAT` on its own; its immediate alert is counted once per join
and the later probe classification fills in mods/evidence without sending a duplicate alert.

EVASION outranks CONFIRMED_*, but the resolved mods stay in the evidence. A filter is a privacy
tool, not proof of cheating: it is never forwarded to AntiCheat; the separate `defender` policy
decides whether defender/anti-detection behaviour blocks play (`OFF`, `ALERT`, `KICK`, `BAN`).

Defender evidence:

| Evidence | Trigger |
|---|---|
| `filter:<key>=<kind>` | `RAW_KEY` or `FILTERED_CONTROL` from the sign probe |
| `defender:pack-spoofed` | pack state `LOADED`, at least one translation probe answered, but no `PACK_SHIM` anywhere (pack bypass/fake, ExploitPreventer/OpSec fallback filtering) |
| `defender:sign-blocked` | pack state `LOADED` and every probe reply was `NO_REPLY`/`BLANK` (sign blocker) |
| `defender:pack-not-downloaded` | `JOIN`/`MANUAL` probe pack reported `SUCCESSFULLY_LOADED` but the embedded HTTP server never received a request for that push's unique URL (for example Meteor ServerSpoof); requires `probes.pack.verify-download: true` |
| `pack:bypassed` / `pack:failed` | declined/failed/timed-out required pack; enforced when `defender.pack-bypass: true` |

## Evidence weights

| Evidence | Weight |
|---|---|
| `RESOLVED`/`PACK_LABEL` key, `HIGH` confidence | 3 |
| `RESOLVED`/`PACK_LABEL` key, `MEDIUM` confidence | 2 |
| `RESOLVED`/`PACK_LABEL` key, `LOW` confidence | 1 |
| `RAW_KEY` / `FILTERED_CONTROL` | 5 |
| `defender:pack-spoofed` / `pack-not-downloaded` / `sign-blocked` | 5 |
| `brand-cheat` / `brand-unexpected` | 10 |
| brand anomaly (spoof / contradiction) | 2 |
| `channel-direction` (S2C-only channel sent by client) | 10 |
| `passive-mod` (known mod payload) | 2 |
| known mod pack | 2 |
| mod channel registered | 2 |
| pack bypass/failure | 2 |
| `NO_REPLY` / `BLANK` | 1 |

The score is reported in the alert, the `/antiscope stats` output and the AntiCheat verbose payload;
the class itself is rule-based, not threshold-based, so a single strong key never becomes a cheat
verdict on its own.

## Cooldown and punishment

* One alert per player per `scoring.alert-cooldown-seconds` (120 s by default). The immediate
  critical brand alert is sent before the probe classification and is deduplicated per join; it is
  not subject to the probe cooldown, so staff see it as soon as the brand packet arrives.
* `scoring.punish.enabled` defaults to `false`. When enabled, the command runs only for
  `CONFIRMED_CHEAT`; `%player%` is replaced.
* When AntiCheat accepts the flag and `integrations.grim.suppress-native-alerts` is `true`, AntiScope
  stops sending its own alert and skips `scoring.punish`: AntiCheat owns alerts, VL, history and
  punishments.

## Mod lists (`mods.yml`)

| List | Effect on the classification |
|---|---|
| `whitelist.enabled: true`, mod not in `allowed` | `not-whitelisted:<mod>` evidence; at least `CONFIRMED_MOD` (unless already `CONFIRMED_CHEAT`/`EVASION`) |
| `whitelist.enabled: true`, mod in `allowed` | Its resolved keys are skipped: not counted as a mod, not evidence, not an independent signal |
| blacklist entry for a resolved mod | `blacklist:<mod>` evidence; `CONFIRMED_CHEAT` even with a single resolved key (unless `EVASION`) |
| policy action `ALERT` | The escalated class triggers the normal alert |
| policy action `KICK` | Player kicked with the violation reason |
| policy action `BAN` | Account banned through Essentials (or the vanilla ban list) + device ban, using the entry duration (empty = permanent) |