# Конвенции экосистемы «Anti» (для оформления AntiScope)

Проверено по локальным копиям (`repos-final/*`, `repos/AntiBaritone`) и GitHub API
(аккаунт `csgo228cheese-blip`).

## Репозитории и релизы

| Репозиторий | Текущая версия | Теги | Артефакт релиза |
|---|---|---|---|
| anticore | 1.2.0 | `1.0.2`, `1.1.0` | `AntiCore-<v>.jar` |
| AntiESP | 1.2.0 | `v1.0.0`, `1.1.0` | `antiesp-<v>.jar` |
| AntiFreecam | 1.1.0 | `v1.0.0`, `1.0.1` | `AntiFreecam-<v>.jar` |
| AntiOre | 2.1.0 | `1.0.0`, `2.0.0` | `AntiOre-<v>.jar` |
| AntiBaritone | 1.1.0 (в CHANGELOG уже 1.2.0) | `v1.0.0`, `v1.1.0` | `AntiBaritone-<v>.jar` |
| AntiCheat | GrimAC-форк 2.3.75 | — | — |

Правила:

* Тег = версия (`v1.0.0` у новых модулей, `1.0.0` у старых; для AntiScope берём `v1.0.0`).
* Release name = `<Name> <version>`, body — короткий абзац: что это, требования, политика
  наказаний по умолчанию. Jar прикладывается ассетом.
* `CHANGELOG.md` секциями `## <version>`, пункты `*`, первая версия — `First release.`
* Topics репозитория: `anticheat`, `minecraft`, `paper-plugin`, `packetevents` + предметные.
* Description — одна строка «... for Paper 1.21.11».

## Структура проекта (эталон — AntiBaritone, standalone + PacketEvents)

```
pom.xml
LICENSE                     MIT
README.md
CHANGELOG.md
.gitignore
.github/workflows/build.yml actions/setup-java@v4 temurin 21, mvn -B -U clean package, upload-artifact
src/main/java/dev/serverdev/<module>/
    <Module>Plugin.java
    command/     <Module>Command.java
    config/      <Module>Config.java, ConfigLoader.java
    text/        Messages.java
    (detect|packet|integration|session|...)
src/main/resources/plugin.yml | paper-plugin.yml, config.yml, messages.yml
src/test/java/...           JUnit 5, без Mockito-тяжести
docs/                       ARCHITECTURE.md, DETECTION.md, GRIM.md, PERFORMANCE.md
tools/                      скрипты стенда (у AntiBaritone)
```

## pom.xml

* `groupId dev.serverdev` (AntiCore — `com.github.csgo228cheese-blip`, публикуется в JitPack).
* Java 21 (`maven.compiler.release`), UTF-8, `finalName = <Name>-${project.version}`.
* Зависимости `provided`: `io.papermc.paper:paper-api`, `com.github.retrooper:packetevents-spigot`,
  опционально `org.jetbrains:annotations`; `test`: `junit-jupiter 5.11.4`.
* Плагины: compiler 3.13.0 (`-parameters`), surefire 3.5.2 (`trimStackTrace=false`), shade 3.6.0
  (только собственный артефакт), resources `filtering=true`.
* Репозитории: papermc, codemc-releases, sonatype.

## plugin.yml (стиль AntiBaritone)

```yaml
name: AntiBaritone
version: '${project.version}'
main: dev.serverdev.antibaritone.AntiBaritonePlugin
api-version: '1.21'
authors: [ServerDev]
description: ...
load: POSTWORLD
softdepend: [PacketEvents, AntiCore, floodgate, AntiCheat, GrimAC]
commands: { ... aliases, permission }
permissions: { admin, alerts, bypass, ... default: op/false }
```

Модули на AntiCore используют `paper-plugin.yml` с `dependencies` и `join-classpath: true`;
AntiScope — standalone (как AntiBaritone), поэтому `plugin.yml` + `softdepend`.

## config.yml

* Первая строка — заголовок с именем плагина, `config-version` управляется плагином.
* Каждый ключ документирован комментарием: что делает, единицы, значение по умолчанию, риски.
* Значения по умолчанию безопасные: детект включён, наказания выключены
  (`scoring.punish.enabled: false`), агрессивные векторы off.
* `integrations.grim.enabled` + `suppress-native-alerts`.

## messages.yml

MiniMessage-строки с плейсхолдерами `%player%`, `%detail%`, `%score%` и т.п.

## README (эталон)

1. `# Name`
2. Один абзац: что делает, на чём, чего не делает (у AntiBaritone: «never cancels packets and
   never modifies the world»).
3. Абзац-связка + таблица модулей экосистемы со ссылками (в каждом README).
4. `## Requirements` — Paper 1.21.x, Java, PacketEvents, опциональные интеграции.
5. `## Build` — `mvn clean package`, имя jar, `mvn test`, число тестов.
6. `## Install` — что положить в `plugins/`, что создаётся при старте, права.
7. `## How it works` — механика, таблицы семейств/сигналов.
8. `## Configuration` — таблица `ключ | default | meaning` для главных ручек.
9. `## GrimAC/AntiCheat integration` — контракт, пример `punishments.yml`.
10. `## Commands and permissions` — таблица.
11. `## Compatibility notes` — ограничения, что не детектится.
12. `## License` — MIT.

Язык README — английский (как у всех модулей). Внутренние заметки/доки — русский допустим.

## Интеграция с AntiCheat (GrimAC-форк)

* Плагин ищет `AntiCheat`, затем legacy `GrimAC`.
* Через рефлексию: `ac.grim.grimac.api.GrimAPIProvider`, `...api.external.ExternalCheckApi`,
  `ExternalCheckDefinition`; проверка не должна требовать класса в compile-scope.
* `register(definition)` при активации, `unregister(id)` при выключении; `flag(uuid, id, verbose)`
  на алерт; verbose ≤ 512 символов.
* Одна проверка на модуль (AntiBaritone — `antibaritone`/`AntiBaritone`).
* Группа в `plugins/AntiCheat/punishments.yml` с `checks: ["AntiScope"]` включает наказания.
* Отсутствие API — одна информационная строка в лог, нативные алерты продолжают работать.

## Тесты (стандарт модуля)

* JUnit 5, без Spring/Mockito, чистые функции и маленькие фикстуры.
* Реплеи реального трафика там, где он есть (AntiBaritone — JSONL).
* У AntiBaritone 69 тестов и заявленное покрытие каждого семейства; у AntiCore — тесты ядра.
* Обязательно: конфиг-лоадер, классификаторы, состояния проб, NBT-кодирование по версиям,
  граничные случаи (пустой ответ, таймаут, чужой nonce, Bedrock, bypass).