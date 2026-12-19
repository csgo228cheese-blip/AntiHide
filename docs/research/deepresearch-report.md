# Эксплойты идентификации клиентов Minecraft: технический разбор для античита

Дата отчёта: 18.12.2026. Актуальная версия игры: 26.4 "Deep Freeze" (https://minecraft.wiki/w/26.4). Отчёт про три класса приёмов, которыми сервер получает данные о клиенте без согласия игрока и без видимых действий на экране: резолв translation/keybind-компонентов (таблички, наковальня), поведение клиента при запросах серверного ресурспака (кэш, localhost, статусы) и протокольные метки (brand, каналы, known packs). Для каждого вектора дано: механизм, пакетная последовательность, логика классификации в публичных реализациях, обходы и ссылки.

Источники разделены по надёжности. Код, который я прочитал сам, помечен как "код прочитан". Заявления из README без независимой проверки помечены "заявлено". Мои собственные выводы помечены "вывод".

## Сводная таблица

| Вектор | Что даёт серверу | Нужен ли клиентский мод | Статус на 26.x | Основной источник |
|---|---|---|---|---|
| Sign translation/keybind (MC-265322) | Наличие и версии модов по ключам перевода и биндам, язык, раскладка | Нет | Не исправлен Mojang | https://wurst.wiki/sign_translation_vulnerability |
| Anvil translation | То же, через переименование предмета | Нет | Не исправлен | https://github.com/JustAlittleWolf/ModDetectionPreventer |
| Pack-shim (серверный lang в ресурспаке) | Обнаружение самих фильтров (OpSec, ExploitPreventer) | Нет | Работает | https://wurstforum.net/d/1601 |
| Кэш ресурспаков (TrackPack) | Постоянный ID устройства, связка альтов | Нет | Работает на ванили, закрыт модами-защитниками | https://alaggydev.github.io/posts/cytooxien/ |
| Localhost-URL в запросе пака | Наличие локального HTTP-сервера клиента (LiquidBounce, порт 15000) | Нет | Частично закрыт | https://github.com/CCBlueX/LiquidBounce/issues/7007 |
| Brand и каналы (`minecraft:brand`, `minecraft:register`) | Лоадер, часть модов, спуфинг | Нет | Работает | https://github.com/RpYTMc/ClientInspector |
| Known packs, shader override | Моды, которые добавляют встроенные паки/шейдеры | Нет | Заявлено в README OpSec, независимых PoC не нашёл | https://github.com/aurickk/OpSec |
| Companion-мод на клиенте | Полный список модов с SHA-256 | Да | Работает, но не атрибутивен | https://github.com/RpYTMc/ClientInspector |

## 1. Резолв translation и keybind на табличке (MC-265322)

### Механизм

Текстовые компоненты Minecraft имеют два типа содержимого, которые клиент разворачивает локально. `translate` берёт ключ и подставляет значение из языка клиента (если ключа нет, показывается сам ключ или `fallback`). `keybind` берёт ключ управления и показывает назначенную клавишу. Оба работают и с модовыми ключами, потому что моды добавляют свои lang-файлы и биндинги в те же таблицы (объяснение автора Wurst: https://wurstforum.net/d/447-wurst-7411-security-fix).

Утечка возникает в экране редактирования таблички. Он превращает содержимое в обычный текст, чтобы его можно было редактировать, и при закрытии отправляет серверу этот текст пакетом Update Sign. Сервер открывает экран и закрывает его в том же тике, игрок ничего не видит, а за секунду можно прогнать много проб (там же, пост Alexander01998).

- Затронуты версии 1.20 и новее: https://wurst.wiki/sign_translation_vulnerability
- Mojira: https://bugs.mojang.com/browse/MC-265322 (Unresolved). По словам автора Wurst, Mojang не считает это уязвимостью безопасности и не относит к приоритетным багам (https://wurstforum.net/d/447-wurst-7411-security-fix).

### Пакетная последовательность (Java Edition)

Одинакова во всех трёх прочитанных реализациях (SNITCH, ClientInspector, CheckHacks):

1. Block Change: в позиции пробы ставится табличка (OAK_SIGN).
2. Block Entity Data: в табличку записывается `front_text.messages` (до 4 строк) с компонентами `translate` или `keybind`.
3. Open Sign Editor (позиция, front=true).
4. Close Window/Container Close (id 0), сразу же.
5. Block Change: возвращается исходный блок.
6. Клиент присылает Update Sign (x, y, z, front, 4 строки). Сервер сопоставляет ответ с пробой и отменяет пакет.

Формат NBT зависит от версии клиента. CheckHacks в `PacketSignProbe.java` выбирает структурный compound (`translate`, `fallback`, `keybind`) для 1.21.5 и новее и JSON-строки Gson для более старых. Серверу, который держит ViaVersion-клиентов, нужен именно такой выбор по протокольной версии.

Минимальная схема на Paper+PacketEvents (мой пример по логике CheckHacks, не копия кода):

```java
// 1. поставить фейковую табличку в свободной позиции под ногами игрока
send(player, new BlockChange(pos, OAK_SIGN));
// 2. записать компоненты в front_text.messages
send(player, new BlockEntityData(pos, SIGN, nbt(lines)));
// 3. открыть редактор и закрыть его в том же тике
send(player, new OpenSignEditor(pos, true));
send(player, new CloseWindow(0));
// 4. вернуть реальный блок
send(player, new BlockChange(pos, realBlockState));
// 5. в listener пакета UpdateSign: сверить pos и nonce, event.setCancelled(true)
```

### Что именно кладут в строки

Таблица ключей из прочитанных реализаций:

- Хак-клиенты: `key.meteor-client.open-gui`, `liquidbounce.module.killaura.name`, `bleachhack.module.killaura`, `emc.module.killaura.name` (Aristois), `descriptions.combat.aura` (ThunderHack).
- Утилиты: `key.freecam.toggle`, `key.wurst.zoom`, `xray.mod_name`, `cracker.already` (SeedCrackerX), `baritone.setting.allowBreak`, `litematica.hotkey.name.openmainmenuscreen`, `gui.xaero_minimap`.
- Реальный боевой список Cytooxien (ключи, которые сервер запрашивал при входе): https://raw.githubusercontent.com/JustAlittleWolf/ModDetectionPreventer/1.20.4/CytooxienDetectedMods.md. Среди них `key.killaura`, `key.meteor-client.open-gui`, `sodium.option_impact.low`, `of.key.zoom`, `tweakeroo.gui.button.config_gui.tweaks`.

Правила ClientInspector, которые ссылаются на такие ключи: https://github.com/RpYTMc/ClientInspector/blob/HEAD/src/main/java/rp/clientinspector/rules/DefaultRules.java

### Как реализовано в публичных детекторах (код прочитан)

SNITCH (https://github.com/Lokifisch/SNITCH, файл https://raw.githubusercontent.com/Lokifisch/SNITCH/HEAD/src/main/java/dev/lokifisch/snitch/ProbeService.java):

- Paper-плагин на ProtocolLib. Четыре ключа на табличку, пачки отправляются по одной на игрока, следующая уходит после ответа или тайм-аута.
- Каждый ключ идёт как `Component.translatable().key(k).fallback(random)`, где `random` это "sn"+base36. Набор выданных fallback хранится в `issued`, поэтому запоздавшие ответы отбрасываются.
- Позиция пробы смещается по `batchSeq & 7`. CLOSE_WINDOW идёт через `closeDelayTicks`, откат блока через `revertDelayTicks`.
- Ключ помечается, если ответ непустой, не равен fallback и не равен самому ключу.
- Вывод: ответ, равный сырому ключу, SNITCH считает чистым. Значит, клиент с фильтром, возвращающим сырой ключ вместо fallback, проходит как ванильный (см. CheckHacks ниже, он ловит именно это).

ClientInspector (https://github.com/RpYTMc/ClientInspector, `SignProbe.java`):

- До трёх ключей на табличку. В четвёртой строке 8-символьный случайный nonce (SecureRandom, a-z0-9), который привязывает ответ к пачке.
- Каждый ключ обёрнут: `Text.translatable("%s", inner)`, где `inner` это `translatable(id)` или `keybind(id)`. Фильтры, которые смотрят только на содержимое верхнего уровня, такую вложенность пропускают (то же в публичном баг-репорте Meteor: https://github.com/MeteorDevelopment/meteor-client/issues/5864).
- NBT front_text кодируется собственным `SignText.CODEC` сервера, `is_waxed=false`. Позиция в колонке игрока ниже ног, желательно без block entity. После пробы восстанавливается настоящая block entity.
- `resolvedBy()`: пустой ответ, сырой id, префикс id или ответ, содержащий id, считаются "не разрешилось". Это защищает от ложных срабатываний за транслирующими прокси вроде ViaVersion.
- Состояния пробы: REPLIED, BLANKED, NO_REPLY, NOT_RUN.
- `CanaryCheck`: ключи-канарейки принадлежат модам, наличие которых доказано каналами (Fabric API: `pack.source.fabricmod`, Simple Voice Chat: `key.push_to_talk`). Если канарейка вернулась сырой, значит ответ отфильтрован: состояние FILTERED, правило `probe-filtered`, по умолчанию только alert.
- `probe-blocked` срабатывает, если табличка пустая или ответа нет.
- Ограничение, указанное в README: OpSec в режиме AUTO добавляет в белый список все моды, у которых есть каналы, поэтому канарейки его не ловят.

CheckHacks (https://github.com/branduzzo/CheckHacks, `CheckManager.java` и `PacketSignProbe.java`):

- Три строки с пробами и четвёртая контрольная: `Component.keybind("key.forward")`. Ванильный клиент отвечает назначенной клавишей (по умолчанию "W"). Если пришёл сырой `key.forward`, значит, на клиенте стоит фильтр, и флаг `exploitPreventer=true`.
- Режимы проверки (таблица решений из `evaluateResponse`):

| Режим | Ответ равен ключу | Ответ начинается с fallback | Иной ответ |
|---|---|---|---|
| METEOR | DETECTED | NOT_DETECTED | DETECTED |
| TRANSLATE | PROTECTED | NOT_DETECTED | DETECTED |
| KEYBIND | NOT_DETECTED (PROTECTED, если на контроле пойман фильтр) | n/a | DETECTED |

- Режим METEOR реализует тот самый приём с fallback: ванильный клиент без мода вернёт fallback, фильтр Meteor вернёт сырой ключ (issue https://github.com/MeteorDevelopment/meteor-client/issues/6185).
- Тайм-аут пачки: `timeout-ticks: 200`, ответ не пришёл означает PROTECTED. `doublecheck: true` повторяет проверку при срабатывании. Результат выполняется командой `command-if-positive`, например `tempban %player% 14d Cheating`.
- Позиция: ближайший воздух в пределах ±16 по вертикали.
- Есть хуки в Grim, Vulcan, Spartan и Matrix. Пример конфига: https://raw.githubusercontent.com/branduzzo/CheckHacks/HEAD/src/main/resources/checkhacks.yml

ModFingerprint / TexturepackAnticheat-fabric (https://github.com/NorkelL/TexturepackAnticheat-fabric): Fabric-мод на стороне сервера для 1.21.11, ответ перехватывается mixin'ом `ServerPlayNetworkHandler#onUpdateSign` и переносится в основной поток. Режимы сравнения: EQUALS, NOT_RAW_KEY, CONTAINS, REGEX, PACK_SHIM, PACK_SHIM_CANARY. Исключает Bedrock/Floodgate по старшим 64 битам UUID, равным 0. Автобана по умолчанию нет.

### Вариант через наковальню

Сервер открывает наковальню (виртуальный экран), в слоте переименования лежит предмет, имя которого это translation-ключ. Клиент разворачивает имя и шлёт пакет переименования с уже переведённой строкой. Источник: README ModDetectionPreventer (https://github.com/JustAlittleWolf/ModDetectionPreventer), авторство идеи приписано Frog (`@croaak`). Патчи, которые закрывали только табличку, вернули уязвимость через наковальню (https://wurstforum.net/d/1601). Код наковальни в публичных детекторах я не читал, поэтому детали пакетов не привожу. Плагины с обоими вариантами: NoString (https://craftrank.org/resources/8508-nostring, это защитный мод), DonutSMP использует таблички и наковальни (https://donutpedia.wiki/wiki/Anticheat).

### Как защищаются клиенты и как это распознаётся

- Wurst: с версии 7.41.1 собственный слой переводов, не связанный с системой Minecraft, поэтому ключей Wurst на табличке нет вообще (https://wurstforum.net/d/1601). Для детектора это значит, что Wurst по этому вектору не виден. LiquidBounce, по заявлению ClientInspector, тоже хранит строки вне lang-системы, но CheckHacks и MoidAC заявляют обратное для LiquidBounce и BleachHack. Я не проверял это на стенде, расхождение остаётся открытым.
- Фильтры (ExploitPreventer, OpSec, Meteor, ModDetectionPreventer, SignShield): подставляют сырой ключ вместо перевода. Автор Wurst указывает, что такой подход хрупок по двум причинам: нужно закрывать каждую поверхность (после табличек подошла наковальня) и сам фильтр обнаруживается через серверный ресурспак (https://wurstforum.net/d/1601, цитата и пример "exploited in the wild").
- Код ExploitPreventer (прочитан, https://github.com/NikOverflow/ExploitPreventer): `TranslatableContentsMixin` оборачивает `Language.getOrDefault` в `decompose`. Если компонент помечен как пришедший из пакета (`ep$mark`) и ключ не разрешён, используется `ClientLanguage`, собранный только из ванильных и серверных переводов (`getServerTranslations()`). Разрешены ключи ванили, ключи модов в статусе ALLOWED и модов "по умолчанию": набор модулей Fabric API (`fabric-resource-loader-v1`, `fabric-registry-sync-v0` и др.), а также моды, которые регистрируют payload-типы, и их зависимости (`PayloadTypeRegistryImplMixin` определяет мод по стеку вызова). Вывод: у мода, который не регистрирует каналы (типичный клиент-чит), перевод скрывается, а у мода с сетевой частью (Simple Voice Chat) резолвится, поэтому канарейки ClientInspector строятся на таких модах.
- Серверные переводы EP пропускает намеренно. Это означает, что пак-шим (следующий раздел) увидит у EP-клиента значение из пака, как у ванили. По коду EP этот вектор его не отличает; ClientInspector заявляет, что отличает по канарейкам, но проверить это на стенде у меня не вышло.
- Meteor: фильтр на табличке убран в марте 2026 (PR #6186, по ClientInspector). Попытка поддержать переписанную систему закрыта (https://github.com/MeteorDevelopment/meteor-client/pull/6449), мейнтейнеры рекомендуют ExploitPreventer. Issue про обнаружение на DonutSMP: https://github.com/MeteorDevelopment/meteor-client/issues/6183. Вариант с вложенными `with`/`%s`: https://github.com/MeteorDevelopment/meteor-client/issues/5864. Вариант с fallback: https://github.com/MeteorDevelopment/meteor-client/issues/6185 (OpSec закрывает его отключением `AbstractSignEditScreenMixin`, "Meteor Fix").

### Что делать детектору

1. Для каждого ключа использовать fallback со случайной строкой на пачку. Ответ, равный сырому ключу, считать сигналом фильтра, а не чистым ответом (в SNITCH это пропущено).
2. Оборачивать ключи в `%s` и добавлять вложенность через `with`, чтобы обойти фильтры верхнего уровня.
3. Добавлять контрольную строку с ванильным keybind (как `key.forward` в CheckHacks).
4. Привязывать ответ к пачке nonce и сверять позицию. Отменять Update Sign.
5. Различать "ответа нет" (сторонний мод заблокировал табличку), "пусто", "сырой ключ" и "перевод".
6. Дать минимум два независимых сигнала перед баном (ключ мода и канал, brand или пак-шим), не банить только по одной пробе.
7. Не пробивать Bedrock/Floodgate-игроков.

## 2. Серверный ресурспак как канал: пак-шим

Идея: сервер сам определяет перевод для ключа мода внутри принудительного пака (`assets/minecraft/lang/en_us.json`). Дальше сравнивается ответ пробы на табличке.

Реализация в ModFingerprint (README и код `PackShim`, https://github.com/NorkelL/TexturepackAnticheat-fabric):

- Пак содержит записи вида `modfingerprint.probe.alive` -> `MFP_PROBE_pack_loaded` (канарейка), `key.meteor-client.open-gui` -> `MFP_PROBE_meteor_open`, `key.wurst.zoom`, `key.freecam.toggle`, `key.baritone.toggle`.
- Пробы отправляются только после статуса пака SUCCESSFULLY_LOADED (иначе канарейка не имеет смысла).
- Классификация по ответу:

| Ответ на ключ | Смысл | Уровень |
|---|---|---|
| Строка шима | Ванильный клиент, пак применён | CLEAN |
| Сырой ключ | Перехватчик переводов (`translation-interceptor`, OpSec-подобный) | EVASION |
| Любая другая строка | Реальный мод со своей подписью (`mod-label`) | CONFIRMED_MOD |
| Канарейка не вернулась | Пак обойдён (`pack-bypass`) | SUSPICIOUS |

Уровни в `Classifier`: CLEAN, SUSPICIOUS, LIKELY_MOD, CONFIRMED_MOD, EVASION. Приоритет мод-строки над шимом в клиенте заявлен автором, но я не проверял порядок загрузки языков на стенде.

Подтверждающая сторона: автор Wurst прямо пишет, что фильтрацию можно обнаружить, если сервер добавит строку через ресурспак, и что это использовали в реальности (https://wurstforum.net/d/1601). Обход: OpSec, режим "Bypass Server Pack Requirement" оставляет lang серверного пака (README https://github.com/aurickk/OpSec).

## 3. Фингерпринт через кэш ресурспаков (TrackPack)

Описание: https://alaggydev.github.io/posts/cytooxien/ (03.10.2025), PoC: https://github.com/ALaggyDev/TrackPack, код https://raw.githubusercontent.com/ALaggyDev/TrackPack/main/src/main/java/laggy/trackpack/TrackPack.java. Обсуждение: https://github.com/CCBlueX/LiquidBounce/issues/7007, https://github.com/Wurst-Imperium/Wurst7/issues/1226, https://liquidbounce.net/blog/minecraft-servers-are-fingerprinting-you-FpMc2K9X.

### Механизм

Клиент хранит скачанные серверные паки в `.minecraft/downloads` по ключу UUID пака, с журналом `log.json`. Этот кэш общий для всех аккаунтов на устройстве и переживает смену ника и IP. Сервер отправляет запрос пака с известными UUID и SHA-1, но URL заведомо нерабочий. Если пак в кэше, клиент не качает его, а если нет, получает ошибку скачивания. По статусу ответа сервер читает один бит.

### Протокол (код TrackPack прочитан)

1. Условие: игрок уже принял основной пак сервера (иначе экран запроса насторожит).
2. Плагин отправляет N паков (`sendResourcePacks(ResourcePackRequest ... required(true))`), у каждого фиксированный UUID, SHA-1 и `BAD_URL = "http://127.0.0.1:0"`.
3. В `PlayerResourcePackStatusEvent` статус DISCARDED означает "пак уже в кэше" (бит 1). FAILED_DOWNLOAD означает "в кэше нет" (бит 0).
4. Маска из N битов это ID устройства.
5. Маска 0: новый игрок. `generateNewFingerprintId` выбирает N/2 случайных битов, `sendMarkedPacks` отправляет настоящие URL для этих битов, клиент кэширует их. В следующий раз маска будет ненулевой, и это постоянный ID.
6. В комментариях автор советует рандомизировать порядок паков.

Ёмкость: при 28 паках и 6 установленных битах получается C(28,6) = 376 740 комбинаций, при половине (14) уже 40 116 600 (мой расчёт). Фингерпринт устойчив к смене аккаунта, сброс возможен только очисткой каталога downloads.

### Реальный случай: Cytooxien

По описанию автора, 28 паков с `https://resource.cytooxien.de/generate/{n}`, номер в `pack.mcmeta`. Тосты о сбое скрыты пустыми переводами во всех 134 языках и прозрачным фоном тоста. EXIF-дата эксплойта 24.01.2024. Сообщение в Mojang отправлено, ответа нет (по блогу).

### Защита и как её распознавать

- Раздельный кэш на аккаунт: LiquidBounce (MixinDownloader), Meteor (коммит https://github.com/MeteorDevelopment/meteor-client/commit/e241e7d, mixin `DownloaderMixin` подменяет `directory.resolve(uuid)` на `directory.resolve(accountUuid).resolve(packUuid)`), Wurst 7.50.3, ExploitPreventer (`DownloadQueueMixin`: `cacheDir/<gameProfile.id>/<packUuid>`, код прочитан).
- Вывод для античита: у клиента с изоляцией кэша при каждом новом входе маска равна 0. Аккаунт, который возвращается, но каждый раз выглядит "новым устройством", можно пометить как использующий изоляцию кэша. Это слабый сигнал, самостоятельно его для бана использовать нельзя.
- Этический и правовой риск: сопоставление аккаунтов по постоянному ID устройства без уведомления нарушает приватность. В ЕС это персональные данные, нужно основание и раскрытие в политике.

## 4. Запрос пака на localhost

Issue: https://github.com/CCBlueX/LiquidBounce/issues/7007 (03.10.2025). LiquidBounce Nextgen поднимает HTTP-сервер для тем на порту 15000.

Проба: сервер отправляет запрос пака с URL `http://127.0.0.1:15000/default/img/steve.png` и произвольным SHA-1. Статусы ответа различаются однозначно:

- обычный клиент: FAILED_DOWNLOAD;
- клиент с LiquidBounce: ACCEPTED, DOWNLOADED, FAILED_RELOAD (файл скачался, но не распознан как пак).

Регрессия появилась после коммита 38b8ce9 (по issue, моложе пяти месяцев на момент отчёта). Первый патч (проверка хоста) обошёлся 302-редиректом с внешнего URL на `http://127.0.0.1:15000/...` (там же, комментарии). Следующие меры: проверки редиректов, рандомизация порта, интероп-аутентификация.

ExploitPreventer, `HttpUtilMixin` (код прочитан): перехватывает `HttpUtil.downloadFile`. Если адрес сервера не локальный, а URL локальный, то все редиректы обрабатываются вручную (`setInstanceFollowRedirects(false)`), каждый `Location` проверяется заново. Перед отказом клиент всё равно открывает сокет на этот адрес и порт и закрывает его, затем бросает `IllegalStateException`. Вывод: так сохраняется похожее на ванильное сетевое поведение. Исключение сделано для серверов с локальным адресом.

Для античита обобщение вектора на другие порты (чит-клиенты с локальными панелями, например гипотеза про CheatUtils на 5005) подтверждений не имеет. Сканирование локальных портов клиента это уже вторжение в среду пользователя, и я не рекомендую включать его в продукт без явного согласия.

## 5. Brand, каналы, known packs, шейдеры

- `minecraft:brand`: Fabric добавляет `,fabric` к любому бренду, кроме "vanilla", а "vanilla" превращает в "fabric". Velocity добавляет суффикс " (Velocity)". Нормализация в ClientInspector: `BrandNormalizer` (прочитан). Спуфы разных клиентов: жёстко записанные строки `lunarclient:v2.21.33-2612` (LiquidBounce), `lunarclient:1.20.4`/`1.20.1` (ThunderHack), `CB` (CheatBreaker spoof) в `DefaultRules`.
- Противоречия: бренд "vanilla" при каналах `fabric:*`, `c:*`; бренд Lunar без каналов `lunar:*`; бренд Feather без `feather:*`; "fabric" без каналов (слабый сигнал, только лог). Эти правила в DefaultRules (прочитаны).
- Каналы: в `minecraft:register` (конфигурационная фаза) клиент перечисляет зарегистрированные каналы. ExploitPreventer плагинные каналы не скрывает (https://modrinth.com/mod/exploitpreventer), OpSec умеет подменять (режимы OFF/AUTO/CUSTOM).
- Known packs (заявлено в README OpSec, независимого PoC нет): сервер присылает список известных ему паков, клиент отвечает перечнем тех, которые знает. Моды Fabric могут добавлять в ответ встроенные паки. OpSec с 1.21.11 вычищает такие записи.
- Shader override (заявлено только в README OpSec): серверный пак может подменять `assets/<mod>/shaders/`, что вызывает сбой или пустой GUI у мода. Реакция клиента (краш, ошибка загрузки) раскрывает наличие мода. OpSec опцией "Strip Mod Shader Overrides" это блокирует.
- Репозиторий OpSec: https://github.com/aurickk/OpSec (архивирован 10.08.2026), Modrinth https://modrinth.com/mod/opsec. Форки: https://github.com/SU4G3/OpSec-Enhanced, https://github.com/KozukiYOMA/OpSec-Enhanced, https://www.curseforge.com/minecraft/mc-mods/opsec-community-edition.

## 6. Клиентская часть (companion)

ClientInspector поставляет в одном jar и серверную, и клиентскую часть. Клиентская часть при старте в фоновом потоке строит `ModInventory` (код прочитан): для каждого мода по данным Fabric Loader id, версию, флаг вложенности (jar-in-jar) и SHA-256 внешнего jar (до 8 уровней вложенности).

Протокол (`CompanionProtocol`, прочитан):

- В конфигурационной фазе сервер шлёт `HelloPayload` по каналу `clientinspector:hello`, клиент отвечает `ReportPayload` с nonce (UUID), версией лоадера и игры и списком модов.
- Лимиты: не более 512 модов, 30 КБ на отчёт при предельных 32767 байтах для C2S-payload. Если отчёт не влезает, сначала выбрасываются хэши, потом записи.
- Ограничение: клиент отправляет то, что захочет. Подделка отчёта тривиальна, это не аттестация. Реальную ценность имеет только согласие игрока, например на турнирах.

Аналоги: INDL Xray Detected (клиентский мод, сканирует ресурспаки и отчитывается серверу, 1.20.1 Forge: https://www.curseforge.com/minecraft/mc-mods/indl-xray-detected).

## 7. Контекст безопасности

Minecraft2Shell: RCE через шрифт в ресурспаке (FreeType). PoC опубликован 22.11.2026, ответ Mojang 24.11, исправлено в 26.1-26.3 и в предрелизах 26.4 через официальный лаунчер: https://craftcontrol.org/news/minecraft2shell-resource-pack-vulnerability/. Это вне темы фингерпринтинга, но показывает, насколько принудительные паки опасны для игроков и почему часть клиентов отключает их или фильтрует.

## 8. Рекомендации по архитектуре античита

1. Слои: sign/anvil-проба (nonce, fallback, `%s`-обёртка, контрольная строка), brand и каналы, пак-шим, при согласии клиентский companion.
2. Классифицируйте результат, а не бинарный вердикт: CLEAN, SUSPICIOUS (фильтры, блокировка), LIKELY_MOD, CONFIRMED_MOD (как в ModFingerprint). Для бана требуйте два независимых сигнала.
3. Для фильтров переводов выбирайте мягкое действие: лог и алерт (так по умолчанию в ClientInspector). Иначе вы наказываете игроков за приватность.
4. Ключи берите из lang-файлов модов актуальной версии и проверяйте на тестовом стенде. Списки устаревают с каждым релизом.
5. Исключайте Bedrock/Floodgate, ViaVersion-клиентов обрабатывайте отдельно (версия NBT, усечённые ответы).
6. Не привязывайте бан к кэш-фингерпринту без раскрытия в правилах сервера и политике приватности.
7. Версионные риски: проверяйте пробы на каждом снапшоте. Wurst и LiquidBounce уже обходят lang-систему, поэтому проба по ключам для них недостаточна, нужны поведенческие детекторы (Grim, Vulcan и подобные).
8. Тестовая процедура: вручную поставить табличку командой `/setblock ~ ~ ~ oak_sign{front_text:{messages:[...]}}` (пример на https://wurst.wiki/sign_translation_vulnerability) и сверить ответы на ванили, с Meteor, с Wurst, с ExploitPreventer и с OpSec.

## 9. Что не подтверждено

- Видимость LiquidBounce и BleachHack по translation-ключам: источники противоречат друг другу.
- Known packs и shader override: только README OpSec.
- MoidAC (https://github.com/Moid-M/MoidAC, 0 звёзд) и ClientInspector новые, их заявления о покрытии не проверены на стенде.
- Порядок приоритета языков (мод против серверного пака) при пак-шиме: заявлено автором ModFingerprint, не проверено.
- Anvil-вариант: пакетные детали не подтверждены кодом детектора.

## Прямые ссылки

Описания и PoC:
- https://wurst.wiki/sign_translation_vulnerability
- https://bugs.mojang.com/browse/MC-265322
- https://wurstforum.net/d/447-wurst-7411-security-fix
- https://wurstforum.net/d/1601-what-does-wurst-do-vs-translation-exploits
- https://alaggydev.github.io/posts/cytooxien/
- https://github.com/ALaggyDev/TrackPack
- https://raw.githubusercontent.com/ALaggyDev/TrackPack/main/src/main/java/laggy/trackpack/TrackPack.java
- https://github.com/CCBlueX/LiquidBounce/issues/7007
- https://github.com/Wurst-Imperium/Wurst7/issues/1226
- https://liquidbounce.net/blog/minecraft-servers-are-fingerprinting-you-FpMc2K9X
- https://github.com/MeteorDevelopment/meteor-client/issues/5864
- https://github.com/MeteorDevelopment/meteor-client/issues/6183
- https://github.com/MeteorDevelopment/meteor-client/issues/6185
- https://github.com/MeteorDevelopment/meteor-client/pull/6449
- https://github.com/MeteorDevelopment/meteor-client/commit/e241e7d
- https://donutpedia.wiki/wiki/Anticheat
- https://github.com/NikOverflow/ExploitPreventer/blob/master/HALL_OF_SHAME.md
- https://raw.githubusercontent.com/JustAlittleWolf/ModDetectionPreventer/1.20.4/CytooxienDetectedMods.md

Детекторы (серверная сторона):
- https://github.com/Lokifisch/SNITCH
- https://raw.githubusercontent.com/Lokifisch/SNITCH/HEAD/src/main/java/dev/lokifisch/snitch/ProbeService.java
- https://github.com/NorkelL/TexturepackAnticheat-fabric
- https://github.com/RpYTMc/ClientInspector
- https://raw.githubusercontent.com/RpYTMc/ClientInspector/HEAD/src/main/java/rp/clientinspector/rules/DefaultRules.java
- https://github.com/branduzzo/CheckHacks
- https://raw.githubusercontent.com/branduzzo/CheckHacks/HEAD/src/main/java/me/branduzzo/checkHacks/utils/PacketSignProbe.java
- https://raw.githubusercontent.com/branduzzo/CheckHacks/HEAD/src/main/java/me/branduzzo/checkHacks/managers/CheckManager.java
- https://github.com/Moid-M/MoidAC
- https://github.com/Bram1903/TotemGuard
- https://github.com/applepvp-club/AppleModDetector
- https://github.com/romix42/DirtyDetect
- https://github.com/DEAMJAVA/IdBan
- https://www.spigotmc.org/resources/cheatdetector.134018/
- https://www.spigotmc.org/resources/wedercheatdetector.138649/
- https://modrinth.com/plugin/iron-moddetector
- https://modrinth.com/plugin/citadelac
- https://modrinth.com/plugin/modwatch
- https://modrinth.com/plugin/checkhacks

Защитные моды:
- https://github.com/NikOverflow/ExploitPreventer
- https://modrinth.com/mod/exploitpreventer
- https://github.com/aurickk/OpSec
- https://modrinth.com/mod/opsec
- https://craftrank.org/resources/8508-nostring
- https://modrinth.com/mod/signshield
- https://github.com/JustAlittleWolf/ModDetectionPreventer
- https://github.com/M1HK0/translation-key-exploit-fix
- https://github.com/DEAMJAVA/D-Utils
- https://github.com/cev-api/Wurst7-CevAPI/wiki/Anti-Fingerprint

Прочее:
- https://minecraft.wiki/w/26.4
- https://www.curseforge.com/minecraft/mc-mods/indl-xray-detected
- https://craftcontrol.org/news/minecraft2shell-resource-pack-vulnerability/
