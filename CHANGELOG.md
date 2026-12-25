# Changelog

## 2.5.0

* **Passive mod channels (`probes.mod-channels.enabled`, default `true`):** AntiScope now reads
  client-to-server custom payloads of known mods without sending anything to the client.
  * Simple Voice Chat: `voicechat:request_secret` yields mod `voicechat` with its compatibility
    version (`compat=<int>`); `client_state`, `join_group`, `create_group`, `leave_group` mark the
    mod without a version.
  * A server-to-client-only SVC channel sent by the client (`voicechat:secret`, `state`, `states`,
    `remove_state`, `add_group`, `remove_group`, `joined_group`, `add_category`, `remove_category`)
    is a direction violation: evidence `channel-direction` (weight 10), class `CONFIRMED_CHEAT`
    unless the result is `EVASION`. Legitimate SVC clients never send these.
  * Emotecraft: `emotecraft:emote` and `emotecraft:stream` mark mod `emotecraft` with the protocol
    version from the packet header (`protocol=<int>`).
  * Unknown channels are ignored; no payload is stored. Passive mods participate in the `mods.yml`
    whitelist/blacklist policy exactly like resolved keys (whitelisted mods are ignored completely;
    blacklisted mods confirm `CONFIRMED_CHEAT`; strict whitelist escalates unlisted passive mods).
  * Profiles gain `passiveMods` and `channelViolations`; observed mod channels are added to the
    persistent channel statistics.
* **Emotecraft sign-probe keys:** `key.emotecraft.fastchoose`, `key.emotecraft.stop` (keybinds) and
  `key.category.emotecraft.keybinding` (translation) added as `UTILITY` keys.
* **Research analysis:** `docs/research/ANALYSIS-2026-12-25.md` reviews the three new deep-research
  reports against upstream sources (SVC 26.4, Emotes dev, OpSec-Enhanced, NeoForge advisories,
  CVE-2026-114938) and records what is implemented, rejected or deferred.
* **Tests/live:** 210 unit tests green (7 new `ModChannelsTest`, classifier/session/config/key
  cases). Live on Paper 1.21.11 with mineflayer: SVC request version → `LIKELY_MOD`; Emotecraft
  protocol version → `LIKELY_MOD`; C2S `voicechat:secret` → `CONFIRMED_CHEAT (12)` with
  `channel-direction:voicechat:secret` and a server alert; unknown custom channel → `CLEAN`.

## 2.4.0

* **Resource-pack download verification (`JOIN`/`MANUAL` mode):** every push now builds a fresh pack
  with a random nonce entry (new SHA-1) and gets a unique URL token, so a client cannot satisfy the
  probe from its resource-pack cache. The embedded `PackHttpServer` records whether the token was
  actually requested over HTTP. If the client reports `SUCCESSFULLY_LOADED` without a request, the
  session is marked `packDownloadMissing`, classified as `EVASION` with evidence
  `defender:pack-not-downloaded` (weight 5, handled by the `defender` policy) even when sign probes
  are off; the profile JSON contains `"packDownloadMissing": true`. Legitimately downloaded packs
  stay `CLEAN`. Static `.zip` URLs and `SERVER` mode have no request accounting and skip the check
  (`probes.pack.verify-download: true` default).
* **Token lifecycle:** per-push pack bytes and request flags are released on final status, timeout,
  quit and stop instead of accumulating for the lifetime of the server.
* **Profile JSON fix:** profiles now escape control characters (`\u0006` in a client brand used to
  make the file invalid JSON for strict parsers).
* **Tests/live:** 195 unit tests green (nonce pack bytes/hash, HTTP fetched/released token, classifier
  `pack-not-downloaded`, config default). Live on Paper 1.21.11 with mineflayer: `PackSpoof` claimed
  `SUCCESSFULLY_LOADED` without an HTTP request -> `EVASION`, `defender:pack-not-downloaded`,
  profile flag true; `PackLegit` downloaded the unique URL bytes -> `CLEAN`, profile flag false.

## 2.3.0

* **Immediate client-brand detection:** `minecraft:brand` is checked as soon as the brand packet
  arrives (and again on join if the packet came during configuration), without waiting for the
  join delay, pack wait or sign probes. Vanilla, mod loaders (`fabric`, `quilt`, `forge`,
  `fml,forge`, `neoforge`, `liteloader`, `rift`, ...), versioned forms (`forge 47.2.0`,
  `lunarclient:v2...`) and well-known legitimate clients are expected. Any other non-empty brand
  (`CumClient`, `TotallyCustomClient`, ...) raises a **critical alert** in chat/console with the
  brand and class, and a matching word from the cheat brand list (`Wurst`, `CumClient`, `Meteor`, ...)
  gives the "known cheat client brand" wording. Control characters are stripped from the displayed
  brand and placeholder values are MiniMessage-escaped.
* **Classification:** `brand-cheat` (cheat word) and `brand-unexpected` (strict allow-list miss)
  evidence, weight 10; either one alone classifies the player as `CONFIRMED_CHEAT` (unless the
  result is `EVASION`, which keeps its own priority). The independent-signal count includes the
  brand; the later probe classification does not repeat the critical alert for the same join.
* **Config (`probes.brand`):** new `strict` (default `true`), `allow` and `cheat` lists with built-in
  defaults when the keys are absent from an old config; existing `enabled` still switches brand
  collection off. Bedrock (when skipped) and `antiscope.bypass` players do not receive brand alerts.
* **Readability/security:** placeholder values in message templates are escaped (`<` and `\`), so a
  client-controlled brand cannot inject MiniMessage tags; stored-profile brand display strips
  control characters.
* **Tests/live:** 191 unit tests green (brand verdicts, allow/cheat precedence, strict off, classifier
  brand-only `CONFIRMED_CHEAT`, config defaults/overrides, message escaping and critical templates).
  Live on Paper 1.21.11 with mineflayer bots: 7/7 checks (`CumClient` and a custom brand alert
  immediately with alerts count 1/2 before probes, no duplicate, vanilla/fabric silent) plus a
  probe-disabled run confirming one critical alert, `brand-cheat` evidence in `/antiscope check` and
  `CONFIRMED_CHEAT` in `/antiscope stats`.

## 2.2.1

* **Human-readable command output:** `/antiscope` commands now print structured multi-line
  reports instead of one long raw line: class names with a plain-language explanation
  (`CONFIRMED_CHEAT — cheat client`), sorted mod lists, formatted timestamps, capped evidence
  and detection lists with "… and N more", section headers for linked accounts/devices, and
  per-entry whitelist/blacklist listings. Usage prints a full command reference.
  `/antiscope status <player>` is now supported and shows a player card (class, mods, client
  brand, pack state, channels, observations, joins, last seen) for online or stored players.
* **Alert text fixed:** the bundled `messages.yml` defined both `alert` and `alert.console`;
  the dotted key turned `alert` into a YAML section, so chat/console alerts rendered as
  `MemorySection[path='alert', root='YamlConfiguration']`. Removed the unused `alert.console`
  key, made message resolution ignore non-string values, and alerts now show the player, class,
  score and mods on two lines.
* **Localization:** players with a Russian client locale now get the bundled Russian catalog
  even when no `messages_ru_RU.yml` exists in the plugin folder; a file on disk still overrides
  it, and missing RU keys fall back to bundled RU and then English.
* **Tab completion:** player names are matched case-insensitively, so suggestions no longer
  disappear after typing the first letter (`cr` → `Crithel`); `status` now completes player
  names (online + stored), as do `stats`, `check`, `scan` and `profile`.

## 2.2.0

* **Server-delivered pack (`probes.pack.mode: SERVER`).** AntiScope no longer has to push the
  shim pack itself. Point `server.properties` at the static release pack:
  `resource-pack`, `resource-pack-sha1`, `resource-pack-id`, `require-resource-pack=true`, set
  `probes.pack.mode: SERVER` and the same UUID in `probes.pack.server-id`. AntiScope reads the
  client's resource-pack status packets directly via PacketEvents in both the configuration and
  play phases (Paper does not deliver `PlayerResourcePackStatusEvent` for configuration-phase
  packs on 26.3), so the pre-join `ACCEPTED -> DOWNLOADED -> SUCCESSFULLY_LOADED` sequence is
  tracked and the sign probe waits for the pack state before starting.
* **Pack-bypass / spoof detection.** With the pack reported `LOADED`, a client must answer at
  least one shim translation key with its `AH_*` value. No shim answer at all (for example
  ExploitPreventer/OpSec fallback filtering or a faked `SUCCESSFULLY_LOADED` without applying the
  pack) is classified as `EVASION` with `defender:pack-spoofed`; a loaded pack with no valid sign
  reply is `defender:sign-blocked`. Declined/failed/timed-out required packs keep the
  `pack:bypassed`/`failed` evidence.
* **Defender policy (`defender` section).** `mode: OFF | ALERT | KICK | BAN` (default `KICK`)
  applies to translation filters, pack spoofing, blocked sign probes and (configurable) bypassed
  packs. `KICK` disconnects the player on every join until the defender/anti-detection mod is
  removed; once removed the next join is clean and allowed. `BAN` uses `ban-duration` (empty =
  permanent) and the existing Essentials/AntiEvasion device-ban path. `no-reply` and
  `pack-bypass` toggles allow tuning the softer signals.
* **Docs/tests:** config comments and detection docs updated; tests cover SERVER config parsing,
  invalid server-id/defender mode fallback, pack spoof / sign-blocked classification and defender
  policy decisions.

## 2.1.3

* **26.3 slow-client sign probe fix:** the first timed-out batch is now **re-sent unchanged**
  (same position, nonce, fallbacks and keys) instead of generating a new nonce that orphaned a
  late reply. `probes.sign.timeout-ticks` default raised from 40 to 120 ticks (6 s, 12 s with the
  one resend), which lets a 26.3 client that queues sign screens during world load answer the
  first batch and keeps the remaining batches in order. The pack wait timeout default is 300 ticks
  (15 s) so the first-join vanilla server-pack prompt is not replaced by sign probes too early.
* **Static probe pack URL:** `probes.pack.public-url` may now be a complete `http(s)` URL ending
  in `.zip`. AntiScope then pushes that static pack (e.g. a GitHub release asset) and does not
  start the embedded HTTP server or need an exposed extra port. Pack bytes are deterministic for
  the default `keys.yml` (`antiscope-probe-pack.zip` attached to the release).
* **Diagnostics:** pack push timeouts are logged with a warning.
* **26.3 live validation:** on Paper 26.3 with a real Minecraft 26.3 Fabric client the shim pack
  downloads and loads (`PACK_SHIM` replies), and the sign probe resolves `key.meteor-client.*`
  from Meteor Client 26.3-60 (`CONFIRMED_CHEAT`). Missing checks on 26.3 production were caused
  by `probes.pack.mode: OFF`, `probes.sign.on-join: false`, an unreachable pack URL and the old
  40-tick timeout losing queued sign batches.

## 2.1.2

* **Probe pack URL resolution fixed.** With `probes.pack.bind: 0.0.0.0` and an empty
  `probes.pack.public-url` the plugin used to advertise `http://127.0.0.1:<random>` to every
  client, so remote players could never download the shim pack. The URL now uses `public-url`
  when set, otherwise the hostname the player connected to (`Player#getVirtualHost`) plus the
  bound port. Wildcard/loopback addresses are rejected with a clear warning instead of being sent
  to clients. A fixed exposed HTTP port (or `public-url`) is still required behind port-forwarding
  panels/NAT; `server.properties` `resource-pack` is not used and does not need to be enabled.
* **`probes.sign.on-join`** - a separate switch for the virtual-sign probe on normal player join.
  Set it to `false` to skip sign batches/tables at join while still allowing `/antiscope scan` and
  the pack check. `probes.sign.enabled: false` still disables the sign probe everywhere.
* The shim pack push uses `addResourcePack` (instead of `setResourcePack`), failed statuses are
  logged with a warning, and config warnings report invalid public URLs.
* Obfuscated pack compatibility is covered by an additional `ZipFileSystem` read test; Minecraft's
  `FilePackResources` reads packs through `java.util.zip.ZipFile`.

## 2.1.1

* **Fixed resource-pack mod detection when the cache fingerprint is enabled.** The cache probe was
  scheduled 60 ticks after join and pushed its packs with `setResourcePack`, which replaces the
  server's single resource-pack slot on the client. It displaced the shim pack while it was still
  loading, so every shim key was answered with the fallback, the pack ended as `BYPASSED` and the
  run reported `pack:bypassed` with no mod results. The cache probe now starts only after the
  player's probe run is classified (once per join, cleared on quit/reload) and pushes with
  `addResourcePack`, so it no longer replaces the shim pack.

## 2.1.0

* **Renamed the previous ClientScope/AntiHide plugin to AntiScope** - plugin name, Maven artifact,
  package (`dev.serverdev.antiscope`), command `/antiscope` (alias `/as`), permissions
  `antiscope.*`, data folder `plugins/AntiScope`. Existing `plugins/ClientScope` and
  `plugins/AntiHide` configs, profiles and statistics are migrated automatically on first start.
* **Thin-column visibility fix** (AntiCore 1.4.2) - rays and the line-of-sight pass now cross a
  narrow column/1-thick wall (max 7 blocks, horizontal span max 2) instead of leaving a phantom
  fill wall behind it; full walls, floors, ceilings and sealed rooms still block sight.
* **Corner prediction** (AntiCore 1.4.2) - a bounded non-core prediction shell (6 cells through
  open space, within 40 blocks of the eye) is revealed around visible air so turning a corner
  does not wait for the next visibility pass.

## 2.0.0

* **Persistent player statistics** - one JSON file per account under `plugins/AntiScope/stats/`
  records joins and sessions, names, resolved mods with counts and last class, evidence/detection
  history, brands, channels, known packs, last observations, device ids, IP addresses and first/last
  seen timestamps. Maps are bounded and writes are debounced with atomic replacement.
* **Account chains** - `AntiScopeApi#chain`, `chainByDevice`, `statistics`,
  `statisticsByName` and `accountIdByName` resolve the connected component of accounts sharing a
  device id or IP and identify the primary (oldest) account as the owner.
* **Offline stats** - `/antiscope stats <player>` works for offline accounts and shows
  detections, devices and linked accounts.

## 1.2.0

* **One jar for Paper 1.21.0–26.4.0** — compile baseline 1.21 API, Java 21 bytecode,
  PacketEvents 2.15.1; `depend: [packetevents]` so the API is always on the classpath.
* **Device API** — `AntiScopeApi#deviceId(UUID)` returns the recorded cache-fingerprint id;
  `PlayerDeviceIdentifiedEvent` fires asynchronously when a new device id is learned.
* **Locales** — `language: en_EN|ru_RU`, `player-locale: true` (`Player#locale()` ru → Russian,
  other locales → English), `messages_ru_RU.yml`; sender-aware messages in commands/alerts.
* **AntiEvasion compatibility** — README and soft-dependency updated; AntiEvasion is the
  authoritative ban store and consumes the device API/event.

## 1.1.1

* Removed the `/antiscope ban`, `/antiscope unban` and `/antiscope device` commands added in 1.1.0,
  their messages and their tab completion, plus the `integrations.essentials.ban-on-punish` and
  `ban-duration` options. `scoring.punish` again runs `scoring.punish.command` as before.
* The Essentials device parameter itself is unchanged: staff `/ban` and `/tempban` are mirrored onto
  the target's device id and another account on a banned device is banned on join; the blacklist
  `BAN` action bans through Essentials with the entry's duration (empty = permanent).

## 1.1.0

* **Extraction-protected probe pack** — `probes.pack.protection: OBFUSCATED` (default) stores the
  generated pack as a non-conformant ZIP that Minecraft reads through the central directory while
  `Expand-Archive`, `tar` and Python `zipfile` reject it: empty local headers with deflated data,
  XORed central checksums, invalid disk numbers, a fake signature prefix and fixed timestamps for a
  stable SHA-1. `NONE` keeps the plain ZIP for debugging. Obfuscation (PackSquash `disregard`-style),
  not encryption: the vanilla client must read every file without a mod.
* **Mod whitelist and blacklist (`mods.yml`)** — strict whitelist (a detected mod outside `allowed`
  is a violation; whitelisted mods are ignored completely) and blacklist entries with their own
  action (`ALERT`, `KICK`, `BAN`), duration and reason. A blacklisted mod's resolved key confirms
  `CONFIRMED_CHEAT` without a second signal. Commands `/antiscope whitelist …` and
  `/antiscope blacklist …` persist changes to `mods.yml`.
* **Cache-fingerprint device service** — TrackPack-style probe activated by the privacy gate:
  packs are pushed one at a time (the 1.21.11 client drops earlier pushes of a burst), a cached
  pack answers `SUCCESSFULLY_LOADED`/`DISCARDED`, a missing one `FAILED_DOWNLOAD`, a new device is
  enrolled by sending real pack URLs for half of the packs once. Device ids and account links are
  stored in `devices.json`.
* **EssentialsX bans with the device id** — `/antiscope ban|unban|device`, automatic punishment and
  staff `/ban`/`/tempban` narrowing through the Essentials API and the server ban list; device bans
  in `device-bans.json`; on-join enforcement bans another account seen on a banned device.
* **Join delay** default raised from 40 to 100 ticks so the client finishes loading before the pack
  push (a push in the first seconds after join was observed to be ignored).
* 152 unit tests (29 new: obfuscated pack reader, mod policy, ban duration, device and device-ban
  stores, cache fingerprint enrolment). Live validation with EssentialsX 2.22.0 on Paper 1.21.11
  in `docs/VALIDATION.md`.

## 1.0.0

First release.

* **Sign probe (MC-265322)** — phantom oak sign below the player, `translate`/`keybind` components
  wrapped in `translate("%s", …)`, random per-key fallback on the innermost component, nonce binding,
  position check, reply cancellation and block restore. Per-protocol NBT: JSON strings up to 1.21.4,
  structured components from 1.21.5 (chosen per `User#getClientVersion()`).
* **Anvil fallback probe** (off by default) — virtual anvil with a translatable item name, `Name Item`
  reply evaluation.
* **Silent pack shim** (off by default) — in-memory probe pack with shim values for all 144 client
  languages, canary key, blanked resource-pack notification strings and a transparent system toast
  sprite; embedded HTTP endpoint with random per-push paths and stable SHA-1; pack status tracking
  through Paper; `PACK_SHIM` / `PACK_LABEL` / `RAW_KEY` / `FALLBACK` interpretation.
* **Passive signals** — `minecraft:brand`, `minecraft:register`/`unregister` (config and play phases),
  known packs from the configuration phase; brand normalisation, spoof and contradiction rules.
* **Optional privacy vectors** — localhost pack URL probe (LiquidBounce Nextgen, one configured port)
  and TrackPack-style cache fingerprint, both off by default and gated on the silent pack; the cache
  fingerprint additionally requires `acknowledge-privacy`.
* **Classification** — `CLEAN`, `LIKELY_MOD`, `SUSPICIOUS`, `CONFIRMED_MOD`, `CONFIRMED_CHEAT`,
  `EVASION`, with evidence, two-signal requirement for confirmed cheat results, per-player alert
  cooldown and **punishment disabled by default**.
* **Built-in key catalogue** (25 keys: Meteor, Meteor+, Meteorist, LiquidBounce, BleachHack,
  ThunderHack, Aristois, Wurst, Freecam, SeedcrackerX, Advanced XRay, X-to-Xray, Baritone, Litematica,
  Simple Voice Chat canary, Sodium, OptiFine, Xaero, Tweakeroo), user-overridable in `keys.yml`.
* **AntiCheat integration** — one `antiscope` external check, one flag per confirmed result with class,
  mods and evidence in verbose; native alerts and punishment optionally suppressed.
* **Guards** — Bedrock/Floodgate exclusion, bypass permission, game-mode and TPS skips, join delay,
  max concurrent players, batch timeout, single retry, per-player sessions.
* **Commands** `/antiscope status|stats|check|scan|profile|reload`, MiniMessage alerts in
  `messages.yml`, JSON profile per classification, `AntiScopeApi` service and
  `PlayerClientClassifiedEvent`.
* 123 unit tests. Live validation on Paper 1.21.11 against vanilla, Simple Voice Chat, Meteor Client,
  Wurst, ExploitPreventer and with the silent pack — see `docs/VALIDATION.md`.
