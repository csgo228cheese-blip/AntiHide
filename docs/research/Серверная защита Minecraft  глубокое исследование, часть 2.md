# Глубокое исследование серверной защиты Minecraft, часть 2

Дата: 25.12.2026. Целевая платформа: собственный ванильный сервер на Paper, версия клиента игроков 26.x (протокол 1.21.11+), вспомогательные моды Simple Voice Chat и EmoteCraft.

Отчёт продолжает предыдущий разбор («Углублённый анализ векторов идентификации клиентов Minecraft», 25.12.2026). Здесь нет повторов: таблицки MC-265322, TrackPack-базовая схема, ChunkBatch, KnownPacks, куки, FastMath, ClientTickEnd, TLS/JA4-теория и методология поиска векторов уже разобраны там. Эта часть закрывает то, что прошлый отчёт не трогал или трогал обзорно: полный разбор исходников Simple Voice Chat и EmoteCraft/PlayerAnimationLib, карту «что клиент получает и исполняет от сервера», свежие эксплойты ноября–декабря 2026 и конкретику JDK 25.

Уровень достоверности помечен в каждом разделе: «код прочитан» (проверено в склонированных исходниках, ссылки на файлы ниже), «подтверждено трекером/CVE» и «направление R&D».

---

## 1. Simple Voice Chat: разбор сетевого стека по исходникам

Исследована ветка 26.4 репозитория [henkelmax/simple-voice-chat](https://github.com/henkelmax/simple-voice-chat) (лицензия All Rights Reserved, но исходники публичны). Мод стоит на вашем сервере JustChill, поэтому всё ниже применимо напрямую. Код прочитан.

### 1.1. Архитектура: два независимых канала

SVC использует два транспорта, и это принципиально для античита:

1. **TCP, игровое соединение.** Plugin-каналы `voicechat:request_secret` (C2S), `voicechat:secret` (S2C), `voicechat:client_state` (C2S), плюс пакеты групп (`voicechat:create_group`, `join_group`, `leave_group`, `add_category` и т.д., направление каждого жёстко задано в `NetManager.init()` — [common/.../net/NetManager.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/NetManager.java)).
2. **UDP, отдельный сокет.** Клиент сам открывает UDP-сокет и шлёт пакеты напрямую на `voiceHost:port` (по умолчанию 24454), вообще в обход игрового TCP-соединения, Velocity/Bungee и любых TCP-прокси ([common-client/.../voice/client/ClientVoicechatConnection.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common-client/src/main/java/de/maxhenkel/voicechat/voice/client/ClientVoicechatConnection.java)).

Формат UDP-пакета (код прочитан, [common/.../voice/common/NetworkMessage.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/common/NetworkMessage.java)): магический байт `0xFF`, затем UUID `connectionId`, затем AES-128-GCM зашифрованный блок, ключ к которому сервер выдал клиенту в `voicechat:secret`. Реестр типов пакетов: MicPacket `0x1`, PlayerSound `0x2`, GroupSound `0x3`, LocationSound `0x4`, Authenticate `0x5`, AuthenticateAck `0x6`, Ping `0x7`, KeepAlive `0x8`, ConnectionCheck `0x9`, ConnectionCheckAck `0xA`.

### 1.2. Поток установления соединения

Код прочитан в `ServerVoiceEvents.java` и `ClientManager.java`:

1. При входе в мир клиент сам отправляет `voicechat:request_secret` с полем `int compatibilityVersion` — точной версией сетевого протокола мода ([common/.../net/RequestSecretPacket.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/RequestSecretPacket.java)). Это уже готовый пассивный отпечаток: канал + int версии, без единого проб-пакета с вашей стороны.
2. Сервер генерирует 16-байтовый AES-ключ (`Secret.generateNewRandomSecret()`), сохраняет пару `connectionId → секрет` и отвечает `voicechat:secret`: секрет, connectionId, порт UDP, playerUUID, кодек, MTU, дистанция, keepalive-интервал, флаг групп, `voiceHost` (строка до 32767 символов) и `allowRecording` ([common/.../net/SecretPacket.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/SecretPacket.java)).
3. Клиент резолвит `voiceHost` через DNS и шлёт UDP `AuthenticatePacket` (пустой), сервер отвечает `AuthenticateAck`. Затем `ConnectionCheckPacket` с 16-байтовым nonce, сервер эхом возвращает его в `ConnectionCheckAck`.
4. Дальше всю сессию идут `KeepAlivePacket` и `MicPacket` (Opus-фрейм до `MAX_OPUS_PAYLOAD_SIZE`, 8-байтовый `sequenceNumber` и флаг шёпота) — код прочитан в [common/.../voice/common/MicPacket.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/common/MicPacket.java).

Отдельная деталь: при смене порта сервером клиент повторно шлёт `request_secret` — событие, которое можно логировать как поведение.

### 1.3. Векторы для вашего Exploit-плагина

**1.3.1. Пассивный детект и версионный фингерпринт.** Регистрация канала `voicechat:request_secret` плюс int `compatibilityVersion` дают детект SVC и его точную версию без активных проб. Дополнительно `LegacyCompatibility.registerChannels()` регистрирует старые имена каналов для клиентов прошлых эпох — их наличие в `minecraft:register` отличает устаревшие сборки. Спуферы бренда, вырезающие каналы, здесь бессильны: клиент без мода никогда не пришлёт сам `request_secret`, а клиент с модом делает это автоматически при каждом входе в мир.

**1.3.2. Расхождение IP между TCP и UDP — самый сильный вектор.** Направление R&D, но с архитектурной гарантией. Игровое TCP-соединение игрока может идти через Velocity, VPN или SOCKS-прокси, но голосовой UDP-сокет клиента подключается к `voiceHost` напрямую. Если игрок сидит за прокси, покрывающим только TCP, голосовой сервер видит его реальный IP. Практические применения на своём сервере:

- кросс-проверка source IP TCP-соединения (из Paper) и source IP UDP `AuthenticatePacket` (из вашего плагина/сниффера на голосовом порту) — детект прокси и несоответствия;
- корреляция нескольких аккаунтов, заходящих с одного публичного IP на голосовом порту при разных TCP-адресах — детект альтов, обходящих бан по IP;
- NAT-фингерпринт: несколько игроков из одной домашней сети делят один UDP source IP, при этом голосовые пакеты приходят с разными `connectionId`.

Важная оговорка: это IP-данные игроков, собираемые на собственном сервере в целях античита. Для приватного сервера с малым онлайном это приемлемо, но выносить такое в публичный античит без согласия — плохая практика.

**1.3.3. Незащищённый UDP-пинг и отражение.** Код прочитан в [common/.../debug/PingHandler.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/debug/PingHandler.java): пакеты с зарезервированным UUID `58bc9ae9-c7a8-45e4-a11c-efbb67199425` обрабатываются **до** проверки секрета и эхом возвращаются отправителю (24 байта). Гейт — серверный конфиг `allowPings`. Амплитуда мала (1:1), но этот неавторизованный путь стоит держать в уме: он позволяет стороннему UDP-сканеру стучаться в голосовой порт без игры. Для вас это же канал — способ измерять RTT до клиента по UDP отдельно от TCP.

**1.3.4. Микрофон как сигнал «человечности».** `MicPacket` непрерывно несёт Opus-аудио, номера последовательностей и флаг шёпота; `UpdateStatePacket` (`voicechat:client_state`) — булевы `muted`/`disabled` ([common/.../net/UpdateStatePacket.java](https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/UpdateStatePacket.java)). Практические сигналы: бот без SVC вообще не появится в голосовом протоколе; бот с подделкой SVC-каналов не сможет пройти AES-GCM аутентификацию UDP (секрет выдаёт сервер); головной клиент с реальным микрофоном даёт регулярность `sequenceNumber` и характерные паузы voice activity detection. Голосовая биометрия (склеивание альтов по голосу) технически возможна, но это чувствительные персональные данные — рекомендую только как опциональный, явно анонсированный модуль, либо не делать вовсе.

**1.3.5. Серверный API.** SVC-плагин для Paper предоставляет [API событий](https://github.com/henkelmax/simple-voice-chat/tree/26.4/common/src/main/java/de/maxhenkel/voicechat/plugins/impl/events): ваш Exploit-плагин может подписаться на `VoicechatServerStartedEvent`, события аутентификации, `MicrophoneEvent` (в т.ч. сырой PCM до кодирования) — т.е. половину модулей из пунктов выше можно писать как обычный Paper-плагин без сниффинга.

### 1.4. Свежая уязвимость: утечка памяти в прокси-интеграции (март 2026)

Подтверждено разбором Wouter Gritter ([gritter.nl](https://gritter.nl/posts/simple-voice-chat-oom-exploit/), issue #876, фикс коммитом 18bd87e):

- `VoiceProxySniffer` в Velocity/Bungee-интеграции обрабатывал оба канала (`request_secret` и `secret`) **без проверки направления**. `voicechat:secret` — сервер-клиентский пакет, но Velocity `PluginMessageEvent` не различает направление.
- Злоумышленный клиент регистрировал `voicechat:secret` как C2S-канал и слал пакеты с UUID из payload: `playerUUIDMap.put(packet.getPlayerUUID(), playerUUID)` навсегда сохранял записи, которые `onPlayerServerDisconnect` не мог удалить (он чистит только реальный UUID игрока).
- 400 пакетов/сек до лимитера Velocity → ~484 000 утёкших записей за 15 минут → OOM прокси за 4–7 часов на 256 МБ кучи.
- Фикс — параметр `fromServer` и проверка направления для каждого канала.

Урок для вашей архитектуры: **класс багов «direction-agnostic packet handling»**. Любой прокси-плагин, перехватывающий plugin-сообщения, обязан проверять направление — и ваш античит может сам активно пробовать слать S2C-каналы как C2S на подозреваемых клиентах. Заодно это готовый детект: клиент, который шлёт `voicechat:secret` в сторону сервера, — это не ванильный SVC-клиент, это эксплойт-мод.

Там же Gritter описал корневую причину исходных OOM их сети — [атаку декомпрессионной бомбой на Velocity](https://gritter.nl/posts/responding-to-a-live-decompression-attack-on-velocity-proxies/): если вы поднимете Velocity-прокси в связке с ядром-оркестратором, лимиты сжатия канала — первая вещь для настройки.

---

## 2. EmoteCraft и PlayerAnimationLib: разбор исходников

Исследованы репозитории [kosmx/emotes](https://github.com/kosmx/emotes) (EmoteCraft, ветка main, MC 26.4) и [PlayerAnimationLibrary/PlayerAnimationLibrary](https://github.com/PlayerAnimationLibrary/PlayerAnimationLibrary) (PAL — форк playerAnimator, где живёт бинарный парсер анимаций). Код прочитан.

### 2.1. Сетевой протокол EmoteCraft

Каналы (`CommonData.java`): `emotecraft:emote` (bidirectional, всё взаимодействие) и `emotecraft:stream` (обёртка для больших блобов; «серверы могут полностью игнорировать его в play-фазе» — и сервер EmoteCraft действительно кикает за stream-пакет с сообщением «This server does not support streaming!», код прочитан в `McServerEmotePlay.java`). Лимит пакета — 1 МБ (`MAX_PACKET_SIZE = 1048576`, комментарий автора: «могло быть больше, но paper-серверы сосут»).

Формат (`EmotePacket.java`): int версии протокола (текущая `networkingVersion = 8`), байт задачи (CONFIG `0x8`, STREAM `1`, STOP `10`, FILE `0x10`, REMOVE `2`), затем до 255 под-пакетов со своими ID/версией/размером. Под-пакеты:

- `DiscoveryPacket` — обмен картой «ID под-пакета → версия»;
- `NewAnimPacket` / `EmoteDataPacket` — сама анимация в новом/legacy бинарном формате PAL;
- `EmoteHeaderPacket` — имя и описание эмота;
- `EmoteIconPacket` — иконка: **PNG или JPEG XL**, декодируемые на принимающей стороне;
- `SongPacket` — звук: **Ogg Opus**;
- `PlayerDataPacket`, `StopPacket`, `RemoveEmotesPacket`.

### 2.2. Поведение клиента и что из этого извлекает античит

Код прочитан в `ClientNetwork.java` и `NetData`/`EmotePacket`:

1. **Фаза конфигурации.** Сервер шлёт CONFIG-пакет с DiscoveryPacket; клиент **обязан ответить** эхом своей карты версий под-пакетов. Это готовый пассивный фингерпринт: точные версии под-протоколов выдают сборку EmoteCraft + PAL у клиента. Vanilla на такой пакет не ответит ничего — детект «есть/нет» и «какая версия» в одном.
2. **Универсальные эмоты.** Задача FILE: сервер может **протолкнуть клиенту готовый эмот** (бинарная анимация + иконка PNG/JXL + опус-песня), клиент распарсит всё это и добавит в свой список. Это и вектор доставки, и поверхность парсинга (см. 2.3).
3. **Play-фаза.** Проигрывание эмота клиентом — это C2S-пакет с UUID эмота и текущим тиком анимации; остановка — StopPacket. Боты без EmoteCraft таких пакетов не шлют, а серверный EmoteCraft-мод ретранслирует эмоты между игроками. Слабый, но бесплатный поведенческий сигнал «живого человека с настроенной сборкой».
4. **Кейнбинды.** EmoteCraft регистрирует `key.emotecraft.fastchoose`, `key.emotecraft.stop` и категорию `key.category.emotecraft.keybinding` (код прочитан в `EmotecraftClientMod.java`) — мод детектится пробой перевода (sign-GUI probe, MC-265322), как Meteor/Wurst из прошлых отчётов, только ключами EmoteCraft.
5. **Paper-интеграция** работает даже против vanilla-клиентов: плагин инжектит netty-декодер прямо в конвейер соединения (`paper/.../fuckery/EmotePayloadHandler.java`), чтобы ловить payload-каналы в конфиг- и play-фазах — приём, который пригодится и вашему Exploit-плагину, если стандартные события Paper не видят нужный канал.

### 2.3. Поверхность парсинга — главная ценность для R&D

Всё, что сервер контролирует в FILE-пакете, клиент обязан распарсить:

- **Бинарная анимация** `LegacyAnimationBinary`/`AnimationBinary` из PAL: кейфреймы по костям, easing-типы, кастомные кости с pivot-векторами и **встроенными текстурами**. Парсер ограничивает суммарный бюджет текстур `MAX_TEXTURE_PIXELS = 2048×2048` на анимацию ([core/.../network/NetworkUtils.java](https://github.com/PlayerAnimationLibrary/PlayerAnimationLibrary/blob/main/core/src/main/java/com/zigythebird/playeranimcore/network/NetworkUtils.java)), но внутри бюджета нет ограничений на количество костей, глубину выражений или суммарный размер JSON-элементов.
- **Декодер изображений PNG и JPEG XL** на клиенте, запускаемый сетевыми данными. JXL — молодая редкая кодебаза в Java-мире; исторически именно такие парсеры (см. FreeType/Minecraft2Shell ниже) дают out-of-bounds записи.
- **Ogg Opus** (`OggOpusReader`) — свой парсер контейнера, не системный.
- **Выражения molang/mocha** (`org.redlance.mocha.parser`) — интерпретатор выражений; глубоко вложенное или экспоненциальное выражение — классический кандидат на CPU-DoS клиента.

Показательно, что современный код EmotePacket уже закалён: срезы под-пакетов по границам (`buf.slice(currentPos, size)`), проверка `size < 0 || size > byteBuf.readableBytes()`, sentinel `EMPTY` вместо разрыва соединения при невалидном пакете. Комментарии и тесты (`emotesAPI/src/test`) показывают, что это результат прошлых инцидентов. **На старых сборках EmoteCraft (до этого харденинга) невалидный под-пакет ронял netty-соединение** — если ваш сервер принимает игроков с легаси-сборками, дифференциальный краш-проб по `emotecraft:emote` отличит старую версию мода от новой. Направление R&D, а не готовый детект: намеренно крашить клиентов не стоит, но пассивный лог исключений на сервере при парсинге их пакетов — легитимен.

Приоритет для фаззинга на вашем стенде: JXL-иконка → OggOpus → mocha-выражения → вложенность кастомных костей. Именно в этом порядке вероятность найти реальный client-side crash bug максимальна.

---

## 3. Сетевая часть Minecraft: что клиент получает от сервера и что исполняет

Сводная карта поверх [актуальной спецификации протокола](https://minecraft.wiki/w/Java_Edition_protocol) (wiki.vg перенесён туда целиком). Задача карты — не перечислить все пакеты, а разделить данные по типу «исполнения» на клиенте, потому что каждый парсер = потенциальный оракул для детекта.

### 3.1. Фазы

Handshake → Status/Login → **Configuration** (1.20.2+; здесь: registry data, SelectKnownPacks, FeatureFlags, бренд, каналы, куки) → **Play**. Для античита конфиг-фаза — самая чистая среда: клиент ещё не в мире, но уже отвечает на серверные данные (KnownPacks, CookieRequest, CustomPayload, FinishConfiguration), и любое расхождение в ответах невозможно объяснить геймплеем.

### 3.2. Что клиент «исполняет» по данным сервера

| Класс данных | Где парсится | Что даёт античиту |
|---|---|---|
| Text components (`translate`, `fallback`, keybind) | `TranslatableContents`, экраны табличек/книг/диалогов | Оракул перевода (MC-265322 и производные, включая Meteor-нюанс 2026 ниже) |
| NBT / data components предметов | `TagParser`, `DataComponent` кодеки | Глубокая вложенность → stack overflow в `TagParser` (закрыт CrashExploitFixer, см. 4.4) |
| Чанки и block entities | `LevelChunk` кодеки; черепа тянут скины по HTTP | Пассивные оракулы: ChunkBatchReceived-тайминги; skull → HTTP-канал |
| Шрифты из ресурспаков | **FreeType (нативный, C)** | Minecraft2Shell — OOB write в `Ins_SHZ` (см. 4.1) |
| Изображения из ресурспаков и модов | PNG/JXL декодеры | Атака поверхности парсинга (см. 2.3 — JXL у EmoteCraft) |
| `voiceHost` и URL ресурспаков | DNS + `HttpURLConnection` | Клиент сам инициирует соединение — TCP/UDP-расхождения IP, заголовки `X-Minecraft-*` |
| Диалоги 1.21.6+ (`ShowDialog`, `RunCommand`, input) | `DialogScreen` | Новый парсер серверного UI; `CustomClickAction` — управляемый ответ клиента |
| Куки (5 КБ, 1.20.5+) | `ClientboundStoreCookiePacket` | Кросс-серверная метка; отказ вернуть куку = мод сетевого стека |
| Cookie/CustomPayload в конфиг-фазе | `ClientConfigurationPacketListenerImpl` | Ответ обязателен — самый ранний детерминированный оракул |

### 3.3. Карта «отправил → получил эхо»

Полный список оракулов, которые сервер получает без участия игрока: `Ping`/`Pong` (интервалы, точность таймера), `KeepAlive`, `ResourcePack`-статусы (`DOWNLOADED` → `SUCCESSFULLY_LOADED`/`DISCARDED`/`FAILED_DOWNLOAD`/`FAILED_RELOAD` — шесть различимых исходов на один запрос), `ChunkBatchReceived` (float производительности), `SelectKnownPacks` (пересечение паков), `CookieResponse`, `CustomPayload`-ответы, `Bundle`-разбиение, `ClientTickEnd`-группировка (1.21.2+), `ChatSessionUpdate`, `ClientInformation`. Каждый из них уже разобран либо в прошлом отчёте, либо в таблице выше; практический вывод не меняется — ни один сигнал в одиночку не банит, взвешенный скоринг из 4–6 независимых сигналов устойчив к OpSec-подобным патчам.

---

## 4. Свежие и малоизвестные эксплойты (ноябрь–декабрь 2026)

### 4.1. Minecraft2Shell: полный технический разбор

Публичный PoC [bikini/minecraft2shell](https://github.com/bikini/minecraft2shell) (опубликован 22.11.2026): RCE на подписанном клиенте Minecraft Java 26.3 для Windows. Механизм, подтверждённый [Wurst Wiki](https://wurst.wiki/minecraft2shell) и [анализом ncs_minecraft_rce](https://github.com/wannebetheshy/ncs_minecraft_rce):

1. Сервер отдаёт ресурспак из 144 специально собранных TrueType-шрифтов (игрок должен принять пак).
2. Сервер шлёт обычный текст в action bar → клиент хинтит глифы через бандлованный FreeType 2.14.3.
3. Инструкция TrueType-хинтинга `Ins_SHZ` с ошибкой расчёта границы буфера пишет за пределы массива в нативной памяти.
4. Байткод шрифта превращает OOB write в ASLR-aware передачу управления (PoC запускает `calc.exe`).

Затронуты все версии со снапшота 24w03a (1.20.5), включая 26.4-snapshot-10; [Mojang закрыла 24.11.2026](https://minecraft.pl/en/news/mojang-patches-minecraft2shell-but-old-versions-remain-vulnerable) подменой метаданных на `lwjgl-freetype:3.4.3-mojang-2.15.0`; версии 1.20.5–1.21.11 остаются уязвимыми. Отдельного CVE нет. Для вашего античита главный вывод: **атрибуты нативных библиотек клиента проверяемого по строке версии нет** — практический вывод аналитиков: «тreat as verify-at-runtime, not by version number» ([Plox Host](https://blog.plox.host/minecraft-2-shell-what-we-know-and-how-to-prevent-it-2-2/)). На вашем сервере это аргумент держать актуальную 26.x-ветку у игроков и не считать ресурспак «просто косметикой».

### 4.2. Java4Shell — CVE-2026-114938 (прямо относится к JDK 25)

Разобрано по [CraftControl](https://craftcontrol.org/news/java4shell-minecraft-server-vulnerability/) со ссылками на Calif, JFrog, CISA (17.11.2026):

- Баг в Base64-декодере JVM: на процессорах x86-64 с AVX-512 VBMI (AMD Zen 4+, Intel Ice Lake+) интринсик пишет за границы буфера; возможен RCE.
- Затронуты Java 17 (от 17.0.6), 21, 25, 27. Исправлено в 17.0.21.1, 21.0.13.1, **25.0.5.1**, 27.0.1.1. ARM не затронут. Workaround: `-XX:-UseBASE64Intrinsics`.
- Рантайм лаунчера Mojang: Java 25 обновлён до 25.0.5.1 на macOS/Linux 18.11.2026, **на Windows оставался 25.0.1** (на 24.11.2026).
- Для вас три вывода: ваш Paper-хостинг на JDK 21 — проверить у хостера версию ≥ 21.0.13.1; входной точкой на сервере считаются плагины, декодирующие Base64 из пользовательского ввода (plugin-сообщения, web-панели, статистика); клиентских атак через игровой процесс не задокументировано, но JFrog допускает уязвимость Java-программ, подключающихся к malicious-серверу — т.е. ваш сервер не должен быть таким сервером.

### 4.3. Direction-agnostic баги NeoForge (октябрь–ноябрь 2026)

Подтверждено [advisory NeoForge](https://github.com/neoforged/NeoForge/security/advisories/GHSA-cpm9-qrxg-6x27) и [GHSA-xmvj-vxj4-4846](https://github.com/neoforged/NeoForge/security/advisories/GHSA-xmvj-vxj4-4846):

1. **GHSA-cpm9-qrxg-6x27** — аутентифицированный DoS через незакрытые `SplitPacketPayload`: куча сервера исчерпывается незавершёнными фрагментами в фазах CONFIGURE/PLAY.
2. **GHSA-xmvj-vxj4-4846** — клиент отправляет `ModdedNetworkSetupFailedPayload` (по смыслу — клиентский, S2C-пакет) в сторону сервера; из-за отсутствия проверки направления сервер парсит его `TRUSTED_CONTEXT_FREE_STREAM_CODEC` с неограниченной аллокацией Component → heap exhaustion.

Это тот же класс, что и утечка в SVC (1.4): **отсутствие валидации направления у кастомных payload**. У вас NeoForge-клиентов, вероятно, нет, но этот класс напрямую ложится на ваш Exploit-плагин — проба «слать S2C-канал в обратную сторону» выявляет и эксплойт-моды, и кривые прокси-интеграции.

### 4.4. Чрезмерная аллокация коллекций и NBT-переполнение стека

Разобрано по [NeoForged: Mitigating Network Vulnerabilities](https://neoforged.net/news/mitigating-vulnerabilities-network/) и [CrashExploitFixer](https://www.curseforge.com/minecraft/mc-mods/crashexploitfixer):

1. `FriendlyByteBuf.readCollection`/`readMap` берут count из пакета и аллоцируют массив `new Object[count]` — count близкий к 2^31 → ~8 GiB аллокации и OOM. Ванильные кодеки (`ByteBufCodecs.collection`) ограничивают начальную аллокацию 65 536 элементами, но вызовы `readCollection` напрямую в модовых пакетах оставались открытыми. NeoForge закрыла 26.1.2.44-beta/21.1.229; Fabric — 1.20.1, 1.21.1, 1.21.11, 26.1, 26.2; для остальных версий — CrashExploitFixer (1.14.4+).
2. Stack overflow в `TagParser`: глубоко вложенный NBT внутри entity selector'ов рекурсивно парсится и роняет сервер (Paper нашёл и закрыл раньше всех).

Проверьте свой Exploit-плагин: любой собственный пакет с count-префиксом, который вы парсите с клиента, должен ограничивать начальную аллокацию — иначе вы повторяете этот баг в своём коде.

### 4.5. Детект Meteor 2026 года: RTP + табличка

Подтверждено [meteor-client #6185](https://github.com/MeteorDevelopment/meteor-client/issues/6185) и [#6184](https://github.com/MeteorDevelopment/meteor-client/issues/6184) (февраль 2026): крупные серверы при RTP случайным образом принуждают игрока в GUI таблички с `{"translate":"key.meteor-client.open-gui","fallback":"⟦FALLBACK⟧"}`. Нюанс, которого не было в прошлых отчётах: Meteor перехватывает构造tor `AbstractSignEditScreen` и **заменяет** `TranslatableTextContent` на литеральный текст ключа. То есть его «защита» сама стала оракулом: vanilla показывает разрешённое значение кейнбинда или fallback, а Meteor показывает сырую строку `key.meteor-client.open-gui`. OpSec закрыл это опцией «Disable Meteor Client's broken translation protection». Meteor issue закрыт как «not planned» («try harder»). Для вашего плагина: проба перевода остаётся рабочей, но правильная семантика — трёхисходовая (fallback / resolved / raw-key-string), где третий исход = сломанная защита конкретного клиента.

### 4.6. TrackPack: детали реализации cytooxien

Полный разбор [alaggydev.github.io/posts/cytooxien](https://alaggydev.github.io/posts/cytooxien) (прошлый отчёт знал сам факт; здесь механика):

- 28 «детекторных» паков: сначала все 28 шлются с заведомо мёртвым URL `http://127.0.0.1:0`; по тому, какие из них скачались мгновенно (из кэша) против упавших, сервер восстанавливает fingerprint из ~6 чисел.
- Уведомления-тосты о неудачных загрузках прятались самим ресурспаком: переводы сообщений тостов перезаписаны пустыми строками **во всех 134 языках** Minecraft, фон тоста — прозрачный PNG. По EXIF картинки эксплуатация датирована январём 2024 — 1.5 года в тени.
- Обнаружение LiquidBounce: запрос `http://127.0.0.1:15000/default/img/steve.png` — Interop-сервер LiquidBounce на порту 15000. LiquidBounce закрыл [аутентификацией Interop Server](https://liquidbounce.net/blog/minecraft-servers-are-fingerprinting-you-FpMc2K9X) и раздельным кэшем ресурспаков на аккаунт; аналогичные фиксы в Meteor (коммит e241e7d) и Wurst (#1226).
- На вашем приватном сервере версия этого приёма — законный инструмент против альтов (кэш `downloads/` общий у всех аккаунтов инстанса), но учитывайте, что игроки с Prism/MultiMC и раздельными инстансами невидимы для него.

### 4.7. Geyser/Floodgate (декабрь 2026)

[GeyserMC раскрыла 8 уязвимостей](https://craftcontrol.org/news/geyser-security-flaws-minecraft-server/), из них 5 high: краши до логина, heap exhaustion пустыми пакетами и данными логина, подмена личности Bedrock-игрока, SSRF через «специально собранные головы игроков» (заставляли Geyser обращаться на внешние адреса). Родственный [CVE-2026-43902](https://nvd.nist.gov/vuln/detail/CVE-2026-43902) во Floodgate: угаданный form identifier позволял отправить ответ на форму от имени её владельца. Если поставите Geyser для кросс-плей — только свежие билды (≥1273).

---

## 5. JVM / JDK 25: что в этом есть для вашей задачи

Minecraft 26.x [требует Java 25](https://mcreference.com/plugins/simple-voice-chat) (SVC 26.4.1 декларирует 25+), ваш сервер — JDK 21. Релевантное по [релиз-нотам Oracle JDK 25](https://www.oracle.com/java/technologies/javase/25-relnote-issues.html), [обзору security-изменений inside.java](https://inside.java/2025/09/24/jdk25-security-enhancements/) и [JEP-индексу](https://openjdk.org/jeps/0):

### 5.1. Изменения TLS-отпечатка между сборками JDK 25 — главный практический сигнал

- SHA-1 отключён в подписях TLS/DTLS 1.2-хендшейка (`jdk.tls.disabledAlgorithms`) — ClientHello/рукопожатие JDK 25 отличается от 21 даже на одном железе.
- В **25.0.5 (CPU октября 2026)** бэкпортирован JEP 527 — гибридный пост-квантовый key exchange X25519MLKEM768. ClientHello клиента на 25.0.5+ радикально отличается от 25.0.1–25.0.4 (большой key_share ML-KEM). Итог: JA3/JA4 TLS-отпечатка HTTP-запроса ресурспака различает не просто «JDK 21 vs 25», а **минорную сборку JDK 25**. Это и детект ViaFabricPlus-подобных трансляторов (хендшейк игровой версии ≠ стек, на котором реально собран HTTP-клиент), и детект «Windows-лаунчер не обновился после Java4Shell» (см. 4.2: Windows оставался на 25.0.1, у которой нет ML-KEM в ClientHello — прямая проверка, кто не обновил лаунчер).
- Прочие security-новинки (Keying Material Exporters, KDF API JEP 510, PEM JEP 470, ML-KEM/ML-DSA, SHAKE) на античит не влияют — упомянуты, чтобы не искать их зря.

### 5.2. Runtime-характеристики

- **Compact Object Headers (JEP 519)** — продукт-фича, opt-in: включённый COH меняет layout кучи и профиль GC-пауз; кастомные лаунчеры и GraalVM-сборки дадут отличимый тайминговый профиль. Практическая ценность для вас — только в связке с GC/jitter-профилем из прошлого отчёта (ClientTickEnd + пинг-интервалы).
- **AOT (JEP 483/514/515)** и **JFR (518/520)** — влияют на время старта и предсказуемость джиттера, а не на отпечатки.
- **Security Manager окончательно выпилен** (спека JDK 24/25) — моды, раньше полагавшиеся на SM-песочницу для изоляции, больше ни на что подобное не рассчитывают; вся безопасность парсеров — только их собственный код. Это контекст, объясняющий, почему баги уровня Minecraft2Shell/Java4Shell вообще достижимы.
- Java4Shell (4.2) — единственная найденная уязвимость JDK 25, дающая запись за границы памяти; на JVM-уровне античит-сигналов из неё нет, но она определяет минимальные версии JDK на сервере и лаунчере.

---

## 6. Приоритеты R&D (мои рекомендации, по убыванию ценности)

1. **UDP/TCP IP-корреляция голосового чата** (1.3.2). Готовых реализаций не встречается нигде, у вас SVC уже стоит, архитектурная гарантия есть, обходит прокси и VPN с TCP-only. Реализация: SVC Paper-API + логирование source address UDP-аутентификаций, сверка с адресом соединения Paper.
2. **Фаззинг клиентских парсеров EmoteCraft/PAL** (2.3): JXL-иконка, OggOpus, mocha-выражения, вложенность костей. Это путь к находке собственного client-side crash bug — на своём стенде с эталонными клиентами, с дифференциальным логом ответов.
3. **Трёхисходовая семантика sign-probe** (4.5): fallback / resolved / raw-key. Ловит текущую (непатченную) защиту Meteor и различает OpSec-фильтры от сломанных фильтров.
4. **Версионный фингерпринт SVC и EmoteCraft** (1.3.1, 2.2.1): пассивные int'ы и карты версий под-пакетов — нулевой риск ложных срабатываний, чистый лог.
5. **JA4-сбор на HTTP-эндпоинте ресурспака** (5.1): различает сборки JDK 25 и ловит необновлённые после Java4Shell Windows-лаунчеры.
6. **Проверка направления каналов в собственном плагине**: активная проба «S2C-канал как C2S» (по классу багов 1.4/4.3) — на своём сервере, лог-режим.

Чего делать не рекомендую: zero-click IP-грабберы через скины/черепа (критично по приватности, описано в прошлом отчёте), намеренные краши чужих клиентов, голосовую биометрию без явного согласия игроков.

---

## Прямые ссылки

Исходники (клонированы и прочитаны, ветки/коммиты актуальны на 25.12.2026):
- https://github.com/henkelmax/simple-voice-chat (ветка 26.4)
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/NetManager.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/RequestSecretPacket.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/net/SecretPacket.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/common/NetworkMessage.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/common/MicPacket.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/common/Secret.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/debug/PingHandler.java
- https://github.com/henkelmax/simple-voice-chat/blob/26.4/common/src/main/java/de/maxhenkel/voicechat/voice/server/ServerVoiceEvents.java
- https://github.com/kosmx/emotes
- https://github.com/PlayerAnimationLibrary/PlayerAnimationLibrary
- https://github.com/PlayerAnimationLibrary/PlayerAnimationLibrary/blob/main/core/src/main/java/com/zigythebird/playeranimcore/network/NetworkUtils.java

Эксплойты и трекеры (2025–2026):
- https://github.com/bikini/minecraft2shell
- https://wurst.wiki/minecraft2shell
- https://minecraft.pl/en/news/mojang-patches-minecraft2shell-but-old-versions-remain-vulnerable
- https://blog.plox.host/minecraft-2-shell-what-we-know-and-how-to-prevent-it-2-2/
- https://www.loginsoft.com/cybersecurity-news-advisories/minecraft2shell-minecraft-java-rce-freetype
- https://github.com/wannebetheshy/ncs_minecraft_rce
- https://craftcontrol.org/news/java4shell-minecraft-server-vulnerability/
- https://gritter.nl/posts/simple-voice-chat-oom-exploit/
- https://gritter.nl/posts/responding-to-a-live-decompression-attack-on-velocity-proxies/
- https://neoforged.net/news/mitigating-vulnerabilities-network/
- https://github.com/neoforged/NeoForge/security/advisories/GHSA-cpm9-qrxg-6x27
- https://github.com/neoforged/NeoForge/security/advisories/GHSA-xmvj-vxj4-4846
- https://www.curseforge.com/minecraft/mc-mods/crashexploitfixer
- https://github.com/MeteorDevelopment/meteor-client/issues/6185
- https://github.com/MeteorDevelopment/meteor-client/issues/6184
- https://alaggydev.github.io/posts/cytooxien
- https://liquidbounce.net/blog/minecraft-servers-are-fingerprinting-you-FpMc2K9X
- https://craftcontrol.org/news/geyser-security-flaws-minecraft-server/
- https://nvd.nist.gov/vuln/detail/CVE-2026-43902

JDK 25 и документация:
- https://www.oracle.com/java/technologies/javase/25-relnote-issues.html
- https://inside.java/2025/09/24/jdk25-security-enhancements/
- https://openjdk.org/jeps/519
- https://openjdk.org/jeps/0
- https://docs.oracle.com/en/java/javase/25/migrate/security-updates.html
- https://minecraft.wiki/w/Java_Edition_protocol
