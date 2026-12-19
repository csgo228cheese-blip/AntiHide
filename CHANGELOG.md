# Changelog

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
