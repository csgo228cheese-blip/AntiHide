# AntiCheat (GrimAC) integration

AntiHide registers one external check, `antihide` (display name `AntiHide`), through the ServerDev
AntiCheat build that exposes `ac.grim.grimac.api.external.ExternalCheckApi`.

* Resolution: the `AntiCheat` plugin is tried first, then the legacy `GrimAC` name. Enable/disable
  events honour both.
* Registration: `integrations.grim.enabled` (default `true`). Without the API (a stock GrimAC) the
  integration is skipped with one informational log line and AntiHide keeps its own alerts.
* Forwarding: only `CONFIRMED_CHEAT` and `CONFIRMED_MOD` results are forwarded, one `flag` per
  accepted alert. `EVASION` and `SUSPICIOUS` are never forwarded: a translation filter is a privacy
  tool, not proof of cheating.
* Verbose payload: `class=CONFIRMED_CHEAT, mods=[meteor-client], score=13 [evidence...]`, truncated
  to 512 characters.
* `integrations.grim.suppress-native-alerts`: when `true` and AntiCheat accepts the flag, AntiHide
  stops sending its own alert and skips `scoring.punish`.

Enable punishment commands with a group in `plugins/AntiCheat/punishments.yml`:

```yaml
Punishments:
  AntiHide:
    remove-violations-after: 3600
    checks:
      - "AntiHide"
    commands:
      - "1:1 [alert]"
      - "1:1 [log]"
      - "3:1 kick %player% [AntiHide] Cheat client detected"
```

Without a group, alerts, violation levels and history still work; only the commands do not run.
`/antihide status` reports `AntiCheat active`, `unavailable` or `disabled`.

## Public API

`AntiHideApi` is registered in Bukkit's `ServicesManager`:

```java
AntiHideApi api = getServer().getServicesManager().load(AntiHideApi.class);
Classification now = api.classifyNow(player);          // re-classify the current profile
api.scan(player).thenAccept(result -> ...);            // on-demand probe run
api.profile(player.getUniqueId()).ifPresent(...);      // current snapshot
```

`PlayerClientClassifiedEvent` (async) is fired after every probe run with the `UUID`, player name
and `Classification`.
