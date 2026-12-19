# Changelog

## 1.1.1

* Removed the `/antihide ban`, `/antihide unban` and `/antihide device` commands added in 1.1.0,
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
  `CONFIRMED_CHEAT` without a second signal. Commands `/antihide whitelist …` and
  `/antihide blacklist …` persist changes to `mods.yml`.
* **Cache-fingerprint device service** — TrackPack-style probe activated by the privacy gate:
  packs are pushed one at a time (the 1.21.11 client drops earlier pushes of a burst), a cached
  pack answers `SUCCESSFULLY_LOADED`/`DISCARDED`, a missing one `FAILED_DOWNLOAD`, a new device is
  enrolled by sending real pack URLs for half of the packs once. Device ids and account links are
  stored in `devices.json`.
* **EssentialsX bans with the device id** — `/antihide ban|unban|device`, automatic punishment and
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
* **AntiCheat integration** — one `antihide` external check, one flag per confirmed result with class,
  mods and evidence in verbose; native alerts and punishment optionally suppressed.
* **Guards** — Bedrock/Floodgate exclusion, bypass permission, game-mode and TPS skips, join delay,
  max concurrent players, batch timeout, single retry, per-player sessions.
* **Commands** `/antihide status|stats|check|scan|profile|reload`, MiniMessage alerts in
  `messages.yml`, JSON profile per classification, `AntiHideApi` service and
  `PlayerClientClassifiedEvent`.
* 123 unit tests. Live validation on Paper 1.21.11 against vanilla, Simple Voice Chat, Meteor Client,
  Wurst, ExploitPreventer and with the silent pack — see `docs/VALIDATION.md`.
