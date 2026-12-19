# Live validation (2026-12-18 / 19)

Server: cloned Paper 1.21.11 build 132 (`testserver-ah`, port 25622, RCON 25643), PacketEvents
2.15.1, AntiCheat `2.3.75-c8a0c55`, Java 25 runtime. Clients: the shared client-rig instance
(`ah-test`: Fabric API 0.141.7, Simple Voice Chat 2.6.27, plus one test mod per run), launched
through PolyMC with quickplay to `127.0.0.1:25622`; assertions through `/antihide stats|check`
over RCON and the JSON profile in `plugins/AntiHide/profiles/`.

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