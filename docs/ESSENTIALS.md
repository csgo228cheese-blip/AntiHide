# EssentialsX integration: bans with the device identifier

EssentialsX has no dedicated ban API: `/ban` and `/tempban` resolve the user through
`IEssentials#getUser`, add an entry to the server `BanList`, and kick the player with an
Essentials-formatted message. AntiHide uses the same path through the Essentials API and adds the
cache-fingerprint device id as a **third ban identifier** next to account and IP:

| Identifier | Stored in | Written by |
|---|---|---|
| account name | `banned-players.json` (server ban list) | `EssentialsIntegration.banUntil` |
| IP | `banned-ips.json` | EssentialsX `/banip` (untouched) |
| device id | `plugins/AntiHide/device-bans.json` | AntiHide |

## How a ban propagates

1. **Explicit ban** — `/antihide ban <player> [duration] [reason...]`:
   resolves the player through Essentials, writes the name ban (same list as Essentials), kicks the
   player, and if the account has a known device id stores a device ban with the same expiry.
2. **Automatic punishment** — when `scoring.punish.enabled` is true and
   `integrations.essentials.ban-on-punish` is true (default), a `CONFIRMED_CHEAT` result bans through
   Essentials with `integrations.essentials.ban-duration` instead of running `scoring.punish.command`.
   The device ban is stored the same way.
3. **Staff ban outside AntiHide** — the server ban list is polled every 5 seconds
   (`integrations.essentials.capture-native-bans`). A new entry whose target has a known device id is
   mirrored into `device-bans.json` with the entry's reason and expiry. Polling covers in-game commands,
   console, RCON, and other plugins; none of them fire a ban event.
4. **Join enforcement** — after the cache probe on join, if the player's device id has an active
   device ban, the account is banned through Essentials with the original reason and expiry and
   kicked. This is what catches an alt account on the same computer.

```text
/antihide ban ooooomagad 30d Cheat client detected
  -> banned-players.json: oooomagad  (source AntiHide, 30d)
  -> device-bans.json: "3": { reason, expires: now+30d, account: ooooomagad }

alt account joins on the same computer
  -> cache probe: mask 3 -> device "3"
  -> device ban active -> Essentials ban of the alt account + kick
```

## Data files

* `devices.json` — account ↔ device map with first/last seen (no IPs, no other personal data).
* `device-bans.json` — device, account, name, reason, source, creation and expiry.

Both are only written while `fingerprint.cache.enabled` (which requires
`acknowledge-privacy: true` and the silent probe pack) is on. A ban cannot link a device that was
never fingerprinted.

## Configuration

```yaml
integrations:
  essentials:
    enabled: true
    capture-native-bans: true   # mirror /ban, /tempban run by anyone into device bans
    ban-on-punish: true         # scoring.punish bans via Essentials + device
    ban-duration: "30d"         # used by /antihide ban and automatic punishment
```

## Commands

| Command | Permission | Description |
|---|---|---|
| `/antihide ban <player> [duration] [reason...]` | `antihide.admin` | Essentials ban + device ban |
| `/antihide unban <player>` | `antihide.admin` | lifts the account ban and the device bans attached to it |
| `/antihide device <player>` | `antihide.admin` | device id, accounts seen on it, active device ban |

`/antihide unban` does not know about IP bans (EssentialsX still owns those).

## Privacy

The device id is a cache fingerprint (TrackPack technique). It is personal data in the EU and must
be covered by the server rules and privacy policy. It is off by default; see `docs/PRIVACY.md`.