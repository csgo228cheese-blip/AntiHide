# AntiScope Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Серверный Paper-плагин AntiScope, который определяет моды и фильтры переводов у клиента (sign/anvil/pack-shim/brand/channels/known packs, опционально localhost и cache fingerprint), классифицирует клиента и передаёт подтверждённые срабатывания в AntiCheat.

**Architecture:** Один standalone-плагин (как AntiBaritone) на PacketEvents: пассивный сбор сигналов + последовательные активные пробы с состоянием на игрока, чистый классификатор и политика алертов, рефлексивный мост в GrimAC-форк. Пак-шим — собственный HTTP-сервер и генерируемый «невидимый» пак, выключен по умолчанию.

**Tech Stack:** Java 21 (runtime 21–25), Maven, Paper API 1.21.11, PacketEvents 2.15.1, Adventure/MiniMessage, JUnit 5.

**Spec:** `AntiScope/docs/superpowers/specs/2026-12-18-antiscope-design.md`
(разбор источников: `AntiScope/docs/research/00-report-analysis.md`, `01-vectors.md`, `02-ecosystem-style.md`)

## Global Constraints

* Пакет `dev.serverdev.antiscope`; `groupId dev.serverdev`, artifact `antiscope`, `finalName AntiScope-${project.version}`.
* `maven.compiler.release=21`, UTF-8, JUnit 5.11.4, surefire `trimStackTrace=false`.
* `plugin.yml`: `main: dev.serverdev.antiscope.AntiScopePlugin`, `api-version: '1.21'`, `load: POSTWORLD`, `softdepend: [PacketEvents, AntiCore, floodgate, Geyser-Spigot, AntiCheat, GrimAC]`.
* Никакого изменения мира: `Update Sign`/`Name Item` отменяются, блок и block entity восстанавливаются.
* Наказания по умолчанию выключены (`scoring.punish.enabled: false`); EVASION и SUSPICIOUS никогда не наказываются автоматически.
* `probes.anvil.enabled`, `probes.pack.enabled`, `probes.localhost.enabled`, `fingerprint.cache.enabled` по умолчанию `false`.
* `fingerprint.cache.enabled` без `fingerprint.cache.acknowledge-privacy: true` — отказ с записью в лог, модуль не работает.
* Пак-шим обязан быть визуально незаметным: пустые toast-переводы во всех языках + прозрачный `toast/system.png`.
* Bedrock/Floodgate исключаются из всех проб; ViaVersion/старые протоколы — NBT по `User#getClientVersion()`.
* README/CHANGELOG/docs — на английском (стиль соседних модулей), внутренние заметки — русский.
* Каждая задача заканчивается зелёным `mvn -q test` (или указанной проверкой) и коммитом.

## Review Focus

1. **Клиент не присылает `Update Sign` вообще** (мод-защита, лаг, иной протокол): сессия не должна зависать, пачка закрывается по таймауту, следующая идёт после паузы, вердикт — `SUSPICIOUS`, не `CLEAN`.
2. **Чужой/запоздавший `Update Sign`** (реальная табличка игрока или ответ прошлой пачки): не должен засчитываться — сверка позиции и nonce, иначе ложный `CONFIRMED_CHEAT`.
3. **Пак-шим не загрузился или обойдён** (игрок отклонил/мод режет пак): канарейка не пришла -> `PACK_BYPASS`/`SUSPICIOUS`, пробы по шиму не считаются доказательством мода.
4. **Фильтр переводов** (EP/OpSec): сырой ключ в любом месте, включая контрольную строку, не должен превращаться в «мод установлен» или в «CLEAN».
5. **Границы версий**: 1.21.4 (JSON-строки) и 1.21.5+/26.4 (compound) NBT; неизвестная версия не должна бросать исключение наружу.

---

### Task 1: Каркас проекта и конфиг

**Files:**
- Create: `AntiScope/pom.xml`, `AntiScope/plugin.yml`, `AntiScope/config.yml`, `AntiScope/messages.yml`, `AntiScope/keys.yml`, `AntiScope/.gitignore`, `AntiScope/LICENSE`, `AntiScope/.github/workflows/build.yml`
- Create: `AntiScope/src/main/java/dev/serverdev/antiscope/config/AntiScopeConfig.java`
- Create: `AntiScope/src/main/java/dev/serverdev/antiscope/config/ConfigLoader.java`
- Create: `AntiScope/src/main/java/dev/serverdev/antiscope/text/Messages.java`
- Test: `AntiScope/src/test/java/dev/serverdev/antiscope/config/ConfigLoaderTest.java`

**Interfaces:**
- Produces:
  - `record AntiScopeConfig(boolean enabled, Evaluation evaluation, Sign sign, Anvil anvil, Pack pack, Localhost localhost, KnownPacks knownPacks, Brand brand, Cache cache, Scoring scoring, Alerts alerts, Grim grim, Debug debug)` with nested records named exactly like the YAML sections.
  - `enum PackMode { OFF, JOIN, DEFERRED, MANUAL }` (значение `pack.mode`).
  - `ConfigLoader.load(org.bukkit.configuration.file.FileConfiguration)` -> `AntiScopeConfig`; `ConfigLoader.defaults()` -> `AntiScopeConfig`.
  - `Messages(Plugin)` caches MiniMessage components; `Messages.get(String key, Map<String,String>)` -> `Component`; `Messages.reload()`.

- [ ] **Step 1: Write the failing test** — `ConfigLoaderTest.defaultsMatchDocumentedValues`: asserts `enabled=true`, `sign.keysPerSign()==3`, `sign.timeoutTicks()==40`, `sign.controlKey().equals("key.forward")`, `pack.mode()==PackMode.OFF`, `anvil.enabled()==false`, `localhost.enabled()==false`, `cache.enabled()==false`, `scoring.punishEnabled()==false`, `grim.enabled()==true`.
- [ ] **Step 2: Run** `mvn -q -Dtest=ConfigLoaderTest test` — compile failure (class missing).
- [ ] **Step 3: Implement** `AntiScopeConfig` records, `ConfigLoader` (clamp: keysPerSign 1..3, timeout 5..200, budget 0..20, port 1..65535), `Messages`; write `pom.xml`, `plugin.yml`, `config.yml`, `messages.yml`, `keys.yml` (empty default `keys: []`), `.gitignore` (`target/`, `*.log`), MIT LICENSE, workflow (temurin 21, `mvn -B -U clean package`, upload `target/AntiScope-*.jar`).
- [ ] **Step 4: Add** `ConfigLoaderTest.clampsOutOfRangeValues` and `ConfigLoaderTest.cacheRequiresPrivacyAcknowledgement` (при `cache.enabled=true` и `acknowledgePrivacy=false` загрузчик пишет WARNING и возвращает `cache.withEnabled(false)`).
- [ ] **Step 5: Run** `mvn -q test` — 3 tests pass.
- [ ] **Step 6: Commit** `git commit -m "add project skeleton and config loader"`.

### Task 2: Каталог ключей

**Files:**
- Create: `keys/ProbeKey.java`, `keys/KeyType.java`, `keys/ModCategory.java`, `keys/Confidence.java`, `keys/BuiltInKeys.java`, `keys/KeyCatalog.java`
- Test: `keys/KeyCatalogTest.java`, `keys/BuiltInKeysTest.java`

**Interfaces:**
- Produces:
  - `record ProbeKey(String id, String mod, String label, KeyType type, ModCategory category, Confidence confidence, boolean builtin)`; `id` = translation key (уникален), `label` — человекочитаемое имя мода.
  - `enum KeyType { TRANSLATE, KEYBIND }`, `enum ModCategory { HACK, DISALLOWED, UTILITY, INFO }`, `enum Confidence { HIGH, MEDIUM, LOW }`.
  - `KeyCatalog.load(FileConfiguration keysYml)` -> `KeyCatalog`; `List<ProbeKey> all()`, `List<ProbeKey> enabled()`, `ProbeKey byId(String)` (null если нет), `KeyCatalog withUserKeys(List<ProbeKey>)`.
  - `BuiltInKeys.all()` -> `List<ProbeKey>` (проверенные ключи из `01-vectors.md`: meteor, meteor-plus, meteorist, thunderhack, freecam, seedcracker, xray, baritone, sodium, `key.forward` контрольный не входит).

- [ ] **Step 1: Failing test** `BuiltInKeysTest.containsHackClientKeys`: ids `key.meteor-client.open-gui`, `liquidbounce.module.killaura.name`, `descriptions.combat.aura`, `key.freecam.toggle`, `settings.antiXrayMode` присутствуют; у meteor category HACK, confidence HIGH.
- [ ] **Step 2: Failing test** `KeyCatalogTest.userOverrideReplacesBuiltin`: user key с тем же id, но `confidence=LOW` и `enabled=false` (поле `enabled` в keys.yml) — в `enabled()` его нет, `byId` возвращает user-версию; дубликаты id в keys.yml схлопываются (последний выигрывает).
- [ ] **Step 3: Run** — fail.
- [ ] **Step 4: Implement** records/enums, builtin list (>=20 ключей, каждый с mod/category/confidence), `KeyCatalog` merge by id; `keys.yml` schema `keys: [{id, mod, label, type, category, confidence, enabled}]`.
- [ ] **Step 5: Run** `mvn -q -Dtest='KeyCatalogTest,BuiltInKeysTest' test` — pass.
- [ ] **Step 6: Commit**.

### Task 3: NBT таблички по версиям

**Files:**
- Create: `probe/sign/SignNbt.java`
- Test: `probe/sign/SignNbtTest.java`

**Interfaces:**
- Produces: `static NBTCompound SignNbt.build(List<Component> lines, ClientVersion version)`; `static boolean SignNbt.isStructured(ClientVersion v)`; `static Component SignNbt.plain(String key, String fallback)`; `static Component SignNbt.wrapped(String key, String fallback, WrapMode mode)`; `enum WrapMode { PLAIN, PERCENT_S, WITH }`.
- Contract: `front_text.messages` — ровно 4 элемента; `front_text.color="black"`, `has_glowing_text=0`; `back_text` — 4 пустых; `is_waxed=0`; для `>= V_1_21_5` элементы — compound с `translate`/`fallback` или `keybind`, для старых — JSON-строки `GsonComponentSerializer`.

- [ ] **Step 1: Failing test** `structuredFor1215AndNewer`: для `V_1_21_5` и `V_26_4` (если константа есть; иначе `V_1_21_11`) `front_text.messages` — `NBTList` типа compound, первый элемент `translate="key.meteor-client.open-gui"`, `fallback="abc123"`.
- [ ] **Step 2: Failing test** `jsonStringsFor1214`: для `V_1_21_4` элемент — `NBTString` с JSON, парсинг Gson даёт `{"translate":"key.meteor-client.open-gui","fallback":"abc123"}`.
- [ ] **Step 3: Failing test** `alwaysFourLinesAndKeybind`: 1 ключ -> 4 элемента, последние `{text:""}`; `keybind("key.forward")` даёт `keybind`-тег (structured) / JSON `{"keybind":...}`.
- [ ] **Step 4: Run** — fail.
- [ ] **Step 5: Implement** `SignNbt` (без Bukkit-зависимостей кроме Adventure Component/Gson serializer).
- [ ] **Step 6: Run** `mvn -q -Dtest=SignNbtTest test` — pass. **Commit**.

### Task 4: Состояние sign-пробы и разбор ответа

**Files:**
- Create: `probe/ProbeState.java`, `probe/SignalKind.java`, `probe/KeyObservation.java`, `probe/sign/SignBatch.java`, `probe/sign/SignResponseEvaluator.java`
- Test: `probe/sign/SignResponseEvaluatorTest.java`

**Interfaces:**
- Produces:
  - `enum SignalKind { RESOLVED, RAW_KEY, FALLBACK, BLANK, NO_REPLY, FILTERED_CONTROL, PACK_SHIM, PACK_LABEL }`.
  - `record KeyObservation(ProbeKey key, SignalKind kind, String reply, long tick)`.
  - `record SignBatch(Vector3i pos, List<ProbeKey> keys, String nonce, String[] fallbacks, long deadlineTick)`; `boolean matches(Vector3i pos, String[] lines)` (позиция + 4-я строка `strip().equals(nonce)`).
  - `static List<KeyObservation> SignResponseEvaluator.evaluate(SignBatch batch, String[] lines, String controlReply, boolean filterDetected, long tick)`.
  - `static SignalKind SignResponseEvaluator.classifyReply(ProbeKey key, String reply, String fallback)`.

- [ ] **Step 1: Failing test** таблицы: reply==raw id -> `RAW_KEY`; reply==fallback -> `FALLBACK`; reply=="Low" для `sodium.option_impact.low` -> `RESOLVED`; blank -> `BLANK`; null -> `NO_REPLY`.
- [ ] **Step 2: Failing test** `controlLineDetectsFilter`: `controlReply="key.forward"` -> все наблюдения пачки получают `FILTERED_CONTROL`, даже если строки пришли как fallback.
- [ ] **Step 3: Failing test** `batchMatchesOnlyWithNonceAndPosition`.
- [ ] **Step 4: Run** — fail. Implement. **Run** `mvn -q -Dtest=SignResponseEvaluatorTest test` — pass. **Commit**.

### Task 5: Сервис sign-пробы

**Files:**
- Create: `probe/sign/SignProbeService.java`, `probe/sign/SignProbeListener.java`, `probe/ProbePosition.java`
- Test: `probe/sign/ProbePositionTest.java`

**Interfaces:**
- Consumes: `SignNbt`, `SignBatch`, `KeyCatalog`.
- Produces:
  - `static Vector3i ProbePosition.choose(World world, Location feet, int preferredOffset)` — колонка игрока, `|dy|<=16`, без block entity, не в ногах и не в голове.
  - `SignProbeService(Plugin, PacketEvents, SignProbeService.Listener)`; `void probe(Player, List<ProbeKey> batch, BiConsumer<SignBatch, String[]> onReply)`; `void close(Player)`; `void restore(Player)`.
  - `interface SignProbeService.Listener { void onSignUpdate(Player, SignBatch, String[] lines); }`
  - `SignProbeListener implements PacketListener` — ловит `WrapperPlayClientUpdateSign`, при совпадении `event.setCancelled(true)` и вызывает listener на main thread.

- [ ] **Step 1: Failing test** `ProbePositionTest.avoidsFeetAndHead` (мок `World` через `Mockito`? — нет Mockito: вынести чистую функцию `ProbePosition.candidates(int feetY, int minY, int maxY, Predicate<Integer> isFree)` и тестировать её; Bukkit-обёртка — тонкая).
- [ ] **Step 2: Failing test** `ProbePositionTest.prefersNearestFreeBelow`, `neverOutsideWorld`.
- [ ] **Step 3: Run** — fail. Implement pure function + thin wrapper.
- [ ] **Step 4: Implement packets**: BlockChange(StateTypes.OAK_SIGN.createBlockState(user.getClientVersion())), BlockEntityData(BlockEntityTypes.SIGN, SignNbt.build), OpenSignEditor(pos,true), CloseWindow(0), BlockChange(original), restore BE via `world.getBlockEntity(pos).toUpdatePacket()` (если есть), scheduled revert.
- [ ] **Step 5: Add** `SignProbeListener` with nonce+position match; `event.setCancelled(true)`; pending map `UUID -> SignBatch`.
- [ ] **Step 6: Run** `mvn -q test` — pass; **Commit**.

### Task 6: Пассивные сигналы (brand, каналы, known packs)

**Files:**
- Create: `probe/passive/BrandNormalizer.java`, `probe/passive/ChannelPayload.java`, `probe/passive/KnownPacks.java`, `probe/passive/PassiveListener.java`
- Test: `probe/passive/BrandNormalizerTest.java`, `ChannelPayloadTest.java`, `KnownPacksTest.java`

**Interfaces:**
- Produces:
  - `static String BrandNormalizer.normalize(String raw)` — `null`/blank -> `"unknown"`, strip ` (Velocity)`, lowercase, keep `,fabric` для анализа; `static boolean spoofsVanillaWithFabric(String brand, Set<String> channels)`.
  - `static List<String> ChannelPayload.parseRegister(byte[] payload)` — NUL-разделённые имена, UTF-8, пустые отбрасываются, дубликаты схлопываются.
  - `record KnownPack(String namespace, String id, String version)`; `static List<KnownPack> KnownPacks.parse(List<KnownPack> raw)`.
  - `PassiveListener implements PacketListener` — читает `minecraft:brand` и `minecraft:register`/`unregister` в config и play фазах, `WrapperConfigClientSelectKnownPacks`; пишет в `ClientSession`.

- [ ] **Step 1: Failing tests** brand: `"vanilla"` -> `"vanilla"`, `"fabric"` -> `"fabric"`, `"fabric (Velocity)"` -> `"fabric"`, `""` -> `"unknown"`; spoof rule `vanilla` + `fabric:registry` -> true, `fabric` + `fabric:*` -> false.
- [ ] **Step 2: Failing tests** channels: `b"fabric:registry\0c:test\0"` -> 2; пустой -> 0; повтор -> 1.
- [ ] **Step 3: Run** — fail. Implement.
- [ ] **Step 4: Implement listener** (channel `minecraft:register` в config/play), configurable `max-channels` (default 512).
- [ ] **Step 5: Run** `mvn -q test` — pass; **Commit**.

### Task 7: Сессия игрока и профиль

**Files:**
- Create: `session/ClientSession.java`, `session/SessionRegistry.java`, `session/SessionSnapshot.java`
- Test: `session/ClientSessionTest.java`

**Interfaces:**
- Produces:
  - `ClientSession(UUID, String name, long joinedAtTick)`; `synchronized` методы: `setBrand`, `addChannels`, `addKnownPacks`, `record(KeyObservation)`, `setPackState(PackState)`, `snapshot()` -> `SessionSnapshot`.
  - `record SessionSnapshot(UUID uuid, String name, String brand, Set<String> channels, List<KnownPack> knownPacks, Map<String, KeyObservation> observations, PackState pack, long joinedAtTick)`.
  - `enum PackState { NOT_USED, WAITING, LOADED, BYPASSED, FAILED }`.
  - `SessionRegistry`: `get(UUID)`, `getOrCreate(Player)`, `remove(UUID)`, `all()`.
- Contract: `record` перезаписывает только более «сильный» сигнал для того же key id (RESOLVED > PACK_LABEL > RAW_KEY > FALLBACK > BLANK > NO_REPLY) — константа порядка в `SignalKind.strength()`.

- [ ] **Step 1: Failing test** `strongerSignalWins`: RAW_KEY затем RESOLVED -> RESOLVED; RESOLVED затем FALLBACK -> RESOLVED.
- [ ] **Step 2: Failing test** `snapshotIsImmutableCopy`, `registryRemovesSession`.
- [ ] **Step 3: Run** — fail; implement; **run** pass; **Commit**.

### Task 8: Классификатор

**Files:**
- Create: `eval/ClientClass.java`, `eval/Evidence.java`, `eval/Classification.java`, `eval/ClientClassifier.java`
- Test: `eval/ClientClassifierTest.java`

**Interfaces:**
- Produces:
  - `enum ClientClass { CLEAN, LIKELY_MOD, SUSPICIOUS, CONFIRMED_MOD, CONFIRMED_CHEAT, EVASION }`.
  - `record Evidence(String kind, String detail, int weight)`.
  - `record Classification(ClientClass clientClass, List<Evidence> evidence, Set<String> mods, int score, String detail)`.
  - `static Classification ClientClassifier.classify(SessionSnapshot snapshot, KeyCatalog catalog)`.
- Rules (exact): EVASION если любое наблюдение `FILTERED_CONTROL` или `RAW_KEY`; CONFIRMED_CHEAT если >=1 `RESOLVED` ключ категории HACK и >=2 независимых сигнала (второй RESOLVED любого мода, либо непустые channels/brand-несоответствие, либо PACK_LABEL); CONFIRMED_MOD если >=1 `RESOLVED` DISALLOWED/UTILITY; SUSPICIOUS если `NO_REPLY`/`PACK_BYPASS`/`pack.state=BYPASSED`; LIKELY_MOD если только INFO-ключи; иначе CLEAN. EVASION приоритетнее CONFIRMED_*, но не стирает mods из evidence.

- [ ] **Step 1: Failing test** `meteorTwoSignalsIsConfirmedCheat` (RESOLVED meteor + канал `meteor-client:...`).
- [ ] **Step 2: Failing test** `singleResolvedKeyIsLikelyModNotConfirmed` (один RESOLVED HACK, нет второго сигнала) -> LIKELY_MOD.
- [ ] **Step 3: Failing test** `rawKeyIsEvasion`, `blankAndNoReplyAreSuspicious`, `vanillaIsClean` (control RESOLVED, все fallback).
- [ ] **Step 4: Run** — fail; implement; **run** pass; **Commit**.

### Task 9: Политика алертов

**Files:**
- Create: `eval/AlertPolicy.java`
- Test: `eval/AlertPolicyTest.java`

**Interfaces:**
- Produces: `AlertPolicy(Scoring config)`; `Decision decide(Classification, UUID, long nowMillis)`; `record Decision(boolean alert, boolean forward, boolean punish, String detail)`.
- Rules: `alert` для CONFIRMED_*, EVASION, SUSPICIOUS (если `scoring.alert-suspicious`), не для CLEAN/LIKELY_MOD; `forward` только CONFIRMED_*; `punish` только CONFIRMED_CHEAT и `punishEnabled`; cooldown per UUID `alert-cooldown-seconds`; `minSignals` проверяется в классификаторе.

- [ ] **Step 1: Failing test** `cooldownSuppressesSecondAlert`, `evasionNeverPunished`, `cleanNeverAlerts`, `punishRequiresConfirmedCheatAndOptIn`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 10: Оркестратор проверки

**Files:**
- Create: `probe/ProbeOrchestrator.java`, `probe/ProbeStep.java`
- Test: `probe/ProbeOrchestratorTest.java`

**Interfaces:**
- Produces: `enum ProbeStep { WAITING_JOIN, WAITING_PACK, SIGN, ANVIL, LOCALHOST, CACHE, DONE }`; `ProbeOrchestrator(Plugin, AntiScopeConfig, ProbeServices, SessionRegistry)`; `void onJoin(ClientSession)`; `void onTick(long tick)`; `void onSignReply(SignBatch, String[])`; `void onPackState(UUID, PackState)`; `interface ProbeServices { void startSign(ClientSession, List<List<ProbeKey>>, Consumer<...>); ... }`.
- Rules: не более `evaluation.max-concurrent-players` сессий в активной фазе; паузы `inter-batch-ticks`; таймаут `sign.timeout-ticks`; `retry-on-no-reply` один раз; после sign, если блокировано и anvil.enabled — anvil; финал — classify+alert.

- [ ] **Step 1: Failing test** `advancesAfterReply`, `timeoutClosesBatchAndMarksNoReply`, `respectsMaxConcurrentPlayers`, `anvilOnlyAfterBlockedSign`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 11: Anvil-проба

**Files:**
- Create: `probe/anvil/AnvilProbeService.java`, `probe/anvil/AnvilProbeListener.java`
- Test: `probe/anvil/AnvilNameEvaluatorTest.java`

**Interfaces:**
- Produces: `static SignalKind AnvilNameEvaluator.classify(ProbeKey key, String sentName, String received)` (та же таблица, что sign, но без fallback-строки: ожидаем `key`/перевод); `AnvilProbeService.probe(Player, List<ProbeKey>, Consumer<Map<String,SignalKind>>)`; `AnvilProbeListener` ловит `WrapperPlayClientNameItem`.
- Packets: `OpenWindow(id, WindowType.ANVIL, title)`, `SetSlot(id, stateId, 0, itemWithComponent(ITEM_NAME, component))`, `CloseWindow(id)` через 1 тик.

- [ ] **Step 1: Failing test** `receivedResolvedNameIsResolved`, `receivedRawKeyIsRaw`, `receivedOtherIsResolved`.
- [ ] **Step 2: Run** — fail; implement service (off by default в конфиге); **run** pass; **Commit**.

### Task 12: Генератор «невидимого» пака

**Files:**
- Create: `probe/pack/PackBuilder.java`, `probe/pack/ShimStrings.java`, `probe/pack/ToastSilencer.java`
- Test: `probe/pack/PackBuilderTest.java`

**Interfaces:**
- Produces: `static byte[] PackBuilder.build(List<ProbeKey> keys, int languageCount)` — zip: `pack.mcmeta` (`pack_format: 999`, `supported_formats` 1..999, `description: ""`), `assets/minecraft/lang/<code>.json` для всех кодов из `ToastSilencer.LANGUAGES` (144) с шим-значениями + пустыми toast-ключами, `assets/minecraft/textures/gui/sprites/toast/system.png` (160x32 ARGB fully transparent), `assets/minecraft/textures/gui/sprites/toast/system.png.mcmeta` (vanilla nine-slice geometry); `static String sha1(byte[])`; `static String ShimStrings.valueFor(ProbeKey)` (`AH_<MOD>_<n>`).
- `ToastSilencer.LANGUAGES` — List.of(...) 144 кода (из `01-vectors.md`/client assets); `ToastSilencer.TOAST_KEYS` — `resourcePack.load_fail`, `resourcePack.runtime_failure`, `resourcepack.downloading`, `resourcepack.progress`, `resourcepack.requesting`, `download.pack.failed`, `download.pack.progress.bytes`, `download.pack.progress.percent`, `download.pack.title`, `pack.nameAndSource`, `pack.source.server`.

- [ ] **Step 1: Failing test** `packContainsMetaAndAllLanguages`: zip entries содержат `pack.mcmeta` и `assets/minecraft/lang/ru_ru.json`; JSON валиден; шим-строка для meteor присутствует; toast-ключи = "".
- [ ] **Step 2: Failing test** `transparentToastIsFullSize`: PNG 160x32, все пиксели alpha 0; mcmeta присутствует.
- [ ] **Step 3: Failing test** `sha1IsStableAndVersioned`: одинаковый вход -> одинаковый sha1; разные ключи -> разный.
- [ ] **Step 4: Run** — fail; implement; **run** pass; **Commit**.

### Task 13: HTTP-сервер и жизненный цикл пака

**Files:**
- Create: `probe/pack/PackHttpServer.java`, `probe/pack/PackShimService.java`, `probe/pack/PackStatusListener.java`
- Test: `probe/pack/PackShimStateTest.java`, `probe/pack/PackHttpServerTest.java`

**Interfaces:**
- Produces:
  - `PackHttpServer(int port, String bind, String publicUrl)`; `String serve(byte[] pack, String sha1)` -> URL (случайный путь `/ah/<uuid>.zip`); `void stop()`; `int boundPort()`.
  - `PackShimService.ensure(Player, ClientSession, Runnable onLoaded)`; состояние `WAITING/LOADED/BYPASSED/FAILED`, таймаут `wait-timeout-ticks`, `ResourcePackSend(required=true, prompt=null)`, `ResourcePackRemove` если `keep-after-probe=false`.
  - `PackShimState` (pure): `static PackState next(PackState current, Status status)` для `ACCEPTED`, `DOWNLOADED`, `SUCCESSFULLY_LOADED`, `DECLINED`, `FAILED_DOWNLOAD`, `DISCARDED`, `FAILED_RELOAD`.
- Rules: `SUCCESSFULLY_LOADED` -> LOADED; `DECLINED`/`FAILED_DOWNLOAD`/`DISCARDED` -> BYPASSED; `FAILED_RELOAD` -> FAILED; `ACCEPTED`/`DOWNLOADED` -> WAITING.

- [ ] **Step 1: Failing test** `statusTransitions` (таблица статусов); `timeoutMarksBypassed`.
- [ ] **Step 2: Failing test** `httpServesExactBytesAnd404sUnknownPath` (запуск на порту 0, GET, сравнение байтов и sha1).
- [ ] **Step 3: Run** — fail; implement; **run** pass; **Commit**.

### Task 14: Localhost-проба

**Files:**
- Create: `probe/pack/LocalhostPackProbe.java`
- Test: `probe/pack/LocalhostProbeStateTest.java`

**Interfaces:**
- Produces: `static String LocalhostPackProbe.url(int port)` -> `http://127.0.0.1:<port>/ah/steve.png`; `static boolean LocalhostPackProbe.indicatesLocalServer(Status status)` — true для `ACCEPTED`, `DOWNLOADED`, `FAILED_RELOAD`; false для `FAILED_DOWNLOAD`, `DECLINED`, `DISCARDED`.
- Config: требует `pack.mode != OFF` или `stealth.allow-without-pack` (иначе ConfigLoader выключает и пишет WARN).

- [ ] **Step 1: Failing test** `indicatesLocalServerOnlyForDownloadStatuses`, `urlUsesConfiguredPort`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 15: Кэш-фингерпринт (privacy gate)

**Files:**
- Create: `fingerprint/CacheFingerprint.java`, `fingerprint/CachePack.java`
- Test: `fingerprint/CacheFingerprintTest.java`

**Interfaces:**
- Produces: `static long mask(List<CachePack> sent, Map<UUID,Status> statuses)` — бит i = 1, если статус `DISCARDED`; `static boolean isNewDevice(long mask)`; `record CachePack(UUID id, String sha1, String url)`; `static String fingerprint(long mask, int bits)` — hex; `CacheFingerprint.enabled(config)` (false без `acknowledge-privacy`).
- Пакеты: `ResourcePackSend(uuid, BAD_URL=http://127.0.0.1:0, sha1, required=false)`.

- [ ] **Step 1: Failing test** `maskBitSetOnDiscarded`, `maskZeroIsNewDevice`, `fingerprintStableForMask`, `disabledWithoutPrivacyAck`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 16: Интеграция с AntiCheat/Grim

**Files:**
- Create: `integration/GrimCheck.java`, `integration/GrimBridge.java`, `integration/GrimIntegration.java`
- Test: `integration/GrimIntegrationTest.java`, `src/test/java/ac/grim/grimac/api/...` (фейковый API, как в AntiBaritone)
- Interfaces:
  - `GrimCheck.INSTANCE` с `id()="antiscope"`, `name()="AntiScope"`, `description()`.
  - `GrimIntegration.forward(ClientSession, Classification) -> int`; `status(config)` -> `active|unavailable|disabled`; `reload(config)`; `shutdown()`.
  - `GrimBridge.activate(GrimCheck)`, `flag(UUID, String, String)`, `deactivate()`, `MAX_VERBOSE=512`.
- Rules: регистрация при enable, unregister при disable; legacy `GrimAC`; отсутствие API — одна info-строка; verbose = `class=..., mods=[...], evidence=[...]` с обрезкой.

- [ ] **Step 1: Failing test** `registersAndFlags`, `skipsUnsupportedBuildWithOneLog`, `unregistersOnShutdown`, `truncatesVerboseTo512`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 17: Bedrock-детектор

**Files:**
- Create: `integration/BedrockDetector.java`
- Test: `integration/BedrockDetectorTest.java`

**Interfaces:**
- Produces: `boolean BedrockDetector.isBedrock(Player)` — true если Floodgate API отвечает положительно, либо имя начинается с `.`/`*`, либо старшие 64 бита UUID == 0; `boolean isAvailable()`.

- [ ] **Step 1: Failing test** `dotPrefixIsBedrock`, `uuidMajorZeroIsBedrock`, `normalPlayerIsNot`.
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 18: Команда и сообщения

**Files:**
- Create: `command/AntiScopeCommand.java`; `messages.yml` (дополнить)
- Test: `command/CommandArgumentsTest.java`

**Interfaces:**
- Produces: `boolean onCommand(...)` для `status|stats [player]|check <player>|scan <player>|profile <player>|reload`; `List<String> onTabComplete(...)`; `static List<String> CommandArguments.subcommands()`; permission checks `antiscope.admin`, `antiscope.scan`.
- `scan` запускает принудительную проверку (обход join-delay), `profile` печатает JSON-снапшот и путь файла.

- [ ] **Step 1: Failing test** `tabCompleteFiltersByPrefix`, `scanRequiresPermission` (без Bukkit — тестировать чистую функцию фильтрации).
- [ ] **Step 2: Run** — fail; implement; **run** pass; **Commit**.

### Task 19: Сборка плагина и публичный API

**Files:**
- Create: `AntiScopePlugin.java`, `api/AntiScopeApi.java`, `api/AntiScopeApiImpl.java`, `api/PlayerClientClassifiedEvent.java`
- Test: `PluginSmokeTest.java` (проверка, что все реестры создаются без Bukkit через конструкторы), `api/AntiScopeApiTest.java`

**Interfaces:**
- Produces: `AntiScopePlugin` c `onEnable/onDisable/reloadPlugin/config()/sessions()/grim()/api()`; сервис `AntiScopeApi` в `ServicesManager`: `Classification classifyNow(Player)`, `CompletableFuture<Classification> scan(Player)`, `Optional<SessionSnapshot> profile(UUID)`; событие `PlayerClientClassifiedEvent(UUID, Classification)` (async).
- Wiring: PacketEvents init check (иначе disable с сообщением), регистрация listeners, scheduler 1 тик, команда, Grim reload, `saveDefaultConfig`, `saveResource("keys.yml")`.

- [ ] **Step 1: Failing test** `apiReturnsEmptyWhenNoSession`, `eventCarriesClassification`.
- [ ] **Step 2: Run** — fail; implement; **run** `mvn -q clean package` — BUILD SUCCESS, jar в `target/AntiScope-1.0.0.jar`.
- [ ] **Step 3: Commit**.

### Task 20: Документация модуля

**Files:**
- Create: `README.md`, `CHANGELOG.md`, `docs/ARCHITECTURE.md`, `docs/DETECTION.md`, `docs/VECTORS.md`, `docs/PRIVACY.md`, `docs/GRIM.md`
- Test: manual review against `02-ecosystem-style.md` checklist (разделы README, таблица модулей, config table, commands table, Grim section, license).

- [ ] **Step 1:** README по шаблону соседей (title, summary, module table, requirements, build, install, how it works, configuration, Grim, commands, compatibility, license).
- [ ] **Step 2:** docs с точными таблицами сигналов и порогов; PRIVACY описывает cache/localhost и почему off by default.
- [ ] **Step 3:** CHANGELOG `## 1.0.0` c перечнем возможностей и числом тестов.
- [ ] **Step 4: Commit**.

### Task 21: Живая проверка на стенде

**Files:**
- Create: `tools/` (скрипты стенда: клон сервера, запуск, RCON, сценарии) — по образцу `tools/ab_server.ps1`/`client-rig`.
- Modify: `testserver-ah/` (клон `testserver-ab`, порт 25622/RCON 25623).

- [ ] **Step 1:** Склонировать `testserver-ab` -> `testserver-ah`, поставить `AntiScope-1.0.0.jar` + PacketEvents 2.15.1 + AntiCheat; поднять, проверить загрузку.
- [ ] **Step 2:** vanilla-клиент (rig): `/antiscope scan <player>` -> CLEAN, 0 confirmed, в логе нет исключений.
- [ ] **Step 3:** Meteor: `CONFIRMED_CHEAT`, evidence `key.meteor-client.open-gui=RESOLVED`.
- [ ] **Step 4:** Wurst: brand/channels сигналы, вердикт не ниже SUSPICIOUS, без ложного CONFIRMED.
- [ ] **Step 5:** ExploitPreventer: EVASION (сырой ключ/контроль) или pack-shim `PACK_BYPASS`; наказания нет.
- [ ] **Step 6:** Simple Voice Chat: канарейка `key.push_to_talk` резолвится -> `CLEAN`/`LIKELY_MOD`, не EVASION.
- [ ] **Step 7:** Пак-шим: включить, проверить загрузку пака, шим-ответы, отсутствие плашки (скриншот), отсутствие ошибок в логе.
- [ ] **Step 8:** ViaFabricPlus (1.21.4 протокол): NBT-ветка JSON, без исключений.
- [ ] **Step 9:** 26.4-стенд (если доступен): те же сценарии, NBT compound.
- [ ] **Step 10:** Записать результаты в `docs/VALIDATION.md`; **Commit**.

### Task 22: Релиз и экосистема

- [ ] **Step 1:** `git init`, первый коммит, `gh repo create csgo228cheese-blip/AntiScope --public --source . --push`.
- [ ] **Step 2:** Topics: `anticheat, minecraft, paper-plugin, packetevents, mod-detection, fingerprinting`; description «Client mod and translation-filter detection for Paper 1.21.11».
- [ ] **Step 3:** Tag `v1.0.0`, release с jar-ассетом и текстом в стиле соседей.
- [ ] **Step 4:** Свежие клоны AntiCore/AntiESP/AntiFreecam/AntiOre/AntiBaritone -> добавить строку AntiScope в таблицу модулей -> PR/push (по одной, с проверкой diff).
- [ ] **Step 5:** Финальная проверка: `mvn clean test` с нуля, `git status` чист, релиз скачивается и запускается на стенде.