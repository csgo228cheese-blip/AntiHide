# Vectors

Every vector AntiScope implements, how it is configured, and what it cannot see. The research behind
the original vectors is in `docs/research/` (the original `01-vectors.md` was replaced by the three
2026-12-25 reports); the critical review of the new reports and the implemented decisions are in
`docs/research/ANALYSIS-2026-12-25.md` (Russian).

## 1. Sign probe (MC-265322) — on by default

The server places a phantom oak sign below the player, writes `translate`/`keybind` components into
`front_text`, opens the sign editor and closes it in the same tick. The client resolves the
components with its own language and keybind tables and sends the resolved text back in
`Update Sign`; the packet is cancelled and the real block restored.

| Setting | Default | Meaning |
|---|---|---|
| `probes.sign.enabled` | `true` | switch |
| `probes.sign.keys-per-sign` | `3` | probe keys per sign; the nonce is the next line |
| `probes.sign.timeout-ticks` | `40` | reply deadline before a batch counts as no reply |
| `probes.sign.retry-on-no-reply` | `true` | retry a timed-out batch once |
| `probes.sign.wrap` | `PERCENT_S` | `PLAIN`, `PERCENT_S` (`translate("%s", probe)`), `WITH` (nested twice) |
| `probes.sign.control-key` | `key.forward` | keybind used as the filter control |
| `probes.sign.max-keys` | `48` | upper bound of keys per join |
| `probes.sign.probe-y-offset` | `-3` | preferred offset below the feet |

* The nonce follows the probe keys (line `keys.size()`), so a late or foreign `Update Sign` can never
  be read against the wrong batch.
* A keybind id that is not registered is echoed raw by a vanilla client; it is treated as
  "not installed", not as a filter. Only a translation key echoed raw, or a raw control line, is a
  filter signal.
* The random fallback sits on the innermost component only: a fallback on the outer `%s` replaces the
  format pattern and would make every client answer the fallback (found on live 1.21.11).
* NBT is encoded per `User#getClientVersion()`: JSON strings up to 1.21.4, structured components from
  1.21.5.

## 2. Anvil probe — off by default

Opens a virtual anvil whose input item carries a translatable custom name; the client resolves it
into the name field and sends the result in `Name Item`. The screen is visible for a moment, so it
is off by default and only runs after the sign probe was blocked.

| Setting | Default |
|---|---|
| `probes.anvil.enabled` | `false` |
| `probes.anvil.only-when-sign-blocked` | `true` |
| `probes.anvil.timeout-ticks` | `40` |
| `probes.anvil.max-keys` | `6` |

## 3. Pack shim — off by default, silent

Serves a generated resource pack from an embedded HTTP endpoint (`probes.pack.bind/port`, or
`public-url` behind a proxy). The pack is visually empty: every language contains shim values for
the probed translation keys plus a canary, empty strings for the resource-pack notification keys and
a fully transparent system toast sprite, so no plaque appears in the corner when the pack loads or
when a later probe pack fails.

**Extraction protection** (`probes.pack.protection: OBFUSCATED`, default): the archive is written by
`ObfuscatedZipWriter`, modelled on PackSquash's `disregard` conformance level. Local file headers
carry no name, sizes or checksum and claim STORED while the data is deflated; central directory
checksums are XORed with a seed-derived key, disk numbers are invalid, and the archive starts with a
fake end-of-central-directory signature. Minecraft reads the pack through the central directory
(verified live on 1.21.11: the pack loads and shim values resolve); `Expand-Archive` fails with
"Split or spanned archives are not supported", `tar` lists nothing and Python `zipfile` refuses to
read entries ("File name in directory … and header b'' differ"), although central directory names
remain listable — they must be, for the client. This is obfuscation, not encryption; true encryption
is impossible server-side without a client mod, because vanilla Minecraft must read every file.

| Response with pack `LOADED` | Meaning |
|---|---|
| shim value (`PACK_SHIM`) | pack applied, key not filtered, mod not installed |
| mod's own label (`PACK_LABEL`) | mod installed and its language wins over the pack |
| raw key (`RAW_KEY`) | translation filter |
| fallback (`FALLBACK`) | key hidden (ExploitPreventer 1.2.0 resolves filtered keys to the fallback) |
| pack state `BYPASSED`/`FAILED` | pack declined, discarded, failed to load or timed out |

| Setting | Default |
|---|---|
| `probes.pack.mode` | `OFF` (`OFF`, `JOIN`, `MANUAL`) |
| `probes.pack.required` | `true` |
| `probes.pack.bind` / `port` | `0.0.0.0` / `0` (ephemeral) |
| `probes.pack.public-url` | empty |
| `probes.pack.wait-timeout-ticks` | `200` |
| `probes.pack.keep-after-probe` | `true` |
| `probes.pack.silent` | `true` |

Limit observed on 1.21.11: a client whose per-server resource-pack mode is still "prompt" shows the
vanilla "This server requires a custom resource pack" screen for a required pack. The shim is
silent only for players who have already accepted a server pack on that server (their client
remembers it and answers ACCEPTED automatically). With `required: false` the prompt is skipped but
the client silently ignores the push.

## 3b. Passive mod channels — on by default

`probes.mod-channels.enabled` (default `true`) inspects client-to-server custom payloads of known
mods without sending anything to the client:

| Channel | Mod / meaning |
|---|---|
| `voicechat:request_secret` | Simple Voice Chat; the 4-byte big-endian int is the compatibility version (`compat=<int>`). |
| `voicechat:client_state`, `join_group`, `create_group`, `leave_group` | Simple Voice Chat, no version. |
| `voicechat:secret`, `state`, `states`, `remove_state`, `add_group`, `remove_group`, `joined_group`, `add_category`, `remove_category` | Registered server-to-client only in SVC. A client sending one is a direction violation (`channel-direction`, weight 10, `CONFIRMED_CHEAT` unless `EVASION`). |
| `emotecraft:emote`, `emotecraft:stream` | Emotecraft; the leading big-endian int is the protocol version (`protocol=<int>`, 8 on the current `dev` branch). |

Passive mods are treated like resolved mods by `mods.yml` (whitelist skips them completely; blacklist
confirms `CONFIRMED_CHEAT`; strict whitelist escalates unlisted ones). Unknown channels are ignored
and no payload bytes are stored. Profiles contain `passiveMods` and `channelViolations`.

## 4. Brand, channels, known packs — passive, on by default

`minecraft:brand` and `minecraft:register` are collected from the configuration and play phases even
before `PlayerJoinEvent` (the session is created lazily from the packet). Known packs come from the
configuration phase `select_known_packs` exchange.

* `vanilla`/`minecraft` brand with `fabric:*`/`c:*` channels → brand spoof.
* Hard-coded client brands (`lunarclient:v2.21.33-2612`, `lunarclient:1.20.4`, `lunarclient:1.20.1`,
  `CB`) → known spoof.
* Lunar/Feather brand without its own channels → contradiction.
* Non-`minecraft` known pack → mod signal.

On the 1.21.11 test client Fabric API 0.141.7 did not report extra known packs; the collector is
ready for clients that do.

## 5. Localhost pack URL — off by default

Sends an optional pack URL `http://127.0.0.1:<port>/default/img/steve.png` with a dummy SHA-1. A
normal client fails the download (`FAILED_DOWNLOAD`), LiquidBounce Nextgen keeps an HTTP server on
15000 and answers ACCEPTED/DOWNLOADED/FAILED_RELOAD. One configured port, never a scan. Requires the
silent pack so the failure toast stays hidden (`probes.stealth.allow-without-pack` overrides, with a
warning).

## 6. Cache fingerprint — off by default, privacy-gated

TrackPack technique: fixed pack ids/SHA-1 with a dead URL. Verified on 1.21.11: a cached pack goes
ACCEPTED → DOWNLOADED → SUCCESSFULLY_LOADED without network access, a missing one ends in
FAILED_DOWNLOAD (DISCARDED is still treated as cached). Packs must be pushed one at a time — a burst
of four pushes in one tick only produced a status for the last pack. A new device (mask 0) is
enrolled by sending real URLs for half of the packs once; the next join yields a non-zero mask.
Requires `fingerprint.cache.acknowledge-privacy: true`, the silent pack, and at least one configured
pack. It is a device identifier, not a cheat signal: it is never used for classification, alerts or
punishment, only for device bans when Essentials integration is enabled (`docs/ESSENTIALS.md`). See
`docs/PRIVACY.md`.

The probe runs once per join **after** the player's probe run is classified and pushes its packs with
`addResourcePack`. `setResourcePack` replaces the server's single resource-pack slot on the client,
so pushing cache packs while the shim is loading displaced the shim and left every shim key
unanswered (fixed in 2.1.1).

## Verified limitations

| Client | Result on 1.21.11 (live) |
|---|---|
| Vanilla + Fabric API (no mods) | all probes fallback → `CLEAN` |
| Simple Voice Chat | `key.push_to_talk` resolved → `LIKELY_MOD` (utility) |
| Meteor Client 82 | `key.meteor-client.open-gui` + `open-commands` + category resolved → `CONFIRMED_CHEAT` (2+ signals) |
| Wurst 7.52 | keys are not in the lang system → no resolution; brand `fabric`; `LIKELY_MOD` from the voice chat canary only. Wurst is invisible to translation probing, as expected |
| ExploitPreventer 1.2.0 | resolves non-allowed keys to the probe fallback (also for shim keys), so it looks like an absent mod with the pack loaded. It is not detected by the sign/shim vectors; a raw-key filter like OpSec is |
