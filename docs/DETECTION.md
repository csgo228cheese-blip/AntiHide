# Detection model

AntiHide turns observations into one of six classes. Classification is a pure function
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
| `vanilla` brand with `fabric:*`/`c:*` channels | The brand was spoofed. |
| Hard-coded client brands (`lunarclient:v2.21.33-2612`, `lunarclient:1.20.x`, `CB`) | A cheat client's fixed spoof string. |
| Lunar/Feather brand without its own channels | Contradiction. |
| Known packs with a non-`minecraft` namespace | A mod added a built-in pack (1.21.11+). |
| `pack` state `BYPASSED`/`FAILED` | The shim pack was declined, discarded or failed to load. |

## Classes

| Class | Condition | Alert | Forwarded to AntiCheat | Punishable |
|---|---|---|---|---|
| `CLEAN` | Control resolved, every probe fallback, no brand/pack anomaly | no | no | no |
| `LIKELY_MOD` | Only neutral/utility keys resolved, or a single cheat key without a second signal | no | no | no |
| `SUSPICIOUS` | No reply, blank line, bypassed pack, contradictory brand | yes (`scoring.alert-suspicious`) | no | no |
| `CONFIRMED_MOD` | A `DISALLOWED` key resolved (freecam, xray, seedcracker, baritone, …) | yes | yes | no |
| `CONFIRMED_CHEAT` | A `HACK` key resolved **and** at least two independent signals | yes | yes | yes (opt-in) |
| `EVASION` | Any `RAW_KEY`/`FILTERED_CONTROL` observation | yes | no | no |

Independent signals are: distinct resolved key ids, a brand anomaly, a mod known-pack entry, and a
mod channel registered by the same namespace as a resolved mod.

EVASION outranks CONFIRMED_*, but the resolved mods stay in the evidence. A filter is a privacy
tool, not proof of cheating: it is never forwarded or punished.

## Evidence weights

| Evidence | Weight |
|---|---|
| `RESOLVED`/`PACK_LABEL` key, `HIGH` confidence | 3 |
| `RESOLVED`/`PACK_LABEL` key, `MEDIUM` confidence | 2 |
| `RESOLVED`/`PACK_LABEL` key, `LOW` confidence | 1 |
| `RAW_KEY` / `FILTERED_CONTROL` | 5 |
| brand anomaly | 2 |
| known mod pack | 2 |
| mod channel registered | 2 |
| pack bypass/failure | 2 |
| `NO_REPLY` / `BLANK` | 1 |

The score is reported in the alert, the `/antihide stats` output and the AntiCheat verbose payload;
the class itself is rule-based, not threshold-based, so a single strong key never becomes a cheat
verdict on its own.

## Cooldown and punishment

* One alert per player per `scoring.alert-cooldown-seconds` (120 s by default).
* `scoring.punish.enabled` defaults to `false`. When enabled, the command runs only for
  `CONFIRMED_CHEAT`; `%player%` is replaced. With the Essentials integration enabled and
  `integrations.essentials.ban-on-punish: true` (default) the punishment is an Essentials ban with
  `ban-duration` and the account's device id (see `docs/ESSENTIALS.md`) instead of the command.
* When AntiCheat accepts the flag and `integrations.grim.suppress-native-alerts` is `true`, AntiHide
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
| policy action `BAN` | Account banned through Essentials (or the vanilla ban list) + device ban, using the entry duration or `integrations.essentials.ban-duration` |