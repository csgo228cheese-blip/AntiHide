# Live validation (2026-12-18 / 19)

Server: cloned Paper 1.21.11 build 132 (`testserver-ah`, port 25622, RCON 25643), PacketEvents
2.15.1, AntiCheat `2.3.75-c8a0c55`, Java 25 runtime. Clients: the shared client-rig instance
(`ah-test`: Fabric API 0.141.7, Simple Voice Chat 2.6.27, plus one test mod per run), launched
through PolyMC with quickplay to `127.0.0.1:25622`; assertions through `/antiscope stats|check`
over RCON and the JSON profile in `plugins/AntiScope/profiles/`.

| # | Client | Result | Evidence |
|---|---|---|---|
| 1 | Vanilla + Fabric API (no mods) | `CLEAN` path verified: every probe `FALLBACK`, control `key.forward` resolved | `observations` all FALLBACK except `key.forward=RESOLVED` |
| 2 | + Simple Voice Chat | `LIKELY_MOD` (utility), no alert | `key.push_to_talk` resolved (keybind), `voicechat:*` channels |
| 3 | + Meteor Client 1.21.11-82 | `CONFIRMED_CHEAT`, score 12 → 13 | `key.meteor-client.open-gui`, `key.meteor-client.open-commands`, `key.category.meteor-client.meteor-client` resolved; 2+ independent signals |
| 4 | + Wurst 7.52 | `LIKELY_MOD` (voice chat only), no false positive | `key.wurst.zoom` fallback; Wurst hides its keys from the lang system |
| 5 | + ExploitPreventer 1.2.0 | `LIKELY_MOD` (voice chat only); filter invisible | `descriptions.combat.aura=FALLBACK` (EP resolves blocked keys to the probe fallback); with the shim pack loaded still `FALLBACK` |
| 6 | Pack shim on a clean client | pack `LOADED`, absent-mod keys `PACK_SHIM` | `descriptions.combat.aura=PACK_SHIM`, `settings.antiXrayMode=PACK_SHIM`, … |
| 7 | Pack shim with Meteor | pack `LOADED`, Meteor keys `PACK_LABEL` → `CONFIRMED_CHEAT` | `key.meteor-client.open-gui=PACK_LABEL`, `key.category.meteor-client.meteor-client=PACK_LABEL` |
| 8 | Pack shim with banned mystery key, visible check | silent, no plaque in the corner | screenshot after reload shows no toast; `system.png` transparent and toast keys blanked |

## Bugs found live and fixed

1. **Keybind keys echoed raw by vanilla.** A `keybind` probe whose id is not registered is echoed raw
   by a vanilla client. It is now classified as `FALLBACK` for `KEYBIND` keys; only `TRANSLATE` keys
   echoed raw count as a filter.
2. **`%s` wrapper with an outer fallback.** `translatable("%s", probe).fallback(fb)` makes the client
   replace the format pattern with the fallback, so every probe answered the fallback. The fallback
   now sits on the innermost component only.
3. **Last batch nonce position.** With fewer than three keys the nonce is at line `keys.size()`, not
   at line 3. `SignBatch.matches` now uses the actual index (was: 2 `NO_REPLY` per run).
4. **Configuration-phase signals.** Brand and known packs arrive before `PlayerJoinEvent`; the
   passive listener now creates the session lazily from the packet (brand was `unknown`).
5. **Async event.** `PlayerClientClassifiedEvent` was fired synchronously; now on an async task.
6. **Pack metadata.** `pack_format: 15` + `supported_formats` was rejected on 1.21.11 ("declares
   support for version newer than 64, but is missing mandatory fields"); `min_format`/`max_format`
   added and `pack_format` set to 64.
7. **Resource pack delivery.** Sent through PacketEvents `ResourcePackSend` the client never
   answered; switched to Paper's `Player#setResourcePack` with `PlayerResourcePackStatusEvent`.

## Not covered live

* Paper 26.4 runtime: the structured NBT branch (≥1.21.5) is the one exercised on 1.21.11; the JSON
  branch (<1.21.5, e.g. 1.21.4) is covered by unit tests (`SignNbtTest`) only.
* Anvil probe (off by default): evaluator is unit-tested; the visible screen path was not exercised
  live.
* Localhost and cache-fingerprint probes (off by default): pure logic unit-tested; no live
  LiquidBounce / cache-cache confirmation run was performed in this pass.
* A client with `after-accept` resource-pack state: the shim applied automatically on later joins of
  the same instance after one manual "Proceed" click; a fresh profile sees the vanilla required-pack
  screen once (documented in `docs/VECTORS.md`).

## 1.1.0 live validation (2026-12-19)

Server: same clone, plus EssentialsX 2.22.0. Clients: the `ah-test` rig instance.
Note: the `/antiscope ban` and `/antiscope unban` commands used in scenarios 5–6 were removed in
1.1.1; those rows document the underlying Essentials device-ban behaviour, which is now reached
through staff `/ban` and the blacklist `BAN` action.

| # | Scenario | Result |
|---|---|---|
| 1 | Obfuscated probe pack (`protection: OBFUSCATED`) on a real 1.21.11 client | pack `LOADED`; shim keys resolve (`PACK_SHIM`); no plaque in the corner |
| 2 | Reading the same pack with desktop tools | `Expand-Archive`: "Split or spanned archives are not supported"; `tar`: no entries; Python `zipfile`: `BadZipFile: File name in directory 'pack.mcmeta' and header b'' differ`; Java `ZipFile` (what Minecraft uses) reads every entry |
| 3 | Cache fingerprint, first join | 4 dead-URL packs: `FAILED_DOWNLOAD` for all → mask 0 → enrolment of two real packs (`SUCCESSFULLY_LOADED`) |
| 4 | Cache fingerprint, next join | two cached packs `SUCCESSFULLY_LOADED`, two `FAILED_DOWNLOAD` → mask 3 → device `3` stored in `devices.json` |
| 5 | `/antiscope ban ooooomagad 1h test-ban` | ban list entry "banned by AntiScope: test-ban"; `device-bans.json` linked to device `3` with 1h expiry |
| 6 | `/antiscope unban ooooomagad` | account pardoned, device ban removed |
| 7 | Native console/RCON `ban ooooomagad native3` | ban-list poll mirrored it to device `3` (`source: Essentials`) |
| 8 | Account pardoned via Essentials `/unban`, client rejoins | device ban re-applied: "Device 3 is banned (native3): banning ooooomagad", Essentials ban + kick, 0 players online |
| 9 | Strict whitelist with `voicechat` allowed | `CLEAN` (whitelisted mod ignored) |
| 10 | Whitelist enabled, `voicechat` removed | `CONFIRMED_MOD` with `not-whitelisted: voicechat` |
| 11 | Blacklist `voicechat` action `KICK` | player kicked with "[AntiScope] Blacklisted mod" |

Issues found live and fixed in this pass:

* A burst of four cache-probe pushes in one tick only produced a status for the last pack; the probe
  now pushes one pack at a time and continues on each final status.
* On 1.21.11 a *cached* pack reports ACCEPTED → DOWNLOADED → SUCCESSFULLY_LOADED (no network), not
  DISCARDED; the handler now counts SUCCESSFULLY_LOADED/DISCARDED as a cache hit and
  FAILED_DOWNLOAD/INVALID_URL/DECLINED/FAILED_RELOAD as a miss.
* RCON and console bans do not fire `PlayerCommandPreprocessEvent`/`ServerCommandEvent` in Paper, so
  native-ban capture uses a 5-second ban-list poll instead.
* A shim pack pushed ~2 s after join was sometimes ignored by the client (still loading the world);
  the default join delay is now 100 ticks.

## 2.1.1 live validation (2026-12-20)

Reported symptom: resource-pack mod detection stopped working on a build with the cache fingerprint
enabled (`pack:bypassed`, every translate key `FALLBACK`).

Root cause: the cache probe was scheduled 60 ticks after join and pushed its packs with
`setResourcePack`, which replaces the server's single resource-pack slot on the client. The client
log showed one server pack at a time: the shim (`server/00000000/<id>`) was replaced by the cache
packs (`server/00000001/...a0`, `server/00000002/...a1`) while it was still loading, so the shim
never reached `LOADED` (20 s timeout -> `BYPASSED`) and the probes ran with no shim language.
The obfuscated pack itself was fine: with the cache probe disabled the same build answered every
shim key (`AH_*`, `PACK_SHIM`).

Fix: the cache probe starts only after the player's probe run is classified (once per join, cleared
on quit/reload) and pushes with `addResourcePack`, which adds a pack without replacing the shim.

Live run on `testserver-ascope` (Paper 1.21.11, AntiScope 2.1.1, pack `JOIN`, cache fingerprint
enabled with 4 packs, client: Fabric API + Simple Voice Chat + Wurst):

| Check | Result |
|---|---|
| Sign probes after shim `LOADED` | 16 `PACK_SHIM`, 2 `PACK_LABEL` (`key.forward`, `key.push_to_talk`), 8 `FALLBACK` (keybinds) |
| Classification | `LIKELY_MOD`, evidence `pack-label:voicechat:key.push_to_talk`, `channel:mod channel registered` |
| Cache probe order | `cache fingerprint: probe start` only after the last sign reply; `mask=3`, device `3` recorded |
| Client resource stack | shim and cache packs coexist: `server/00000000/9c80f1bb...` with `server/00000001/00000000-...a0` / `...a1` |
| Unit tests | 156 tests green (`CacheFingerprintServiceTest.cachePacksAreAddedWithoutReplacingTheShimPack`) |

## 2.1.3 live validation on Paper 26.3 (Minecraft 26.3)

Server: local `officialserver` on Paper 26.3 build 277 (Java 25), AntiScope 2.1.3, PacketEvents
2.15.1. Client: isolated real Minecraft 26.3 Fabric client (`26.3` instance, Fabric API 0.170.0,
Meteor Client 26.3-60, Sodium, Xaero, Baritone, Iris, etc.), launched directly with the user's
PolyMC libraries; no client-side test mod was added.

| Check | Result |
|---|---|
| Static pack URL (`https://github.com/csgo228cheese-blip/AntiScope/releases/download/v2.1.3/antiscope-probe-pack.zip`, default `OBFUSCATED`) | Client `DownloadQueue` downloads the asset, reloads resources, profile `pack: LOADED` |
| Sign probe on fresh 26.3 join | All batches answered; Meteor Client keys return `PACK_LABEL`; profile `CONFIRMED_CHEAT`, `mods: [meteor-client, xaero-minimap]` |
| Slow-client retry | Server log shows `sign probe resent ...` with the same nonce after the first 120-tick timeout |
| Previous 40-tick timeout reproduction | Queued replies arrived together ~9 s after the first batch; old batches became `unmatched UpdateSign`, producing `SUSPICIOUS` and losing Meteor keys |
| Pack prompt note | A fresh client profile shows the vanilla server-pack prompt first; the 300-tick wait gives the player time to accept before sign probes start |

Production cause of the missing checks: `probes.pack.mode: "OFF"`, `probes.sign.on-join: false`,
no reachable pack URL (only game port exposed) and the old 40-tick sign timeout. Production
AntiScope 2.1.3/config uploaded with static pack URL; restart required.

## 2.2.0 server.properties pack mode live validation on Paper 26.3

Server: local `officialserver` on Paper 26.3 build 277 with `server.properties`:
`resource-pack=<v2.1.3 static asset>`, `resource-pack-sha1=869ee64e...`, `resource-pack-id=6f2c1d3a-4b5e-4c7d-9e8f-0a1b2c3d4e5f`,
`require-resource-pack=true`; AntiScope 2.2.0 with `probes.pack.mode: SERVER`,
`probes.pack.server-id` matching. Client: isolated real Minecraft 26.3 Fabric client.

| Check | Result |
|---|---|
| Server pack delivery | Client downloads the pack during the configuration phase; status packets arrive before `PlayerJoinEvent` |
| Status tracking | PacketEvents listener logs `ACCEPTED -> WAITING`, `DOWNLOADED -> WAITING`, `SUCCESSFULLY_LOADED -> LOADED`; pre-join session keeps `packState=LOADED` |
| Join probe | `begin probe ... packMode=SERVER, packState=LOADED`; sign batches sent; manual scan replies `PACK_SHIM`/`PACK_LABEL`, `CONFIRMED_CHEAT` Meteor Client |
| Pack spoof / defender | Covered by unit tests (`ClientClassifierTest`, `DefenderPolicyTest`); live defender-mod run not completed because the test client later disconnected with an unrelated `ClientboundSetEntityDataPacket` protocol error |

Production deployed with AntiScope 2.2.0, `probes.pack.mode: SERVER`, matching `server-id`,
`require-resource-pack=true` and `defender.mode: KICK`; restart required.

## 2.2.1 command output, alert and tab fixes

| Check | Result |
|---|---|
| Unit tests | 181 tests green (`mvn test`), including `MessageCatalogTest` (plain-string keys, RU/EN key parity, dot-path conflict rejected, per-line MiniMessage parse without leaked tags, player-locale/console selection) and case-insensitive tab prefix tests |
| Live on `officialserver` (Paper 26.3, RCON) | `status`, `status <stored>`, `stats <stored>`, `check <offline>`, usage, `whitelist add/list/remove`, `blacklist add/list/remove`, `reload` all render balanced multi-line output without literal `</gray>` tags; `en_EN` and `ru_RU` both verified |
| Alert template | Production log for Crithel showed `MemorySection[path='alert', root='YamlConfiguration']` instead of the alert text: the bundled `messages.yml` declared both `alert` and `alert.console`, and the dotted key turned `alert` into a YAML section. `alert.console` (unused) removed; `Messages.rawString` accepts only plain strings; alert now shows player, class, score and mods on two lines |
| Tab completion | `filterPrefix` lower-cases each option (names like `Crithel` matched `cr`/`C` before only with an empty argument); `status` completes online + stored player names like `stats` |
| Production profile after relog | Crithel (survival, after `/antiscope reload` with `CREATIVE` removed from `skip-gamemodes`): `CONFIRMED_CHEAT`, score 10, mods `meteor-client, xaero-minimap`, 26 observations, `pack: LOADED` |

## 2.3.0 immediate brand detection live validation

Server: `testserver-ascope` (Paper 1.21.11, online-mode=false), AntiScope 2.3.0, PacketEvents
2.15.1. Clients: mineflayer 4.39.1 bots with custom `brand` option (sends `minecraft:brand` after
login). Tool: `tools/antiscope_brand_probe.js` (7 checks) and a probe-disabled duplicate check.

| Check | Result |
|---|---|
| Cheat brand `CumClient` (bot `BrandCum`) | Log at login: `[AntiScope] CRITICAL BrandCum — known cheat client brand`, `brand: CumClient`, `class: CONFIRMED_CHEAT - cheat client`; `alerts` 0 -> 1 before the 40-tick join probe delay; no duplicate on the next tick |
| Unexpected brand `TotallyCustomClient` (bot `BrandCustom`) | `[AntiScope] CRITICAL BrandCustom — unexpected client brand`; `alerts` 1 -> 2 |
| Control brands `vanilla`, `fabric` | No critical alert, `alerts` unchanged |
| Duplicate suppression + classification (sign/pack off, delay 5 ticks) | `BrandDup` with `CumClient`: exactly one `CRITICAL` log line; `/antiscope check BrandDup` shows `CONFIRMED_CHEAT` with `brand-cheat CumClient (weight 10)`; `/antiscope stats BrandDup` shows class `CONFIRMED_CHEAT`, detection `brand-cheat:CumClient x1` |
| Unit tests | 191 green (`BrandNormalizerTest`, `ClientClassifierTest` brand-only cases, `ConfigLoaderTest` brand rules, `MessageCatalogTest` escaping and critical templates) |

## 2.4.0 pack download verification live validation

Server: `testserver-ascope` (Paper 1.21.11, online-mode=false), AntiScope 2.4.0, PacketEvents
2.15.1; `probes.pack.mode: JOIN`, `public-url: http://127.0.0.1:25799`, sign probe off, join delay
5 ticks, defender mode ALERT. Tool: `tools/antiscope_pack_download_probe.js` with mineflayer bots.
Mineflayer's `resourcePack` plugin sends `ACCEPTED` + `SUCCESSFULLY_LOADED` without downloading; the
legit bot additionally fetched the pushed URL over HTTP before accepting.

| Check | Result |
|---|---|
| Spoofed status (`PackSpoof`, no HTTP request) | `EVASION`, evidence `defender:pack-not-downloaded (weight 5)`, score 5; server log: `Probe pack reported SUCCESSFULLY_LOADED for PackSpoof without an HTTP request to <token>.zip (spoofed pack status)` |
| Spoof profile JSON | `"class":"EVASION"`, `"pack":"LOADED"`, `"packDownloadMissing":true`, `"evidence":["defender:pack-not-downloaded"]` (strict `JSON.parse` succeeds) |
| Legit status (`PackLegit`, fetched unique URL) | HTTP 200, 110318 bytes; `/antiscope check` = `CLEAN — clean client`, no evidence; profile `"packDownloadMissing":false`, `"pack":"LOADED"` |
| Per-push uniqueness | Two pushes logged different URLs (tokens) and different SHA-1 values (`2edebb...`, `b056c0...`, later run `7a54a7...`); each new pack included the random nonce entry |
| Unit tests | 195 green (`PackBuilderTest` nonce, `PackHttpServerTest` fetched/released token, `ClientClassifierTest` pack-not-downloaded/verified, `ConfigLoaderTest` default) |