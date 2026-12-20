# EssentialsX integration: the device identifier as a third ban parameter

EssentialsX has no dedicated ban API: `/ban` and `/tempban` resolve the user through
`IEssentials#getUser`, add an entry to the server `BanList`, and kick the player with an
Essentials-formatted message. AntiScope uses the same path through the Essentials API and adds the
cache-fingerprint device id as a **third ban parameter** next to account and IP:

| Parameter | Stored in | Written by |
|---|---|---|
| account name | `banned-players.json` (server ban list) | EssentialsX `/ban`, `/tempban` |
| IP | `banned-ips.json` | EssentialsX `/banip` (untouched) |
| device id | `plugins/AntiScope/device-bans.json` | AntiScope |

## How the device parameter is attached

1. **Staff ban** — the server ban list is polled every 5 seconds
   (`integrations.essentials.capture-native-bans`). A new entry whose target has a known device id
   is mirrored into `device-bans.json` with the entry's reason and expiry. Polling covers in-game
   commands, console, RCON, and other plugins; none of them fire a ban event.
2. **Blacklist `BAN` action** — a blacklisted mod with action `BAN` bans through Essentials
   (`banUntil`: Essentials user lookup + the same server ban list) and stores the device ban with
   the entry's duration.
3. **Join enforcement** — after the cache probe on join, if the player's device id has an active
   device ban, the account is banned through Essentials with the original reason and expiry and
   kicked. This is what catches an alt account on the same computer.

```text
staff: /ban ooooomagad cheat
  -> banned-players.json: oooomagad (reason "cheat")
  -> ban-list poll -> device-bans.json: "3": { reason: "cheat", expires: ... }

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
    capture-native-bans: true   # mirror /ban, /tempban onto the target's device id
```

## Privacy

The device id is a cache fingerprint (TrackPack technique). It is personal data in the EU and must
be covered by the server rules and privacy policy. It is off by default; see `docs/PRIVACY.md`.