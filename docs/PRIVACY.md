# Privacy

AntiScope has two vectors that identify more than installed mods. Both are off by default and
refuse to run unless the administrator opts in.

## Cache fingerprint (`fingerprint.cache`)

This is the TrackPack technique: the client is asked for packs it either already has in its shared
`.minecraft/downloads` cache or has to download from a dead URL. A cached pack answers `DISCARDED`,
a missing one `FAILED_DOWNLOAD`; the statuses form a bit mask that survives account and IP changes.

What it is: a device identifier. What it is not: proof of cheating. It can link accounts that share
a computer, which is personal data in the EU and needs a lawful basis and disclosure in the server
rules. AntiScope therefore:

* ships it disabled;
* refuses to enable it unless `fingerprint.cache.acknowledge-privacy: true`;
* refuses to enable it without the silent pack (otherwise the failed probe shows a toast);
* never uses the mask for classification or alerts — it only feeds device bans when the
  administrator also enables the Essentials integration (`docs/ESSENTIALS.md`), and stores the
  device id together with the account names seen on it in `devices.json` / `device-bans.json`;
* documents it as "not for bans by itself": a device ban mirrors a ban the server already issued
  for the account (automatic punishment through the blacklist, or a staff `/ban` / `/tempban`), and
  only extends that ban to other accounts seen on the same device.

Deleting `devices.json` and `device-bans.json` (with the plugin stopped) forgets every device link
and device ban; accounts already banned stay banned in the server ban list.

## Localhost URL (`probes.localhost`)

The plugin sends a resource-pack URL pointing at `http://127.0.0.1:<port>/…`. A normal client fails
the download; LiquidBounce Nextgen keeps a local HTTP server on port 15000 and accepts it. This
checks one configured port, never a range, and only after a player joined. It is disabled by
default and requires the silent pack, because the failed download would otherwise show a plaque in
the corner.

## What AntiScope does not do

* No shader overrides (they can crash a player's client).
* No companion mod, no client-side installation, no reading of client files.
* No port scanning; no traffic to the player's machine other than the single configured URL.
* No bans from privacy signals: EVASION and SUSPICIOUS are alerts only.