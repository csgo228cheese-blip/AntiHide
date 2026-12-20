# AntiScope — дизайн (2026-12-18)

## 1. Задача и контекст

AntiScope — серверный модуль экосистемы «Anti», который определяет, **какие моды установлены у
игрока** и **не фильтрует ли клиент серверные переводы**, чтобы отличать читеров от честных игроков.
Он не изменяет мир, не отменяет игровые пакеты и не наказывает по умолчанию.

Модуль стоит в одном ряду с AntiCore/AntiESP/AntiFreecam/AntiOre (видимость) и AntiBaritone
(поведенческий детект) и передаёт подтверждённые срабатывания в AntiCheat (GrimAC-форк с
`ExternalCheckApi`) как внешнюю проверку `antiscope`.

Источник требований — отчёт DeepResearch и его первоисточники; разбор и проверка —
`docs/research/00-report-analysis.md`, техническая картина — `docs/research/01-vectors.md`,
конвенции экосистемы — `docs/research/02-ecosystem-style.md`.

## 2. Цели / не-цели

**Цели**

* Определять установленные моды по резолву translation/keybind-компонентов (табличка, наковальня).
* Отличать «мод не установлен» от «клиент фильтрует переводы» (пак-шим + контрольная строка).
* Собирать пассивные сигналы: brand, каналы, known packs.
* Опционально проверять локальный pack-URL (LiquidBounce) и кэш-фингерпринт (off by default).
* Классифицировать клиента: CLEAN / SUSPICIOUS / LIKELY_MOD / CONFIRMED_MOD / CONFIRMED_CHEAT /
  EVASION, с доказательствами в алерте.
* Отдавать результат в AntiCheat одной проверкой `antiscope`; собственные алерты — MiniMessage.

**Не-цели**

* Не банить за наличие модов-утилит и не наказывать за приватность (фильтры) — только алерт.
* Не изменять мир, не ломать инвентарь, не оставлять фантомные block entity.
* Не сканировать порты, не выполнять shader-override, не требовать клиентский мод.
* Не поддерживать 1.20.x (как и остальные модули), Bedrock/Floodgate исключается.

## 3. Рассмотренные подходы

**A. Один плагин, конвейер проб с состоянием на игрока (выбран).**
Sign/anvil/pack/localhost — активные пробы; brand/каналы/known packs — пассивный сбор; единый
`ClientSession` и классификатор. Один jar, один конфиг, один check в AntiCheat.
Плюсы: целостная картина, общие правила и тесты, простой деплой. Минусы: пак-шим тянет HTTP-сервер
внутрь плагина.

**B. Два плагина: AntiScope (пробы) + AntiScopePack (раздача паков).**
Плюс: pack-сервис можно вынести за прокси. Минус: два жизненных цикла, рассинхрон состояния,
лишний конфиг; для одного сервера выгоды нет. Отклонён.

**C. Только пассивные сигналы (brand/каналы/known packs).**
Дёшево, но не даёт списка модов и не отличает фильтр от отсутствия мода; не решает задачу.
Отклонён.

## 4. Архитектура (вариант A)

Пакет `dev.serverdev.antiscope`:

```
AntiScopePlugin            жизненный цикл, тик-планировщик, регистрация сервисов
api/AntiScopeApi           scan(Player), profile(UUID), event PlayerClientClassifiedEvent
command/AntiScopeCommand   status|stats|check|scan|profile|reload|pack
config/AntiScopeConfig     неизменяемые record-конфиги
config/ConfigLoader       загрузка/валидация/дефолты
text/Messages             MiniMessage
keys/ProbeKey             id, mod, type(TRANSLATE|KEYBIND), category(HACK|DISALLOWED|UTILITY|INFO),
                          confidence(HIGH|MEDIUM|LOW), weight
keys/KeyCatalog           встроенный каталог + keys.yml (merge/override)
keys/BuiltInKeys          проверенные ключи модов (см. 01-vectors.md)
probe/ProbeState          PENDING|REPLIED|BLANKED|NO_REPLY|BLOCKED|NOT_RUN
probe/sign/SignProbeService       очередь пачек, nonce, таймауты, восстановление блока/BE
probe/sign/SignNbt               NBT по версии клиента (JSON-строки <1.21.5, compound >=1.21.5)
probe/sign/SignResponseListener  C2S Update Sign, сверка позиции/nonce, cancel
probe/anvil/AnvilProbeService    Open Window(anvil) + Set Slot + Close Window, C2S Name Item
probe/pack/PackShimService       жизненный цикл пака, ожидание статуса, запуск проб
probe/pack/PackBuilder           zip (pack.mcmeta + assets/minecraft/lang/en_us.json)
probe/pack/PackHttpServer        com.sun.net.httpserver, случайный путь, SHA-1
probe/pack/PackStatusListener    статусы паков (config + play)
probe/pack/LocalhostPackProbe    один порт, один запрос, off by default
probe/passive/BrandChannelProbe  minecraft:brand, minecraft:register
probe/passive/KnownPacksProbe    Clientbound/Serverbound SelectKnownPacks
fingerprint/CacheFingerprint     TrackPack-механика, off by default + privacy gate
session/ClientSession            профиль игрока: brand, channels, knownPacks, результаты, вердикт
session/SessionRegistry
eval/ClientClassifier            чистая функция: результаты -> Classification + Evidence
eval/AlertPolicy                 пороги, cooldown, two-signal rule, punish opt-in
integration/BedrockDetector      Floodgate/Geyser + UUID-проверка
integration/GrimIntegration, GrimBridge, GrimCheck
```

Потоки: активные пробы идут на main thread (Bukkit scheduler); ответные пакеты приходят в Netty —
слушатель только валидирует и передаёт на main (`runTask`), состояние сессии — под локом сессии.
Пассивные сигналы приходят в config/play phase и складываются в сессию без блокировок (volatile +
copy-on-write список).

### Жизненный цикл проверки игрока

1. Join → сессия, пассивные сигналы собираются сразу; пробы стартуют через `join-delay`.
2. Если включён пак-шим: отправить пак → ждать `SUCCESSFULLY_LOADED` (таймаут → `pack-bypass`) →
   пробы.
3. Sign-пробы пачками по 3 ключа (+ контроль/нонс в 4-й строке), последовательно, с паузой.
4. Нет ответа → `NO_REPLY`; при `retry-on-no-reply` — одна повторная пачка.
5. Если sign дал `BLOCKED`/`NO_REPLY` и включена наковальня — anvil-проба.
6. Localhost-проба — отдельно, после паков.
7. Классификация, алерт, форвард в AntiCheat, профиль в `plugins/AntiScope/profiles/`.

### Классификация

Каждый ключ даёт одно доказательство: `RESOLVED` (перевод мода), `RAW_KEY` (фильтр),
`FALLBACK` (ключа нет), `BLANK`, `NO_REPLY`, `PACK_BYPASS`. Правила:

* `CONFIRMED_CHEAT` — резолвнут ≥1 ключ категории HACK (HIGH) **и** есть второй независимый
  сигнал (второй ключ, канал/brand, known pack, пак-шим).
* `CONFIRMED_MOD` — резолвнут ключ DISALLOWED/UTILITY (freecam, xray, seedcracker, baritone).
* `EVASION` — сырой ключ/контрольная строка/шим вернул ключ: клиент фильтрует переводы.
* `SUSPICIOUS` — нет ответа, пак обойдён, аномалия brand/каналов.
* `CLEAN` — контрольная строка резолвнулась, все пробы дали fallback, противоречий нет.
* `LIKELY_MOD` — резолвнуты только нейтральные/неизвестные ключи.

Порог алерта: `min-signals` (2) и `alert-cooldown` (120 с). Наказание — `punish.enabled: false`
по умолчанию; при включении — только для `CONFIRMED_CHEAT`.

## 5. Конфиг (config.yml, ключевые ручки)

| Ключ | Default | Смысл |
|---|---|---|
| `enabled` | true | мастер-выключатель |
| `evaluation.join-delay-ticks` | 40 | пауза после входа |
| `evaluation.budget-millis` | 2 | бюджет main thread на тик |
| `evaluation.max-concurrent-players` | 8 | одновременных активных проверок |
| `probes.sign.enabled` | true | табличка |
| `probes.sign.keys-per-sign` | 3 | 3 ключа + контроль/нонс |
| `probes.sign.timeout-ticks` | 40 | ожидание Update Sign |
| `probes.sign.retry-on-no-reply` | true | одна повторная пачка |
| `probes.sign.wrap` | `PERCENT_S` | `PLAIN`, `PERCENT_S`, `WITH` |
| `probes.sign.control-key` | `key.forward` | контрольная строка |
| `probes.anvil.enabled` | false | наковальня (видимый GUI) |
| `probes.anvil.only-when-sign-blocked` | true | вторичный канал |
| `probes.pack.enabled` | false | пак-шим |
| `probes.pack.required` | true | обязательный пак |
| `probes.pack.http.bind` / `port` / `public-url` | `0.0.0.0` / `0` (auto) / — | раздача |
| `probes.pack.wait-timeout-ticks` | 200 | ожидание SUCCESSFULLY_LOADED |
| `probes.pack.keep-after-probe` | true | не удалять пак |
| `probes.localhost.enabled` | false | localhost-URL |
| `probes.localhost.port` | 15000 | порт LiquidBounce |
| `probes.known-packs.enabled` | true | known packs |
| `fingerprint.cache.enabled` | false | TrackPack |
| `fingerprint.cache.acknowledge-privacy` | false | обязательное подтверждение |
| `scoring.min-signals` | 2 | независимые сигналы |
| `scoring.alert-cooldown-seconds` | 120 | антиспам |
| `scoring.punish.enabled` | false | наказания |
| `integrations.grim.enabled` | true | AntiCheat |
| `integrations.grim.suppress-native-alerts` | false | отдать алерты AntiCheat |
| `alerts.permission` | `antiscope.alerts` | кто видит |
| `debug.log-probe-payloads` | false | отладка |

`keys.yml` — каталог ключей (mod, key, type, category, confidence, enabled). Встроенный набор
не теряется при обновлении: пользовательские записи мержатся по `mod+key`.

## 6. Безопасность и этика (встроенные ограничения)

* Пробы не пишут в мир: `Update Sign`/`Name Item` отменяются, блок и block entity восстанавливаются.
* Пак-шим и localhost-проба — **off by default**; пак-шим требует явного `enabled` и
  предупреждения в логе; localhost — один порт, без перебора.
* Кэш-фингерпринт — off by default, требует `acknowledge-privacy: true`, документируется как
  «не для бана»; при попытке включить без подтверждения — отказ с сообщением в лог.
* Bedrock/Floodgate, bypass-право, creative/spectator — исключения.
* Лимиты: не более N пачек на игрока за вход, пауза между пачками, глобальный бюджет.
* Никаких наказаний по умолчанию; алерт содержит доказательства для ручного решения.

## 7. Тесты

Unit (JUnit 5, без Mockito):

* `SignNbtTest` — точный NBT для 1.21.4/1.21.5/26.4, 4 строки, fallback, empty.
* `SignProbeStateTest` — nonce, чужая позиция, запоздавший ответ, таймаут, очередь, cancel.
* `ResponseClassifierTest` — таблица «сырой ключ / fallback / перевод / пусто / нет ответа» ×
  контрольная строка.
* `PackBuilderTest` — zip, pack.mcmeta (pack_format по версии), lang-записи, стабильный SHA-1.
* `PackShimStateTest` — статусы → CLEAN/EVASION/CONFIRMED_MOD/pack-bypass.
* `CacheFingerprintTest` — маска битов, mask 0, DISCARDED/FAILED, privacy gate.
* `BrandRulesTest` — нормализация Fabric/Velocity, спуфы, противоречия.
* `ChannelPayloadTest` — NUL-список, пустой payload, UTF-8.
* `KnownPacksTest` — список паков, модовые записи.
* `ConfigLoaderTest` — дефолты/клампы/отключённые пробы.
* `AlertPolicyTest` — пороги, cooldown, two-signal rule, punish gate.
* `GrimBridgeTest` — регистрация/флаг/откат/verbose-обрезка (фейковый API в test sources).
* `BedrockDetectorTest`.

Live E2E (клонированный сервер `testserver-ah`, Paper 1.21.11):

* vanilla-клиент (rig без читов) → CLEAN, 0 confirmed;
* Meteor → CONFIRMED_CHEAT по `key.meteor-client.open-gui`;
* Wurst → brand/каналы + отсутствие резолва (не хуже SUSPICIOUS);
* ExploitPreventer → EVASION (сырой ключ) и/или пак-шим;
* Simple Voice Chat → ключ резолвится (канарейка);
* ViaFabricPlus (старый протокол) → NBT-ветка <1.21.5, без исключений;
* повтор на Paper 26.4 (если стенд доступен) — NBT-ветка >=1.21.5.

Каждый сценарий: `/antiscope profile <player>` + запись в `profiles/*.json` + отсутствие ошибок в логе.

## 8. Grim/AntiCheat интеграция

Одна проверка: id `antiscope`, name `AntiScope`, description «Client mod fingerprinting (AntiScope)».
Один флаг на подтверждённый вердикт (CONFIRMED_CHEAT/CONFIRMED_MOD), verbose —
`class=CONFIRMED_CHEAT mods=[meteor-client] evidence=[sign:key.meteor-client.open-gui=RESOLVED,
channel:fabric:...]`. EVASION и SUSPICIOUS — только нативные алерты (по умолчанию), в Grim не идут,
чтобы не наказывать за приватность. Рефлексия + fallback на legacy `GrimAC`, как у AntiBaritone.

## 9. Поставка

* Maven, Java 21, Paper API 1.21.11 (`provided`), PacketEvents 2.15.1 (`provided`), JUnit 5.
* `plugin.yml` (standalone, `softdepend: [PacketEvents, AntiCheat, GrimAC, floodgate, Geyser-Spigot]`).
* `config.yml`, `messages.yml`, `keys.yml` (ресурсы, filtering).
* README/CHANGELOG/LICENSE (MIT), `.github/workflows/build.yml`, docs/ (ARCHITECTURE, DETECTION,
  VECTORS, GRIM, PRIVACY).
* Релиз `v1.0.0` с jar-ассетом, темами и описанием в стиле соседей; таблицы модулей в README
  AntiCore/AntiESP/AntiFreecam/AntiOre/AntiBaritone дополняются строкой AntiScope.

## 10. Риски и как закрываем

| Риск | Митигация |
|---|---|
| Клиент не шлёт Update Sign в некоторых версиях/модах | живой стенд по версиям, retry, профиль NO_REPLY |
| Пак-шим меняет ресурсы игрока | off by default, предупреждение, режим «после входа» |
| Приоритет языков пака неизвестен | spike на стенде до включения CONFIRMED_MOD по шиму |
| Аnvil-проба видима | off by default, только как вторичный канал, close в следующем тике |
| Ложные срабатывания на ViaVersion/Bedrock | проверка версии клиента, UUID Floodgate, отдельные тесты |
| Нагрузка на main thread | бюджет, лимит одновременных, паузы, async только для HTTP/zip |

## 11. Решения пользователя (принято 18.12.2026)

1. **Приватные векторы — оба в v1, выключены по умолчанию.** Кэш-фингерпринт и localhost-проба
   реализуются полностью; включаются только админом, кэш — с `acknowledge-privacy: true`.
2. **Клиентской части нет.** Никакого companion-мода; только серверные методики.
3. **Пак-шим выключен по умолчанию и должен быть незаметным.** Пак не содержит визуального
   контента; его задача — скрыть плашку (toast) справа сверху, чтобы игрок не узнал о проверке,
   которую прошёл или не прошёл. Реализация: пустые переводы toast-ключей для всех 144 языков
   клиента + прозрачный `assets/minecraft/textures/gui/sprites/toast/system.png` (плашка системных
   тостов, включая ошибки загрузки пака). Проверяется скриншотом на стенде.

Следствие: локальные/кэш-пробы, которые заведомо «падают», не должны показывать плашку — их
тосты скрываются тем же паком, пока он применён. Если пак-шим выключен, localhost/кэш-пробы
остаются выключенными по умолчанию (иначе плашка будет видна). Это фиксируется в валидации
конфига: `probes.localhost.enabled` и `fingerprint.cache.enabled` требуют `probes.pack.enabled`
(или явного `stealth.allow-without-pack: true` с предупреждением).