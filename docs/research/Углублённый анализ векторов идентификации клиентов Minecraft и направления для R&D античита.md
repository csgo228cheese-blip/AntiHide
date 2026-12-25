# Углублённый анализ векторов идентификации клиентов Minecraft (1.20.2–26.4) и направления для R&D античита

Дата отчёта: 25.12.2026. Базовая версия игры: Minecraft Java Edition 26.4. Этот отчёт продолжает предыдущий разбор (таблички MC-265322, наковальня, TrackPack, localhost-пробы на порт 15000, базовый `minecraft:brand` и `minecraft:register`) и фокусируется на двух задачах: разобрать реальные, но малоизвестные векторы, упущенные в первом отчёте, и очертить перспективные области в клиенте Minecraft 1.20.5–26.4, протоколе и стеке JVM/JDK, где можно искать новые сигналы для античита.

Уровень достоверности каждого тезиса обозначен явно: "код прочитан" (проверено в исходниках репозиториев), "подтверждено в трекере/релизах" (описано в GitHub issues/changelogs с привязкой к классам клиента) и "направление R&D" (архитектурная гипотеза для самостоятельной проверки на стенде).

## Сводная матрица новых и упущенных векторов

| Вектор | Версии MC | Что раскрывает | Достоверность | Риск приватности / FP |
|---|---|---|---|---|
| `ChunkBatchSizeCalculator` (тайминг чанков) | 1.20.2–26.4 | Непрерывный float-профиль производительности железа/модов, связка альтов | Код прочитан (OpSec-Enhanced) | Средний / требует накопления статистики |
| HTTP-заголовки ресурспака (`X-Minecraft-*`) | 1.20.3–26.4 | Реальная версия MC (детекция ViaFabricPlus), реальный IP, TLS/JDK | Подтверждено (ExploitPreventer #65, OpSec-Enhanced) | Высокий (IP-корреляция при прокси) |
| Zero-click URL скинов/плащей (`GameProfile`, `Skull`, `Mannequin`) | 1.20.6–26.4 | Прямой HTTP-запрос от клиента без клика (IP, User-Agent, TLS/JA3) | Код прочитан (OpSec-Enhanced #12–14) | Критический (IP-граббер, не рекомендуется для продакшена) |
| Входящий пробинг мод-каналов (`CustomPayload`) | 1.20.5–26.4 | Скрытый Fabric API или конкретный мод даже при спуфе `vanilla` | Код прочитан (OpSec V1.1.7, CapPreventer) | Низкий, но может кикать клиента исключением |
| `SelectKnownPacks` (`fabric` / `neoforge`) | 1.20.5–26.4 | Встроенные паки установленных модов в фазе Configuration | Код прочитан (OpSec, OpSec-Enhanced #8) | Низкий |
| `ModdedNetworkQueryPayload` (NeoForge) | 1.21.1–26.x | Полный список модов/каналов NeoForge в обход `minecraft:register` | Подтверждено (OpSec-Enhanced V1.7.0) | Низкий |
| `StoreCookie` / `CookieRequest` + `Transfer` | 1.20.5–26.4 | Сохранение 5 КБ метки на клиенте между переходами серверов | Код прочитан (OpSec-Enhanced V1.5.0) | Средний |
| Отсутствие `ServerboundChatSessionUpdatePacket` | 1.19.3–26.4 | Моды отключения подписи чата (No Chat Reports, часть читов) | Подтверждено (OpSec V1.1.6, V1.7.0) | Средний (задевает легитимных пользователей NCR) |
| Граф зависимостей модов и `deprecated.json` | 1.21.2–26.4 | Выборочная фильтрация переводов (OpSec/EP), отравление ключей | Код прочитан (OpSec V1.1.5, EP) | Низкий |
| Кросс-проверка `ClientInformation` и локали | 1.20–26.4 | Нормализаторы/спуферы настроек клиента | Подтверждено (OpSec-Enhanced #7, V1.9.1) | Низкий |
| Пробинг HTTP-редиректов (305 / лимит / сокеты) | 1.20–26.4 | Наличие локальных URL-блокеров (ExploitPreventer / OpSec) | Подтверждено (OpSec V1.1.4–1.1.5, EP) | Низкий |
| Пакет `minecraft:mod_list` | 26.4+ | Декларативный список модов (Fabric и NeoForge не заполняют) | Подтверждено (26.4 Snapshot 1, EP #86) | Низкий (тривиально подделывается) |
| `OptiFine FastMath` / таблицы `sin`/`cos` | 1.8–26.x | Не-ванильная математика движения (разница ~\(10^{-4}\) м) | Код прочитан (Grim `OptifineFastMath.java`) | Низкий |
| `ClientTickEnd` и порядок пакетов в тике | 1.21.2–26.4 | Эмуляция ViaVersion/ViaBackwards, не-ванильные клиенты и боты | Код прочитан (Grim, Astral) | Низкий |
| JVM TLS (JA3/JA4), GC-паузы, TCP-стек (p0f/JA4T) | Все версии | Сборка JDK, лаунчер, ОС, несоответствие прокси/клиента | Направление R&D | Средний |

---

## Раздел I. Подтверждённые векторы, упущенные в первом отчёте

### 1.1. Оракул производительности загрузки чанков (`ChunkBatchSizeCalculator`)

С версии 1.20.2 в протоколе работает адаптивная подача чанков. Клиент замеряет реальное настенное время обработки каждого полученного батча чанков (экспоненциально сглаженные наносекунды на чанк) в классе `net.minecraft.client.multiplayer.ChunkBatchSizeCalculator` и возвращает серверу число с плавающей точкой `desiredChunksPerTick` в пакете `ServerboundChunkBatchReceivedPacket` после каждого батча.

Почему это работает как фингерпринт (код прочитан в `SU4G3/OpSec-Enhanced`, файл `ChunkBatchSizeCalculatorMixin.java`, релиз V1.7.0-enhanced от 04.10.2026: https://github.com/SU4G3/OpSec-Enhanced/releases/):

- Значение представляет собой непрерывный `float`, отражающий скорость CPU, памяти и конкретной связки модов рендера/чанк-парсинга (ваниль, Sodium, Lithium, VulkanMod) на конкретной физической машине.
- В отличие от одноразовых настроек, клиент шлёт эту метрику непрерывно в течение всей сессии. Распределение значений и дробная часть относительно стабильны между заходами с одного ПК, что позволяет использовать сигнал для корреляции альтернативных аккаунтов.
- Как защищаются: `OpSec-Enhanced` в `ChunkBatchSizeCalculatorMixin` округляет `getDesiredChunksPerTick()` до целого числа и добавляет фиксированный на время сессии сдвиг \(\pm 1\), чтобы сервер не мог связывать аккаунты по узкому диапазону значений.
- Что это даёт античиту: во-первых, профиль производительности и аномалии (например, абсолютно плоское целое значение без дробной части указывает на клиент с миксином вроде OpSec-Enhanced); во-вторых, дополнительный слабый фактор корреляции устройств. Самостоятельным основанием для наказания быть не может.

### 1.2. HTTP-заголовки скачивания ресурспака и детекция ViaFabricPlus

Когда клиент скачивает серверный ресурспак через `HttpUtil.downloadFile` (начиная с 1.20.3+), он отправляет HTTP-запрос, содержащий набор служебных заголовков:

- `X-Minecraft-Username`
- `X-Minecraft-UUID`
- `X-Minecraft-Version`
- `X-Minecraft-Version-ID`
- `X-Minecraft-Pack-Format`
- `User-Agent`

Механизм детекции (подтверждено разработчиком ExploitPreventer в issue #65: https://github.com/NikOverflow/ExploitPreventer/issues/65 и в релизе `OpSec-Enhanced` V1.5.0: https://github.com/SU4G3/OpSec-Enhanced/releases/):

1. Клиент подключается к серверу через ViaFabricPlus, выдавая себя на уровне игрового протокола за другую версию (например, 1.20.4 или 1.21.4).
2. Сервер отправляет запрос на скачивание ресурспака с собственного HTTP-эндпоинта (можно с уникальным токеном в пути URL для привязки к игроку).
3. Клиент шлёт HTTP GET с заголовками `X-Minecraft-Version`, `X-Minecraft-Version-ID` и `X-Minecraft-Pack-Format`, которые содержат реальную версию игры, а не эмулируемую ViaFabricPlus.
4. Несовпадение версии в игровом хендшейке и версии в HTTP-заголовках однозначно выявляет протокольный транслятор. По словам NikOverflow в issue #65, именно так `mcpvp.club` детектировал ViaFabricPlus даже при установленном ExploitPreventer.

Дополнительные побочные эффекты этого же HTTP-запроса:
- Если игрок использует игровой прокси, не перехватывающий `java.net.HttpURLConnection` (либо наоборот), HTTP-запрос приходит с реального IP-адреса игрока.
- Если сервер фиксирует отсутствие стандартных `X-Minecraft-*` заголовков или их подмену (как делает модуль `Scrub Pack Download Headers` в OpSec-Enhanced V1.5.0), сам факт их отсутствия у клиента 1.20.3+ является прямым сигналом модификации HTTP-стека.

### 1.3. Zero-click загрузка скинов и плащей по произвольным URL

В октябре 2026 года в трекере `SU4G3/OpSec-Enhanced` были подробно задокументированы три триггера одной и той же архитектурной дыры в клиенте Minecraft (issues #12, #13, #14: https://github.com/SU4G3/OpSec-Enhanced/issues/12, https://github.com/SU4G3/OpSec-Enhanced/issues/13, https://github.com/SU4G3/OpSec-Enhanced/issues/14):

Цепочка вызовов в клиенте:
1. Сервер передаёт `GameProfile` со встроенным свойством `textures`, содержащим произвольный URL.
2. `SkinManager` распаковывает текстуру через `services.sessionService().unpackTextures(property)`. Если подпись Yggdrasil отсутствует или невалидна (`SignatureState.INVALID`), клиент только пишет предупреждение в лог (`LOGGER.warn`) и продолжает выполнение. Флаг `PlayerSkin.secure()` выставляется в `false` уже после того, как скачивание запущено.
3. `SkinTextureDownloader.downloadSkin` открывает обычный `HttpURLConnection` GET к указанному URL без проверки, что хост принадлежит `textures.minecraft.net`.

Три поверхности запуска без единого клика со стороны игрока:
- `ClientboundPlayerInfoUpdatePacket` (запись в таб-листе или модель игрока).
- `SkullBlockEntity` / `SkullBlockRenderer` -> `PlayerSkinRenderCache` -> `ResolvableProfile.Static` (блок головы в радиусе прогрузки, или предмет головы в инвентаре/руке). Не требует даже видимости в таб-листе.
- Сущность `Mannequin` в MC 26.x (`DATA_PROFILE` -> `ClientMannequin.onSyncedDataUpdated` -> `PlayerSkinRenderCache.lookup`). Обычный серверный NPC, срабатывающий автоматически при попадании в область трекинга.

Оценка для античита: технически это канал получения прямого HTTP-запроса (IP, User-Agent, TLS-отпечаток JVM) даже от игроков, отказавшихся от серверного ресурспака. При этом в контексте приватности и репутации это классический zero-click IP-граббер; включать его в продакшен-античит крайне не рекомендуется. Защита в `OpSec-Enhanced` V1.8.0 (`SkinTextureDownloaderMixin.java`, код прочитан) блокирует любые некэшированные загрузки скинов не с доверенного CDN Mojang.

### 1.4. Активный пробинг входящих мод-каналов (`CustomPayload`)

Классический пассивный анализ смотрит только на пакет `minecraft:register`, который клиент сам присылает серверу. Моды-спуферы (Meteor Server Spoof, старый OpSec) просто вырезают модовые каналы из `minecraft:register` и подменяют `minecraft:brand` на `vanilla`.

Вектор обхода такого спуфинга (обнаружен @Olafcio1, патч в `aurickk/OpSec` V1.1.7: https://github.com/aurickk/OpSec/releases/tag/V1.1.7; также используется в AAE-плагине CapPreventer: https://modrinth.com/plugin/cappreventer):

1. Клиент заходит с брендом `vanilla` и пустым списком каналов.
2. Сервер проактивно отправляет клиенту входящий пакет `ClientboundCustomPayloadPacket` с идентификатором канала Fabric API или конкретного целевого мода (в фазе Configuration или Play) и заведомо некорректной или тестовой полезной нагрузкой.
3. Поведение настоящего ванильного клиента: неизвестный канал декодируется как `DiscardedPayload` и молча игнорируется, соединение продолжается.
4. Поведение клиента с установленным Fabric API / целевым модом (без патча входящей диспетчеризации): зарегистрированный клиентский кодек пытается декодировать пакет или `AbstractChanneledNetworkAddon` передаёт `DiscardedPayload` в обработчик мода, что вызывает `DecoderException` или `ClassCastException` ("server sent an invalid packet") и разрыв соединения, либо осмысленный ответный пакет от мода.

Как закрыто в OpSec V1.1.7+ (код прочитан в `AbstractChanneledNetworkAddonMixin.java`): миксин перехватывает `handle(CustomPacketPayload)` на клиентских аддонах (`ClientConfigurationNetworkAddon`, `ClientPlayNetworkAddon`) и возвращает `false` для каналов не из белого списка, имитируя ванильное игнорирование. В `CapPreventer` этот принцип выделен в отдельную опцию `brand-spoof-kicker`.

### 1.5. Перечисление встроенных паков (`SelectKnownPacks`, 1.20.5+)

Начиная с 1.20.5, в фазе Configuration сервер отправляет `ClientboundSelectKnownPacks` со списком известных ему дата/ресурспаков `(namespace, id, version)`, а клиент в `ServerboundSelectKnownPacks` подтверждает те из них, которые у него есть локально (чтобы не пересылать их по сети).

Механизм утечки (код прочитан в `OpSec` `KnownPacksManagerMixin.java` и `SU4G3/OpSec-Enhanced` issue #8: https://github.com/SU4G3/OpSec-Enhanced/issues/8):

- На чистой ванили клиент знает только паки с пространством имён `minecraft`.
- Fabric Loader (`net.fabricmc.fabric.impl.resource.pack.ModPackResourcesUtil`) регистрирует встроенные паки модов под пространством имён `fabric`.
- NeoForge (`ResourcePackLoader`, подтверждено в OpSec-Enhanced #8) регистрирует по-модовые `KnownPack` под пространством имён `neoforge`.
- Сервер может включить в `ClientboundSelectKnownPacks` словарь кандидатов `(fabric, <modid>, <version>)` или `(neoforge, <modid>, <version>)` для интересующих модов. Клиент вернёт пересечение со своими установленными модами.
- Ограничение: сервер должен знать точную тройку `(namespace, id, version)`, что требует актуальной базы версий модов (либо перебора популярных сборок). Защитные моды (OpSec, OpSec-Enhanced V1.7.0+) фильтруют возвращаемый список в `KnownPacksManager.trySelectingPacks`, оставляя только `minecraft` и белый список.

### 1.6. Утечка хендшейка NeoForge (`ModdedNetworkQueryPayload`)

В релизе `OpSec-Enhanced` V1.7.0-pilot (https://github.com/SU4G3/OpSec-Enhanced/releases/) описана отдельная утечка на стороне NeoForge: собственный пакет конфигурационной фазы `ModdedNetworkQueryPayload` передаёт серверу полный список установленных модов и каналов NeoForge, полностью обходя стандартную подмену `minecraft:brand` и `minecraft:register`. Если серверная часть античита (или прокси) поддерживает NeoForge-хендшейк, этот канал даёт прямой перечень модов у незащищённых NeoForge-клиентов.

### 1.7. Протокольные куки (`StoreCookie` / `CookieRequest`, 1.20.5+)

В 1.20.5 Mojang добавила пакеты `ClientboundStoreCookiePacket` (до 5 КБ на ключ) и `ClientboundCookieRequestPacket` / `ServerboundCookieResponsePacket`. Куки хранятся в памяти клиента в рамках сессии и переживают переключение между серверами по пакету `Transfer`.

Хотя при полном выходе на экран списка серверов куки очищаются, они позволяют незаметно переносить идентификаторы между узлами сети серверов. Примечательно, что `OpSec-Enhanced` V1.5.0 включил блокировку кук (`Block Cookies`) по умолчанию. Для античита отказ клиента возвращать только что записанную сервером куку в рамках одной сессии или после `Transfer` является чистым, 100% детерминированным индикатором модификации сетевого стека клиента.

### 1.8. Детекция отсутствия Chat Session Key

Начиная с 1.19.3, ванильный клиент в онлайн-режиме запрашивает пару ключей подписи чата и отправляет `ServerboundChatSessionUpdatePacket` после входа. В ченджлоге `OpSec` V1.1.6 (https://github.com/aurickk/OpSec/releases/) и `OpSec-Enhanced` V1.7.0-pilot прямо зафиксировано, что серверы проверяют отсутствие этого пакета: пропуск отправки `ChatSessionUpdate` (характерный для модов вроде No Chat Reports, No Prying Eyes и некоторых сборок чит-клиентов, включая Wurst) стал самостоятельным вектором детекции. Более того, в `OpSec` V1.1.5 упоминается старая проблема "on-demand chat signing", когда сервер мог принудить клиента переподписать предыдущее неподписанное сообщение.

### 1.9. Граф зависимостей модов и отравление через `deprecated.json`

Два тонких способа ловить именно фильтры переводов (ExploitPreventer, OpSec):

1. Несоответствие графа зависимостей (подтверждено в `OpSec` V1.1.5: https://github.com/aurickk/OpSec/releases/): если сервер видит, что клиент разрешает ключи перевода (или открывает каналы) мода A, у которого есть жёсткая зависимость от библиотеки B (например, `malilib`, `cloth-config`, подмодули `fabric-api`), но ключи самой библиотеки B не разрешаются, это доказывает работу выборочного фильтра/вайтлиста. В ответ OpSec пришлось динамически связывать жёсткие зависимости и вложенные jar-файлы.
2. Отравление ключей через `deprecated.json` (`net.minecraft.locale.DeprecatedTranslationsInfo`, 1.21.2+): код `DeprecatedTranslationsInfoMixin` прочитан и в ExploitPreventer, и в OpSec. Этот механизм позволяет ресурспаку переименовывать (`renamed`) или удалять (`removed`) ключи перевода при загрузке `ClientLanguage`. Если фильтр переводов формирует белый список ванильных ключей до применения `DeprecatedTranslationsInfo` (или не отслеживает переименования из серверного ресурспака), возникает рассинхрон между реальной таблицей `ClientLanguage.storage` и фильтром, который сервер может детектировать пробой.

### 1.10. Энтропия `ClientInformation` и кросс-проверка локали

Пакет `ServerboundClientInformationPacket` передаёт 7–8 параметров: язык (`en_us`, `ru_ru` и т.д.), дальность прорисовки, режим чата, цвета чата, битовую маску отображаемых слоёв скина, главную руку, фильтрацию текста, видимость в списке, статус частиц.

- Сочетание этих полей формирует устойчивый профиль игрока (полезно как дополнительный слабый фактор связки аккаунтов).
- Кросс-проверка (подтверждено в `SU4G3/OpSec-Enhanced` issue #7: https://github.com/SU4G3/OpSec-Enhanced/issues/7 и релизе V1.9.1): если игрок использует `Client Information Normalizer`, который подменяет локаль в пакете на `en_us`, но при этом сервер шлёт в табличке/наковальне обычный ванильный ключ (например, `gui.cancel` или `container.chest`), реальный клиент отвечает переводом на своём настоящем языке (например, `Отмена`), выдавая подмену пакета.

### 1.11. Пробинг HTTP-редиректов для детекции локальных URL-блокеров

В релизах `OpSec` V1.1.4 и V1.1.5 (https://github.com/aurickk/OpSec/releases/) и в прочитанном коде `ExploitPreventer` (`HttpUtilMixin.java`) видна гонка вооружений вокруг обработки HTTP-редиректов при загрузке ресурспака:

- Ванильный `HttpURLConnection` автоматически следует редиректам (включая специфические коды 301/302/303/305/307) до системного лимита `http.maxRedirects` (по умолчанию 20).
- Защитные моды отключают автоматический переход (`setInstanceFollowRedirects(false)`) и реализуют цикл вручную, чтобы проверять каждый `Location` на локальные адреса (`127.0.0.1`, `::1`, RFC1918).
- Малейшие отличия в обработке `305 Use Proxy`, относительных `Location`, смены схемы `http -> https`, заголовка `Host` или поведения на границе `maxRedirects` (см. также PR #16 в OpSec-Enhanced: `Fix unchecked resource-pack connection at redirect limit`) позволяют серверу по числу HTTP-запросов, таймауту или итоговому статусу пака отличить модифицированный `HttpUtil` от ванильного.

### 1.12. Пакет `minecraft:mod_list` в 26.4 Snapshot 1

В `26.4 Snapshot 1` (вышел 22.09.2026; разбор: https://tis.codes/snapshots/26-4-snapshot-1) Mojang добавила в протокол пакет `mod_list`: отображение до 8192 идентификаторов модов в карты до 32 строковых свойств (до 128 символов). Формат свободный, криптографической верификации нет. В `ExploitPreventer` #86 (https://github.com/NikOverflow/ExploitPreventer/issues/86) подтверждено, что ни Fabric, ни NeoForge не заполняют этот пакет. Для античита пакет полезен лишь как пассивный лог на случай сторонних загрузчиков или отладочных сборок, но не как надёжный детектор.

---

## Раздел II. Математические и пакетные отпечатки (уровень ядра античита)

Если клиент полностью обходит lang-систему (как Wurst 7.41.1+) и скрывает каналы, единственными надёжными сигналами остаются несоответствия в симуляции физики, математики и структуре трафика.

### 2.1. Таблицы тригонометрии (`Mth.sin` / `OptiFine FastMath`)

Ванильный Minecraft использует предвычисленную таблицу синусов размером 65536 элементов (`Mth.SIN`). OptiFine с включённым FastMath (и некоторые моды оптимизации вроде RivenMath) использует таблицу на 4096 элементов или иную аппроксимацию. Это даёт сдвиг горизонтального вектора движения порядка \(10^{-4}\) блока за тик.

В коде GrimAC (`OptifineFastMath.java`, прочитан: https://github.com/GrimAnticheat/Grim/blob/2.0/common/src/main/java/ac/grim/grimac/utils/math/OptifineFastMath.java) и плагина `AntiFastMath` (https://www.spigotmc.org/resources/antifastmath.91568/) показано, что при точной серверной симуляции движения (prediction engine) клиент с FastMath надёжно вычисляется за ~0.8 секунды бега с поворотами. Для античита это готовый математический детектор не-ванильной тригонометрии (OptiFine и форки).

### 2.2. `ServerboundClientTickEndPacket` (1.21.2+) и порядок пакетов в тике

Начиная с 1.21.2, клиент отправляет пакет `ServerboundClientTickEndPacket` в самом конце каждого клиентского тика. Это радикально упростило пакетный фингерпринтинг:

- Античит видит точную группировку пакетов внутри одного тика: в каком порядке приходят `PlayerInput`, `MovePlayer`, `Swing`, `Interact`, `UseItem`, `ContainerClick` относительно `ClientTickEnd`.
- У ванильного клиента порядок жёстко детерминирован методом `Minecraft.tick()`. Кастомные клиенты, чит-модули (например, AutoTotem, KillAura, Scaffold, отправляющие пакеты из неправильного хука рендера или до/после `tick()`) и протокольные трансляторы нарушают эту последовательность.
- Эмуляция `ClientTickEnd` со стороны ViaBackwards/ViaVersion оставляет характерные следы (см. коммит GrimAC `f5bbe9c`: https://github.com/GrimAnticheat/Grim/commit/f5bbe9cf55a631f40b3d28d722d0f82b514e3403).

### 2.3. Анализ вращения (GCD, чувствительность мыши, квантование)

В ванильном клиенте дельта поворота головы вычисляется по формуле с шагом квантования \(f = (0.6 \cdot s + 0.2)^3 \cdot 8 \cdot 0.15\), где \(s\) это настройка чувствительности мыши. Поиск наибольшего общего делителя (GCD) по последовательным значениям `deltaPitch` позволяет восстановить точную чувствительность мыши клиента. Не-ванильные повороты (AimAssist, KillAura, неправильные сглаживатели, часть макросов и чит-клиентов) либо не попадают в сетку GCD, либо дают физически невозможные значения чувствительности, либо нарушают соответствие между `deltaYaw` и `deltaPitch`.

---

## Раздел III. Уровень JVM / JDK и сетевого стека (новые направления поиска)

Поскольку клиент Minecraft Java Edition работает на JVM поверх TCP/IP, отличия среды исполнения просачиваются в сетевой трафик даже тогда, когда все игровые пакеты идеально замаскированы под ваниль.

### 3.1. TLS-отпечаток `HttpURLConnection` (JA3 / JA4) и порядок HTTP-заголовков

Официальный лаунчер Minecraft поставляет фиксированную сборку Microsoft OpenJDK (для 1.20.5–26.x это конкретные минорные релизы Java 21 / Java 25). Игроки с кастомными лаунчерами (Prism, MultiMC, TLauncher, сторонние чит-лоадеры) часто запускают игру на сторонних JVM: Adoptium Temurin, Azul Zulu, GraalVM, Oracle JDK или сборках с изменённым списком криптопровайдеров.

Что можно исследовать на своём HTTP-сервере ресурспаков (направление R&D):
- Снимать TLS ClientHello (JA3 / JA4: порядок шифронаборов, расширений TLS, эллиптических кривых, ALPN). Разные мажорные/минорные версии JDK и сторонние TLS-провайдеры (например, BouncyCastle, Conscrypt или модифицированные сетевые моды) дают разные отпечатки.
- Фиксировать порядок и регистр HTTP/1.1 заголовков (`Accept`, `User-Agent`, `Host`, `Connection`, `Cache-Control`, `Pragma`). Стандартный `sun.net.www.protocol.http.HttpURLConnection` имеет строго фиксированный порядок; любая замена HTTP-клиента (OkHttp, Apache HttpClient, Java `java.net.http.HttpClient`, Netty HTTP) выдаёт себя мгновенно.
- Важно: сам по себе нестандартный JDK не означает чит (многие легитимные игроки используют Prism Launcher с Temurin/GraalVM), но это мощный сигнал для профилирования и выявления несоответствий (например, клиент заявляет бренд Lunar/Badlion, которые идут со встроенной JRE, а TLS-отпечаток от другой JVM).

### 3.2. Телеметрия пауз сборщика мусора (GC) и `nanoTime` jitter

Игровой цикл клиента тикает каждые 50 мс (20 TPS). Если на сервере писать высокоточные временные метки прихода `ClientTickEnd` и ответов на серию `ClientboundPingPacket` (транзакции) с микросекундной точностью:

- Характерные "зубцы" задержки (stop-the-world паузы на 15–120 мс с регулярным периодом) отражают тип сборщика мусора (G1GC по умолчанию в официальном лаунчере против ZGC / Shenandoah / ParallelGC) и объём выделенной кучи.
- Известная особенность Windows vs Linux: разрешение таймера `Thread.sleep` / `LockSupport.parkNanos` и джиттер планировщика ОС дают разную картину микро-интервалов между тиками.
- Направление R&D: использовать статистику интервалов (не отдельные выбросы, чтобы не путать с лагами сети) для выявления ботов (headless-клиентов на Node.js/Rust/Python вроде Mineflayer или Azalea, у которых совершенно иной профиль таймингов тика и нет пауз JVM GC) и несоответствий заявленной платформы.

### 3.3. Транспортный слой TCP/IP (JA4T / p0f)

На уровне ядра ОС (через eBPF / libpcap / XDP на фронтенде сервера или прокси) каждый входящий TCP SYN-пакет несёт пассивный отпечаток ОС:

- Initial TTL (128 у Windows, 64 у Linux/macOS), Window Size, MSS, порядок TCP-опций (Window Scale, SACK, Timestamps, NOP).
- Это позволяет без единого игрового пакета отделить Windows-клиенты от Linux/macOS и, главное, выявлять аномалии: например, headless-ботов на Linux-VPS, выдающих себя за обычных игроков, или несовпадение TCP-отпечатка игрового соединения с TCP-отпечатком HTTP-соединения к серверу ресурспаков (признак проксирования только одного из каналов).

### 3.4. Микрорасхождения `Math` vs `StrictMath` и архитектуры CPU (x86_64 vs ARM64)

В Java методы `java.lang.Math` (в отличие от `StrictMath`) используют платформозависимые JIT-интринсики процессора (SSE/AVX на x86_64 против NEON на ARM64/Apple Silicon), допускающие отклонение в 1 ULP для трансцендентных функций (`atan2`, `hypot`, `pow`, `sqrt` в редких граничных случаях). В Minecraft основная физика опирается на таблицу `Mth.SIN` и `float`, но часть расчётов (например, `Mth.atan2`, нормализация векторов, коллизии сущностей на больших координатах) задействует `Math`. Направление R&D: проверить, дают ли кастомные JVM или моды с подменой `Math` на `FastMath` воспроизводимые отличия в пограничных тиках движения.

---

## Раздел IV. Перспективные поверхности для собственного R&D в Minecraft 1.21.6–26.4

Ниже приведены конкретные области современного клиента, где за 2025–2026 годы появилось много нового кода Mojang и где стоит искать новые детекты (или баги), не переходя в эксплуатацию RCE/крашей.

### 4.1. Диалоги (`ShowDialog` / `CustomClickAction`, 1.21.6–26.4)

В 1.21.6 Mojang ввела полноценную систему серверных UI-диалогов (`ClientboundShowDialogPacket`, `ServerboundCustomClickActionPacket`). В релизе `OpSec-Enhanced` V1.7.0 уже отмечено, что `DialogScreen` исполняет `RunCommand` по отдельной ветке кода, отличной от чата/книг/табличек.

Что стоит проверить в декомпилированном коде `DialogScreen` и `DialogBody`/`InputControl` на 26.4:
- Как обрабатываются текстовые поля ввода (`minecraft:text` input) и их начальные значения (`initial`): принимает ли поле `Component` или только сырую строку, и резолвятся ли компоненты в метках/шаблонах команд при отправке `CustomClickAction`.
- Как реагируют клиенты на нестандартные или невалидные структуры диалогов (например, различия между ванилью 26.4 и клиентами за ViaVersion/ViaFabricPlus).

### 4.2. Время загрузки ресурспаков, `pack_format`, `overlays` и шейдеры

1. Временной сайд-канал загрузки ресурспака: сервер знает точное время между приходом статуса `DOWNLOADED` и `SUCCESSFULLY_LOADED`. Полная перезагрузка ресурсов на ванили, Sodium, Iris (перекомпиляция шейдеров) и VulkanMod занимает разное время и даёт характерную реакцию на размер атласа или наличие кастомных core-шейдеров.
2. Поверхность `min_format` / `max_format` и `overlays` (1.21.9–26.x): как показывает существование мода `packmetafix` (https://github.com/needitem/packmetafix), клиенты за ViaFabricPlus иначе валидируют метаданные формата ресурспака. Сервер может отдавать тестовый оверлей/формат и по статусу `DISCARDED` / `INVALID_URL` / `FAILED_RELOAD` отличать реальную версию парсера паков.
3. `assets/<mod>/shaders/`: в `OpSec` V1.1.6 упоминается, что серверный ресурспак может подменять шейдеры в пространстве имён конкретного мода. С точки зрения античита это стоит изучать лишь как индикатор ошибки загрузки ресурспака (`FAILED_RELOAD`) при наличии целевого мода (если шейдер мода компилируется только при установленном моде), не прибегая к намеренным крашам GPU.

### 4.3. Неинтерактивные компоненты и новые пакеты 1.21–26.4

- `ServerLinks` и `CustomReportDetails` (1.21+): проверить, есть ли расхождения в обработке граничных значений у старых/проксированных клиентов и защитных модов.
- `Intention` / `allowed-connection-ids` (26.4 Snapshot 1, `id@host` -> `host?_id=id`): поведение строки адреса сервера в Handshake у разных клиентов и лаунчеров.
- Кэши и порядок пакетов в фазе Configuration: сравнить точную последовательность `ClientInformation`, `Brand`, `Register`, `KnownPacks`, `FinishConfiguration` у чистой ванили, Fabric, NeoForge, Lunar, Feather, Badlion, LabyMod и популярных чит-клиентов. Часто даже при идеальном спуфе самого текста `minecraft:brand` порядок отправки пакетов или задержка между `Brand` и `ClientInformation` выдаёт не-ванильный клиент.

### 4.4. Методология: как искать новые векторы самостоятельно

Чтобы находить рабочие сигналы раньше, чем они попадут в публичные патчи вроде ExploitPreventer и OpSec, эффективнее всего идти напрямую от исходников клиента (Mojang публикует официальные маппинги, а с 26.x сборки идут без обфускации):

1. Карта всех точек "Сервер -> Клиент -> Эхо назад на сервер": искать в декомпилированном клиенте все вызовы `Connection.send(...)` / `ClientPacketListener.send(...)`, которые триггерятся из обработчиков входящих пакетов (`ClientCommonPacketListenerImpl`, `ClientConfigurationPacketListenerImpl`, `ClientPacketListener`). Любой пакет, который клиент шлёт в ответ на данные сервера без участия игрока, является потенциальным оракулом.
2. Карта всех точек вызова `Language.getInstance()`, `TranslatableContents.decompose()`, `KeybindContents.getNestedComponent()`: проверять каждый новый экран (`Screen`) и каждый новый пакет в каждом снапшоте 26.x на предмет преобразования `Component -> String` с последующей отправкой на сервер.
3. Карта всех исходящих сетевых вызовов (`HttpURLConnection`, `HttpClient`, `URI.toURL()`, `InetAddress`): проверять, какие серверные данные попадают в URL, заголовки или кэш на диске (`DownloadQueue`, `SkinTextureDownloader`, `HttpUtil`).
4. Тестовый стенд с полным дампом трафика: поднимать локальный Paper/Fabric 26.4 с пакетным сниффером (PacketEvents / Wireshark / собственный HTTP-сервер с логированием JA3 и всех заголовков) и прогонять эталонную матрицу клиентов (ваниль, Fabric+API, Meteor, Wurst, LiquidBounce, ViaFabricPlus, ExploitPreventer, OpSec-Enhanced). Любая разница в порядке пакетов, таймингах, заголовках или ответах на граничные значения фиксируется как кандидат в правило.
5. Границы безопасности и этики: не использовать техники, которые крашат клиент, эксплуатируют уязвимости парсеров (вроде FreeType/Minecraft2Shell), сканируют локальные порты пользователя или собирают IP-адреса через zero-click утечки (`Skull`/`Mannequin`). Оптимальная модель античита это взвешенный скоринг из нескольких независимых протокольных и поведенческих сигналов (например, `ClientTickEnd` + `FastMath` + `KnownPacks` + `ChunkBatch` + `Brand/Channel` кросс-проверки), а не одна "серебряная пуля", которую завтра закроют патчем в OpSec.

---

## Прямые ссылки

Исследования, релизы и баг-трекеры (2025–2026):
- https://github.com/SU4G3/OpSec-Enhanced
- https://github.com/SU4G3/OpSec-Enhanced/releases/
- https://github.com/SU4G3/OpSec-Enhanced/issues/7
- https://github.com/SU4G3/OpSec-Enhanced/issues/8
- https://github.com/SU4G3/OpSec-Enhanced/issues/12
- https://github.com/SU4G3/OpSec-Enhanced/issues/13
- https://github.com/SU4G3/OpSec-Enhanced/issues/14
- https://github.com/aurickk/OpSec/releases
- https://github.com/aurickk/OpSec/releases/tag/V1.1.7
- https://github.com/aurickk/OpSec/issues/25
- https://github.com/NikOverflow/ExploitPreventer/issues/63
- https://github.com/NikOverflow/ExploitPreventer/issues/65
- https://github.com/NikOverflow/ExploitPreventer/issues/76
- https://github.com/NikOverflow/ExploitPreventer/issues/86
- https://tis.codes/snapshots/26-4-snapshot-1

Прочитанные исходники (raw GitHub):
- https://raw.githubusercontent.com/SU4G3/OpSec-Enhanced/main/src/client/java/aurick/opsec/mod/mixin/client/ChunkBatchSizeCalculatorMixin.java
- https://raw.githubusercontent.com/SU4G3/OpSec-Enhanced/main/src/client/java/aurick/opsec/mod/mixin/client/ClientCommonPacketListenerImplMixin.java
- https://raw.githubusercontent.com/SU4G3/OpSec-Enhanced/main/src/client/java/aurick/opsec/mod/mixin/client/SkinTextureDownloaderMixin.java
- https://raw.githubusercontent.com/aurickk/OpSec/main/src/client/java/aurick/opsec/mod/mixin/client/KnownPacksManagerMixin.java
- https://raw.githubusercontent.com/aurickk/OpSec/main/src/client/java/aurick/opsec/mod/mixin/client/AbstractChanneledNetworkAddonMixin.java
- https://raw.githubusercontent.com/aurickk/OpSec/main/src/client/java/aurick/opsec/mod/mixin/client/DeprecatedTranslationsInfoMixin.java
- https://raw.githubusercontent.com/NikOverflow/ExploitPreventer/master/api/src/main/java/com/nikoverflow/exploitpreventer/module/Modules.java
- https://raw.githubusercontent.com/NikOverflow/ExploitPreventer/master/src/main/java/com/nikoverflow/exploitpreventer/injection/mixin/vanilla/DeprecatedTranslationsInfoMixin.java
- https://github.com/GrimAnticheat/Grim/blob/2.0/common/src/main/java/ac/grim/grimac/utils/math/OptifineFastMath.java
- https://github.com/GrimAnticheat/Grim/commit/f5bbe9cf55a631f40b3d28d722d0f82b514e3403

Плагины, инструменты и смежные проекты:
- https://modrinth.com/plugin/cappreventer
- https://github.com/GigaZelensky/AntiSpoof
- https://github.com/GQS5/VAntiCheat
- https://www.spigotmc.org/resources/antifastmath.91568/
- https://github.com/needitem/packmetafix
- https://github.com/tahad4492-svg/Astral-AntiCheat
- https://antonio32a.com/blog/custom-capes-in-minecraft-using-cache-poisoning/
