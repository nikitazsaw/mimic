# Mimic — интеграция RoVS и Jorey

Статус: проектный документ для чистого Android-приложения Mimic (Kotlin + Jetpack Compose, `app.mimic.vpn`, репозиторий [nikitazsaw/mimic](https://github.com/nikitazsaw/mimic)). Rawline/RawlineMobile — только справочник (протоколы и грабли), не кодовая база. Документ фиксирует исследование, архитектуру, модель профилей/ссылок, UI-точки входа «RoVS» и «Jorey», сборку и план работ.

Дата: 2026-12-29.

---

## 1. Рамки и принципы

- Mimic — собственное приложение с нуля. Свои VpnService, дизайн, профили, ссылки, логи.
- Mimic владеет системным TUN (`VpnService.Builder.establish()`) и передаёт его файловый дескриптор нативному клиенту протокола.
- Каждый протокол — отдельный дочерний процесс (ELF-бинарник из `nativeLibraryDir`), который запускается через `ProcessBuilder` и не живёт в процессе приложения (падение ядра не роняет UI).
- Обмен с ядром: аргументы + переменные окружения + stdin (секреты и управление) + stdout (события и логи). Секреты не попадают в argv.
- Свой профиль и свой парсер ссылок для каждого протокола; общий `Profile`/`ProtocolId`, общий экран подключения и список профилей.
- В финальном плане нет `CarrierKind`, `--rawline-config` и прочих внутренностей RawlineMobile; они упомянуты только в разделе 1.3 как справочные заметки.

---

## 2. Исследование

### 2.1 RoVS (Endlad2/RoVS)

**Релиз и бинарники.** Последний релиз: тег `2026.12.24.13.50.49`, коммит `3595de7483463b8bb47e90e4eeca8b8475d6f562`, опубликован 2026-12-24; `LATEST` в репозитории — `2026.12.24.13.50.49`.

Android-ядра публикуются как исполняемые ELF с именем `libclient-android-<abi>.so`:

| ABI | Файл релиза | Размер, байт | SHA-256 |
|---|---|---:|---|
| arm64-v8a | `libclient-android-arm64-v8a.so` | 9 495 248 | `bc820183910d4417745e60210fe4a74c0284b158f95d237db4e16dab506cd839` |
| armeabi-v7a | `libclient-android-armeabi-v7a.so` | 6 943 112 | `91cffecd2f33d2bfb6b3a4aa0d57fae3abd26ce426461a258ebca7a8a3cef5a8` |
| x86_64 | `libclient-android-x86_64.so` | 11 152 416 | `a4b9df601e5cac180038c11b7a32aab48e51505edc8a52e78b31fc56a0d20a18` |

Проверка arm64-файла (скачан и разобран 2026-12-29, SHA-256 совпал с релизом): ELF64 AArch64, PIE (`ET_DYN`), интерпретатор `/system/bin/linker64`, `PT_LOAD p_align = 16384` (совместим с 16-KB страницами Android 15+), `DT_NEEDED`: `libdl.so`, `libm.so`, `libc.so`. Сборка upstream: `cargo ndk -t <abi> -P 26 build --release` (минимальный API 26). Лицензия RoVS — PolyForm Noncommercial 1.0.0 (Copyright 2026 amurcanov): распространение только некоммерческое, текст лицензии нужно положить в приложение (раздел «О приложении»).

**CLI-флаги ядра** (`rust-client/main.rs`, clap; на Android принимаются и `-flag`, и `--flag`):

| Флаг | Значение / примечание |
|---|---|
| `--peer <host:port>` | обязателен; адрес сервера RoVS |
| `--provider vk_calls\|vk_workspace` | источник TURN-кредов, по умолчанию `vk_calls` |
| `--vk <h1,h2,...>` | хеши/ссылки звонков VK для `vk_calls`; максимум 6 (`MAX_VK_HASHES=6`); для `vk_workspace` не нужен и игнорируется |
| `--vk-hash-mode manual\|auto_js` | по умолчанию `manual`; `auto_js` — авто-получение хешей через VK JS (нужен токен) |
| `--vk-auth-mode vkcalls\|legacy\|auto_js` | по умолчанию `vkcalls`; для `vk_workspace` ядро само уходит в workspace-поток |
| `--password <pw>` или env `ROVS_PASSWORD` | пароль обязателен; в Mimic передаём только через env |
| `-n, --workers <N>` | по умолчанию 18; нормализация: `<=5 → 5`, иначе clamp 10..100 и округление вниз до кратного 10 (18 → 10); `--exact-workers` — clamp 3..100 без округления |
| `--tun-uds <name>` | имя абстрактного Unix-сокета для приёма TUN fd (только Android/Linux); при заданном `--tun-uds` `--listen` не используется |
| `--listen 127.0.0.1:<port>` | используется только без `--tun-uds`: UDP-обмен сырыми IP-пакетами с приложением |
| `--obfs audio\|video\|unified` | по умолчанию `unified` |
| `--turn-transport udp\|tcp_tls` | по умолчанию `udp` (принимаются также `tcp`, `tcp-tls`) |
| `--srtp-mode auto\|wrap-srtp\|dtls-srtp` | по умолчанию `auto` (принимаются `wrap`, `dtls`, `legacy`) |
| `--fingerprint chrome\|firefox\|safari\|edge\|opera` | TLS-отпечаток; в ядре по умолчанию `chrome`, в приложении RoVS — `firefox` |
| `--client-ids <csv>` | по умолчанию пусто; приложение RoVS использует `8202606,6287487` |
| `--captcha-mode auto\|wv\|rjs` | по умолчанию `auto` (неизвестное значение → `auto`) |
| `--turn <host>`, `--port <port>`, `--custom-turn-ips <csv>` | переопределение TURN-хоста/порта/списка IP |
| `--gen <u64>`, `--salt <str>` | generation id и соль сессии |
| `--runtime-threads <N>` | 0 — авто |
| `--domain-routing`, `--domain-whitelist`, `--exclude-ru-zones`, `--template-domains`, `--domains-file <path>` (повторяемый), `--direct-domains <csv>` | доменная маршрутизация |
| `--ip-routing`, `--ip-whitelist`, `--direct-ips <csv>` | IP-маршрутизация |
| `--validate-vk-hashes` | проверка хешей (только `vk_calls`) |

Окружение: `ROVS_PASSWORD` (пароль), `ROVS_EVENTS=1` (машиночитаемые события в stdout), `RAYON_NUM_THREADS=2` (как в приложении RoVS), `LD_LIBRARY_PATH=<nativeLibraryDir>`.

**Протокол stdout при `ROVS_EVENTS=1`.** Строки вида `__ROVS_EVENT__|<TYPE>|<json>`:
`STARTED`, `PROCESS {pid}`, `READY {worker}`, `DTLS {worker,message}`, `CONFIG {config}`, `ROUTING {routing}`, `WORKERS {workers}`, `STATS {active,bytes_up,bytes_down}`, `TUN_LOST`, `CAPTCHA_REQUEST {mode,redirect_uri,session_token}`, `CAPTCHA_DONE {success,error}`, `PROGRESS {kind:"credentials"}`, `ERROR {code,message,fatal}`, `CALL_UNAVAILABLE {hash,code}`, `NETWORK_SUSPECT`, `SERVER_RESTART {source}`, `ACTIVE_ZERO`, `STOPPED`. Остальные строки — обычные логи (человекочитаемые, на русском; секреты в них ядро скрывает, но Mimic дополнительно редактирует логи).

**Управление через stdin.** Команды построчно: `PAUSE`, `RESUME`, `STOP`, `CAPTCHA_RESULT|<...>`, `UPDATE_DOMAINS|<...>`, `FINISH_VK_CALLS`, `VK_JS_BOOTSTRAP:<base64(json)>`. Важно: при включённых событиях (`ROVS_EVENTS=1`) закрытие stdin (EOF) трактуется ядром как команда остановки (`cancel.cancel()`), поэтому Mimic держит stdin открытым на всё время работы и закрывает его только при остановке.

**TUNCONF.** После авторизации и получения конфигурации сервер выдаёт `TUNCONF:<client-ip>:<dns>[:<суффикс>]` (например, `TUNCONF:10.66.67.2:1.1.1.1:stream-v2`); ядро отдаёт его событием `CONFIG {"config":"TUNCONF:..."}`. Приложение берёт `ip = часть 0`, `dns = часть 1`.

**Передача TUN fd (режим «push»: ядро слушает, приложение подключается).**
1. Ядро по `--tun-uds <name>` биндит абстрактный Unix-сокет (`UnixAddr::new_abstract`, до 30 попыток по 100 мс при `EADDRINUSE`) и слушает.
2. Приложение после `CONFIG`/`TUNCONF` создаёт TUN и подключается `LocalSocket` к `LocalSocketAddress(name, Namespace.ABSTRACT)`.
3. Приложение отправляет 1 байт + fd через `setFileDescriptorsForSend(pfd.fileDescriptor)`, ждёт ответный байт `1` (таймаут 3 с).
4. Ядро принимает соединение, `recvmsg` с `SCM_RIGHTS`, ставит fd `O_NONBLOCK` + `FD_CLOEXEC`, отвечает байтом `1` и читает/пишет IP-пакеты прямо в TUN.
5. Приёмник ядра постоянный: повторное подключение и отправка нового fd (например, после пересоздания TUN или `TUN_LOST`) принимаются без перезапуска ядра (тест `persistent_receiver_accepts_a_replacement_fd`).
6. Приложение RoVS подключается с ретраями до 60 раз по 500 мс и таймаутом чтения ack 3 с.

**Параметры TUN в приложении RoVS:** `addAddress(ip, 32)`, `addRoute("0.0.0.0", 0)`, `addDnsServer(dns)`, `addRoute(dns, 32)`, `addDisallowedApplication(свой пакет)` (исключает сокеты ядра из VPN), MTU по умолчанию 1500. В LaLune для RoVS MTU ограничен 1040 (`ROVS_MTU=1040`) — безопаснее поверх TURN; Mimic берёт 1040.

**Альтернативный режим без `--tun-uds`** (справочно): ядро слушает UDP `--listen 127.0.0.1:<port>` и обменивается сырыми IP-пакетами; приложение мостит TUN↔UDP (так сделано в LaLune, порт 52230). Mimic этот режим не использует (лишний loopback-порт и копирование пакетов), он остаётся запасным вариантом.

**Защита от «сирот».** Ядро RoVS каждые 2 с проверяет `getppid()` и само завершается при смене родителя. Дополнительно Mimic убивает дочерний процесс при остановке и чистит зависшие процессы своего UID при старте.

**Ссылки `rovs://`** (логика повторяет `parseRovsLink` из приложения RoVS):
- `rovs://connect?v=2&host=<host>&peer=<port>&password=<pw>[&provider=vk_calls|vk_workspace][&hashes=h1+h2...][&token=<vk-token>][&power=<10..100>|&workers=<...>]`
  - `v` обязан быть `2`; `host` и `peer` обязательны; порт 1..65535; `host` не может быть `localhost`/`127.0.0.1`/`::1`/`0.0.0.0`/с пробелами; пароль без пробелов;
  - `+` в `hashes` — разделитель, а не пробел: percent-декодирование должно сохранять `+` (в приложении RoVS перед `URLDecoder` делают `replace("+", "%2B")`); `&amp;` в HTML-ссылках заменяется на `&`; дубли ключей запрещены; регистр ключей не важен;
  - `provider` — только `vk_calls` или `vk_workspace`; для `vk_workspace` пароль обязателен, хеши/токен в профиль не попадают (но синтаксически невалидные `hashes`/`token` ссылку всё равно ломают, как в исходном парсере);
  - `hashes`: 1..6 значений через `+`, каждое ≥16 символов, без пробелов, без дублей; префикс `https://vk.com/call/join/` срезается;
  - `token` — до 4096 символов; `hashes` и `token` одновременно запрещены;
  - `power`/`workers` — обрезается в 10..100 (неположительное игнорируется).
- Легаси: `rovs://<password>@<host>:<port>` (IPv6 в `[скобках]`).
- Зашифрованная ссылка: `rovs://<base64url(iv[12] || AES-256-GCM(ciphertext+tag))>`, ключ `SHA-256("rovs-chiper-key")` (новый) или `SHA-256("csqtt-chiper-key")` (легаси); после расшифровки — `connect?...`, `password@host:port` или `host=...` (тогда добавляется `connect?`). Padding base64 допускается.
- Подписки (фаза 2): только HTTPS; JSON с `group.name` + `items`/`clients`, либо верхнеуровневые `items`/`clients`, либо одиночный `{"link": ...}`; у элемента поле `link` (и опционально имя); HTML-фолбэк — поиск `rovs://...`.

**VK-авторизация.** Для MVP: `vk_calls` с ручными хешами и `vk_workspace` (хеши и VK-токен не нужны — идеальный вариант для нового пользователя). Авто-получение хешей (`auto_js`, OAuth VK-токен через WebView) и интерактивная капча (`CAPTCHA_REQUEST` → WebView → `CAPTCHA_RESULT|...`) — фаза 2. В MVP при `CAPTCHA_REQUEST` показываем понятную ошибку «Требуется подтверждение VK» и предлагаем повторить.

### 2.2 Jorey (Endlad2/Jorey)

**Что это.** Rust-крейт `jorey` 0.1.0 (edition 2021), HEAD `669a2a0` («Fail over between address families for proxied TCP connections», push 2026-12-13). Отдельных релизов, тегов и Android-артефактов нет; в репозитории нет файла лицензии (по умолчанию «все права защищены» — см. риски в разделе 5).

Jorey — это SOCKS5-прокси: слушает TCP SOCKS5 (`127.0.0.1:1080`) и UDP KCP (`127.0.0.1:1081`), а на сервер ходит по TLS: WSS (`4141`) или HTTPS chunked POST (`4142`). TLS проверяется по `caPem`, общий ключ `psk` (64 hex) + `seed` выбирают один из 30 LuaJIT-профилей маскировки (10 JPEG/HTTPS, 10 MP4, 10 Ogg/Opus; часть через WSS). Профили, медиа-обложки и дерево выбора профиля вкомпилированы в бинарник (`include_str!`/`include_bytes!`), внешние файлы не нужны. SOCKS-обработчик умеет только `CONNECT` и только без авторизации, слушает только loopback; UDP ASSOCIATE нет (KCP-листенер — отдельный транспорт SOCKS поверх KCP, tun2proxy его не использует). Следствие: через Jorey идёт только TCP; UDP/QUIC не туннелируются (DNS решается через TCP).

**FFI** (фича `ios-ffi`): `jorey_client_start(config_json) -> handle`, `jorey_client_stop(handle)`. JSON: `socks`, `kcp`, `wss`, `https`, `tls_name`, `seed`, `ca_pem`, `psk`, `key_id` (опционально, 32 hex → 16 байт). CLI upstream: `client`, `client-config <file>`, `server`, `profiles`, `select`, `keygen`; в `client-config` ссылка читается из файла.

**Ссылка `jorey://`.** `jorey://<base64url(JSON)>` (URL-safe, без padding; декодер принимает и с padding), длина payload ≤ 32768. JSON:

| Поле | Тип | Смысл |
|---|---|---|
| `version` | число | строго `1` |
| `wss` | строка `IP:port` | адрес WSS-листенера сервера |
| `https` | строка `IP:port` | адрес HTTPS-листенера сервера |
| `tlsName` | строка | SNI/имя в сертификате |
| `caPem` | строка PEM | доверенный CA сервера (`-----BEGIN CERTIFICATE-----`) |
| `seed` | строка | сид выбора профиля маскировки |
| `clientId` | 32 hex, опционально | идентификатор клиента из реестра сервера |
| `psk` | 64 hex | общий ключ (секрет) |

Ссылку выдаёт панель/сервер: `POST /v1/clients {"expiry": 0|unix_ts}` с Bearer-токеном → `client_id`, `psk`; панель собирает JSON (`version:1`, `seed: token_urlsafe(24)`, `clientId`, `psk`, `wss`, `https`, `tlsName`, `caPem`) и кодирует base64url. Ссылка секретна (содержит `psk`) — не логировать и не показывать целиком в UI.

**Как Jorey встроен в LaLune (Android-референс).** В LaLune есть отдельный Rust-крейт `Core/Jorey` (`lalune-jorey`), который оборачивает upstream Jorey и tun2proxy в один исполняемый файл `libjorey.so`:
- зависимости: `jorey` (git, rev `669a2a06e6ab46ba4edd5e01ca63ca5fb659be75`, `default-features=false`, `features=["ios-ffi"]`), `tun2proxy = "=0.8.6"` (`default-features=false`), `tun = "0.8.14"` (`async`), `nix = "0.31"` (`socket`, `uio`) для Android, `tokio`, `serde_json`, `base64`, `anyhow`;
- аргументы: `<имя-абстрактного-сокета>` (или `--check`); из stdin читает одну строку `jorey://...` (лимит `len("jorey://")+32768+1`);
- декодирует JSON, проверяет `version==1`, берёт `wss`, `https`, `tlsName`, `seed`, `caPem`, `psk`, `clientId`;
- поднимает встроенный Jorey на `127.0.0.1:0` (SOCKS) и `127.0.0.1:0` (KCP), делает health-check: SOCKS5 `CONNECT 1.1.1.1:443` с таймаутом 20 с (в режиме `--check` печатает `JOREY_PROXY_READY` и выходит);
- tun2proxy: `proxy=socks5://127.0.0.1:<port>`, `dns=OverTcp`, `dns_addr=1.1.1.1`, `ipv6_enabled=false`, MTU 1400;
- Android-ветка (`Core/Jorey/src/android.rs`): подключается к абстрактному UDS `<имя>` (его слушает приложение), принимает 1 байт + `SCM_RIGHTS` fd, оборачивает fd в `tun::Configuration::raw_fd`, запускает `tun2proxy::run`, печатает `JOREY_TUN_READY android`;
- отдельный поток читает stdin в `/dev/null` и при EOF отменяет shutdown (закрытие stdin = остановка).

**Передача TUN fd (режим «pull»: приложение слушает, ядро подключается).** В отличие от RoVS, здесь сокет создаёт приложение:
1. `LaLuneVpnService` создаёт `LocalServerSocket("lalune-<uuidhex>")` (абстрактное пространство имён), запускает `libjorey.so <имя>`, пишет в stdin строку ссылки `jorey://...\n` и оставляет stdin открытым.
2. Обёртка после health-check подключается к сокету, приложение принимает соединение, по возможности проверяет `peerCredentials.uid == myUid` (на части Android 10 `peerCredentials` может быть недоступен — не блокировать handoff из-за этого), отправляет `coreFd` через `setFileDescriptorsForSend` + 1 байт.
3. Приложение ждёт строку готовности `JOREY_TUN_READY android` (таймаут 15–25 с) или `Error:`/выход процесса.
4. TUN в LaLune для Jorey: `addAddress("10.66.67.12", 32)` (условный приватный IP), `addRoute("0.0.0.0", 0)`, `addDnsServer("1.1.1.1")` + `addRoute("1.1.1.1", 32)`, MTU 1400, `addDisallowedApplication(свой пакет)` (иначе исходящие TLS-соединения обёртки к `wss`/`https` уйдут в собственный TUN и получится петля).

**Сборка под Android (проверено CI LaLune):**
- NDK `27.0.12077973`; компиляторы API 24: `aarch64-linux-android24-clang`, `armv7a-linux-androideabi24-clang`, `x86_64-linux-android24-clang`; цели `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`;
- `cargo rustc --locked --release --target <t> -- -C link-arg=$(clang --print-libgcc-file-name) -C link-arg=-Wl,-z,max-page-size=16384`, с `CARGO_TARGET_<T>_LINKER`, `CC_<t>`, `AR_<t>`; результат кладётся как `jniLibs/<abi>/libjorey.so` (исполняемый ELF, не библиотека);
- особенность LuaJIT (`mlua` 0.9, `luajit` + `vendored`): LuaJIT собирается через `make`, для цели armv7 его кодогенератор — 32-битное host-приложение, поэтому на Linux-раннере CI нужен пакет `gcc-multilib`; путь к NDK передаётся через `make`, поэтому в скрипте LaLune NDK симлинкуется в короткий путь без пробелов (`mktemp -d`);
- 16-KB выравнивание обеспечивается `-Wl,-z,max-page-size=16384`; бинарник stripped;
- готовых релизов Jorey нет, поэтому Mimic собирает собственную обёртку `mimic-jorey` в CI (или использует заранее собранный артефакт с контрольной суммой).

### 2.3 Справочные заметки по RawlineMobile (не используются в Mimic)

RawlineMobile — приложение на sing-box/Xray; его механизм внешних ядер (`CarrierKind`, флаг `--rawline-config`, JSON-конфиг ядра, SOCKS-мост со случайными кредами) в Mimic не переносится. Из него полезны только уроки:
- локальные SOCKS/HTTP/DNS-листенеры на loopback доступны другим приложениям устройства → не открывать их без нужды, использовать эфемерные порты, случайные имена абстрактных сокетов и проверку UID;
- исполняемый ELF нельзя держать в сжатом APK или запускать из каталога данных (W^X на Android 10+) — только распакованный `nativeLibraryDir` (`useLegacyPackaging = true`);
- нативные ядра держать отдельными процессами и убирать «сирот» при старте/остановке;
- UDP-мост с фиксированным портом уязвим к перехвату первого пакета — ещё один довод за прямой TUN fd.

---

## 3. Архитектура Mimic

### 3.1 Пакеты и файлы

Один модуль `:app` (как в скелете Mimic), пакеты:

```
app.mimic.vpn
├── MimicApp.kt, MainActivity.kt
├── ui/                    # Compose: Home/Connect, Profiles, AddProfile, ProfileEditor, Logs, Settings, About
├── vpn/
│   ├── MimicVpnService.kt # VpnService: владеет TUN, FGS, уведомлением, приёмом команд
│   ├── VpnController.kt   # единый state-holder (StateFlow<TunnelState>), профиль, запуск/стоп
│   ├── TunnelState.kt     # sealed interface состояний и ошибок
│   ├── TunHandoff.kt      # push/pull передача fd по абстрактному UDS
│   ├── ProcessSupervisor.kt # запуск ядра, чтение stdout, watchdog, остановка, чистка сирот
│   └── TunConfig.kt       # параметры Builder (ip/dns/mtu/routes/disallowed)
├── protocol/
│   ├── ProtocolAdapter.kt # интерфейс адаптера протокола
│   ├── RovsAdapter.kt     # argv/env/события/TUNCONF/STOP
│   └── JoreyAdapter.kt    # argv/stdin/готовность/STOP
├── model/                 # Profile, ProtocolId, RovsConfig, JoreyConfig, enum'ы
├── data/                  # ProfileRepository, SecretStore, LinkRouter, RovsLinkParser, JoreyLinkParser
└── native/                # (Rust, вне APK-модуля) native/jorey — обёртка mimic-jorey
```

Нативные файлы: `app/src/main/jniLibs/<abi>/librovs.so` и `libmimic-jorey.so` для `arm64-v8a`, `armeabi-v7a`, `x86_64`.

### 3.2 VpnService и состояния

`MimicVpnService` — единственный владелец TUN. Запускается foreground-сервисом (`foregroundServiceType="specialUse"`, подтип `vpn_tunnel`; `startForeground` с уведомлением «Mimic · <профиль> · <статус>» и действием «Отключить»). Манифест: `BIND_VPN_SERVICE`, `exported=false`, `stopWithTask=false`.

Состояния (`TunnelState`): `Idle` → `Preparing` (запрос согласия VPN через `VpnService.prepare`) → `StartingCore` → `AwaitingConfig` (только RoVS) → `AwaitingTunReady` (только Jorey) → `Connected`; плюс `Reconnecting`, `Stopping`, `Error(code, message)`. Команды: `CONNECT(profileId)`, `DISCONNECT`, событие `TUN_LOST`, `CORE_EXITED`, `TUN_REVOKED`.

Общий порядок `CONNECT`:
1. Проверить профиль (валиден, файл ядра для ABI существует и исполняем).
2. Если уже подключено — корректно остановить текущее.
3. Поднять FGS и уведомление «Подключение…».
4. Запустить адаптер протокола (он сам создаёт handoff-сокет, процесс, при необходимости TUN, и переводит состояние в `Connected`).
5. При любой ошибке: закрыть TUN, убить процесс, состояние `Error` с русским сообщением, уведомление «Ошибка».

`DISCONNECT`: адаптер закрывает stdin (для обоих ядер это штатная команда остановки), ждёт выхода до ~2 с, затем `destroy()`/`kill()`; TUN закрывается; FGS останавливается; состояние `Idle`.

`onRevoke`/`onDestroy`: то же самое без ожидания UI.

Чистка сирот при старте приложения/сервиса: пройти `/proc/<pid>/cmdline`, для процессов своего UID с путём, начинающимся с `applicationInfo.nativeLibraryDir` и оканчивающимся на `librovs.so`/`libmimic-jorey.so`, — `Process.killProcess(pid)` (как `killStaleCores` в LaLune, но с проверкой UID).

### 3.3 Абстракция передачи TUN fd

`TunHandoff` реализует два направления:

| Режим | Кто слушает | Кто подключается | Протокол | Протоколы |
|---|---|---|---|---|
| `Push` | ядро (`--tun-uds <name>`) | приложение (`LocalSocket` → ABSTRACT) | app → 1 байт + fd (`SCM_RIGHTS`), ядро → ack `1` | RoVS |
| `Pull` | приложение (`LocalServerSocket(name)`) | ядро (абстрактный UDS) | ядро подключается, app → 1 байт + fd | Jorey (`mimic-jorey`) |

Правила:
- имя сокета генерируется на каждый запуск: `mimic-rvs-<16 hex>` / `mimic-jry-<16 hex>` (абстрактное имя ≤ 107 байт, случайные 64 бита); фиксированные имена вроде `rovs_tun_uds` не используются;
- `Push`: подключение с ретраями (500 мс, до 15 с), после отправки fd ждать ack 1 с таймаутом 3 с; повторная отправка fd безопасна — ядро RoVS принимает замену fd на том же сокете;
- `Pull`: `LocalServerSocket` создаётся до запуска ядра, `accept()` с таймаутом 15 с (обёртка Jorey подключается только после своего health-check, до 20 с, поэтому общий таймаут ожидания готовности — 25 с); после `accept()` проверить `peerCredentials.uid == myUid`, если UID доступен (null/исключение — не ошибка); отправить fd, закрыть сокет;
- на `Pull` TUN создаётся заранее (у Jorey статичная конфигурация), на `Push` — после `CONFIG`/`TUNCONF` (у RoVS адрес и DNS выдаёт сервер);
- при `TUN_LOST` у RoVS: если TUN валиден — переотправить fd (без пересоздания); если нет или повтор случился дважды за короткое окно — пересоздать TUN и отправить новый fd. У Jorey при потере TUN — перезапуск обёртки.

### 3.4 Адаптер RoVS

`RovsAdapter`:
- handoff: `Push`, имя `mimic-rvs-<16hex>`; передаётся ядру как `--tun-uds <name>`;
- argv (используем длинные формы `--`):

```
librovs.so
  --peer <host>:<peerPort>
  --provider <vk_calls|vk_workspace>
  --password не в argv (env ROVS_PASSWORD)
  -n <workers>                         # 10..100, шаг 10
  --tun-uds <handoffName>
  --vk-hash-mode manual                # (auto_js — фаза 2)
  --vk-auth-mode <vkcalls|legacy|auto_js>   # для vk_workspace передаём vkcalls, как приложение RoVS
  --obfs <audio|video|unified>
  --turn-transport <udp|tcp_tls>
  --srtp-mode <auto|wrap-srtp|dtls-srtp>
  --fingerprint <chrome|firefox|safari|edge|opera>
  --client-ids <csv>                   # если не пусто
  --captcha-mode <auto|wv|rjs>
  [--vk <h1,h2,...>]                   # только vk_calls и непустой список; ≤6
  [--turn <host> --port <port>]        # опциональные переопределения
  [--custom-turn-ips <csv>]
  [--domain-routing [--domain-whitelist | --exclude-ru-zones | --template-domains]
     [--domains-file <abs-path>]... [--direct-domains <csv>]]
  [--ip-routing [--ip-whitelist] [--direct-ips <csv>]]
  [--gen <N> --salt <S>]
```

Env: `ROVS_PASSWORD=<password>`, `ROVS_EVENTS=1`, `RAYON_NUM_THREADS=2`, `LD_LIBRARY_PATH=<nativeLibraryDir>`. `workingDir = filesDir`; `redirectErrorStream(true)`; stdin открыт.

- После `CONFIG {"config":"TUNCONF:<ip>:<dns>[:...]"}`: провалидировать IPv4; собрать TUN: `setSession("Mimic · RoVS")`, `setMtu(1040)`, `addAddress(ip, 32)`, `addRoute("0.0.0.0", 0)`, `addDnsServer(dns)`, `addRoute(dns, 32)`, `addDisallowedApplication(packageName)`, `establish()`; отправить fd через `TunHandoff.Push`.
- События: `STATS` → счётчики в UI/уведомлении (троттлинг ~1 с); `ERROR` с `fatal=true` и выход процесса → `Error`; `CALL_UNAVAILABLE` → «Хеш/звонок недоступен»; `TUN_LOST` → восстановление fd; `CAPTCHA_REQUEST` → в MVP ошибка «Требуется подтверждение VK» (фаза 2 — WebView и `CAPTCHA_RESULT|...`); `STOPPED`/выход процесса → `Error`/`Idle` по контексту.
- Остановка: записать `STOP\n` (если stdin ещё открыт), закрыть stdin, ждать выхода 1.5 с, `destroy()`, ждать 1 с, `kill()`, закрыть TUN.

### 3.5 Адаптер Jorey

`JoreyAdapter` использует собственную обёртку `libmimic-jorey.so` (исходник в `native/jorey`, см. 3.6), потому что upstream Jorey не умеет TUN и не имеет Android-сборки.

- TUN создаётся до запуска ядра: `setSession("Mimic · Jorey")`, `setMtu(1400)`, `addAddress("10.66.67.12", 32)`, `addRoute("0.0.0.0", 0)`, `addDnsServer("1.1.1.1")`, `addRoute("1.1.1.1", 32)`, `addDisallowedApplication(packageName)`, `establish()`.
- handoff: `Pull`, имя `mimic-jry-<16hex>`; `LocalServerSocket(name)` создаётся до старта процесса.
- argv: `libmimic-jorey.so <handoffName>` (режим `--check` — для будущего «Пинга»/проверки профиля без VPN).
- stdin: одна строка `<jorey://-ссылка>\n` (≤ 32768 + префикс), затем stdin остаётся открытым; закрытие stdin = остановка.
- env: `LD_LIBRARY_PATH=<nativeLibraryDir>`; `workingDir = filesDir`; `redirectErrorStream(true)`.
- Готовность: строка `JOREY_TUN_READY android` → `Connected`. До неё: `Error:`/выход процесса → `Error` с последней строкой ошибки; таймаут 25 с → ошибка «Jorey не ответил вовремя».
- Остановка: закрыть stdin, ждать 2 с, `destroy()`, ждать 1 с, `kill()`, закрыть TUN.

**Контракт обёртки `mimic-jorey`** (повторяет проверенный `Core/Jorey` из LaLune, с брендированием Mimic):
- `native/jorey/Cargo.toml`: `name = "mimic-jorey"`, зависимости: `jorey = { git = "https://github.com/Endlad2/Jorey.git", rev = "669a2a06e6ab46ba4edd5e01ca63ca5fb659be75", default-features = false, features = ["ios-ffi"] }`, `tun2proxy = { version = "=0.8.6", default-features = false }`, `tun = { version = "0.8.14", features = ["async"] }`, `tokio` (rt-multi-thread, macros, net, time, io-util), `serde_json`, `base64`, `anyhow`; для Android — `nix = { version = "0.31", features = ["socket", "uio"] }`; `[profile.release] strip = true`.
- `main.rs`: прочитать строку `jorey://...` из stdin (лимит 32768+9); декодировать base64url (с padding и без); проверить `version==1`; извлечь `wss`, `https` (обязательные `IP:port`, порт ≠ 0), `tlsName`, `seed`, `caPem`, `psk`, `clientId` (опционально); поднять встроенный Jorey на `127.0.0.1:0`; health-check SOCKS5 `CONNECT 1.1.1.1:443` (20 с); если `--check` — напечатать `JOREY_PROXY_READY` и выйти; иначе принять `<handoffName>` из argv, получить fd по SCM_RIGHTS (1 байт), запустить `tun2proxy` (MTU 1400, `dns=OverTcp`, `dns_addr=1.1.1.1`, `ipv6_enabled=false`, `proxy=socks5://127.0.0.1:<port>`), напечатать `JOREY_TUN_READY android`; поток-наблюдатель stdin: EOF → отмена shutdown.
- `android.rs`: подключение к `UnixAddr::new_abstract(name)`, `recvmsg` с `SCM_RIGHTS`, `tun::Configuration::raw_fd`, `tun2proxy::run`.
- В логах обёртки нет `psk`, `seed`, `caPem` и строки ссылки; допустимы только имя выбранного профиля и адреса листенеров.
- Лицензия обёртки: код производен от `Core/Jorey` LaLune (Apache-2.0) → сохранить SPDX-заголовки Apache-2.0 и добавить в NOTICE Mimic строку об атрибуции LaLune; upstream-крейт Jorey используется как зависимость по закреплённому коммиту.

### 3.6 Модель профилей и секретов

```kotlin
enum class ProtocolId { ROVS, JOREY }   // + будущие протоколы

sealed interface ProtocolConfig
data class RovsConfig(
  val host: String, val peerPort: Int,
  val password: String,                 // секрет
  val provider: RovsProvider = VkCalls, // VkCalls | VkWorkspace
  val hashes: List<String> = emptyList(), // секрет; только vk_calls
  val vkAccessToken: String? = null,    // секрет; фаза 2 (auto_js)
  val workers: Int = 10,                // 10..100, шаг 10
  val obfs: RovsObfs = Unified,         // Audio | Video | Unified
  val turnTransport: TurnTransport = Udp, // Udp | TcpTls
  val srtpMode: SrtpMode = Auto,        // Auto | Wrap | Dtls
  val fingerprint: RovsFingerprint = Firefox, // Chrome|Firefox|Safari|Edge|Opera
  val clientIds: String = "8202606,6287487",
  val captchaMode: CaptchaMode = Auto,  // Auto | Wv | Rjs
  val turnHost: String? = null, val turnPort: Int? = null, val customTurnIps: String? = null,
  val domainRouting: DomainRouting = DomainRouting(), // enabled, whitelist, excludeRuZones, templateDomains, directDomains
  val ipRouting: IpRouting = IpRouting(),             // enabled, whitelist, directIps
) : ProtocolConfig

data class JoreyConfig(
  val wss: String, val https: String, val tlsName: String,
  val caPem: String,
  val seed: String,                     // секрет
  val clientId: String? = null,
  val psk: String,                      // секрет
) : ProtocolConfig

data class Profile(
  val id: String, val protocol: ProtocolId, val name: String,
  val config: ProtocolConfig,
  val createdAt: Long, val updatedAt: Long, val lastConnectedAt: Long? = null,
  val sourceLinkHash: String? = null,   // sha256 нормализованной ссылки, не сама ссылка
)
```

Хранение: Room-таблица `profiles` с несекретными полями (`id`, `protocol`, `name`, `server`, `provider`, `updated_at`, `last_connected_at`, `source_link_hash`) и `config_json` (несекретные настройки), плюс `secrets_blob` — зашифрованный JSON секретных полей. Шифрование: Android Keystore (AES-256-GCM, случайный IV на запись, AAD = `profileId:field`). Секреты: RoVS `password`, `hashes`, `vkAccessToken`; Jorey `seed`, `psk` (caPem не секрет, но крупный — можно держать в config_json). Никогда не писать секреты в логи, уведомления, Crashlytics/аналитику, `toString()` data-классов (переопределить/пометить).

Дедупликация при импорте: ключ `(protocol, identity)` где identity для RoVS — `host:peerPort` + SHA-256(password) (или нормализованная ссылка), для Jorey — `wss` + `clientId` (или SHA-256(psk)). При совпадении — обновить существующий профиль (или сообщить «Профиль уже добавлен»).

### 3.7 Парсеры ссылок

- `LinkRouter.detect(raw)`: trim → `rovs://` → ROVS, `jorey://` → JOREY, иначе ошибка «Неподдерживаемая ссылка».
- `RovsLinkParser.parse(raw): Result<RovsLink>` — строго по правилам 2.1: `connect?v=2...`, легаси `password@host:port`, зашифрованный payload (AES-GCM, ключи `rovs-chiper-key` и `csqtt-chiper-key`); percent-декодер сохраняет `+`; `&amp;` → `&`; дубли ключей запрещены; IPv6-хост в скобках; `hashes` через `+`, ≤6, ≥16 символов, срез `https://vk.com/call/join/`; `hashes` и `token` взаимоисключающи; `vk_workspace` требует пароль и очищает `hashes`/`token`; `power`/`workers` → 10..100; ошибки на русском.
- `JoreyLinkParser.parse(raw): Result<JoreyConfig>` — `jorey://` + base64url (padding допускается) → JSON; `version==1`; `wss`/`https` — `IP:port` (IPv6 в скобках, порт 1..65535); `tlsName`, `seed` непустые; `caPem` содержит `-----BEGIN CERTIFICATE-----`; `psk` — 64 hex; `clientId` — если есть, 32 hex; длина payload ≤ 32768.
- Тестовые векторы (валидные и отклоняемые ссылки, включая зашифрованные) лежат в `artifacts/handoffs/rovs-jorey/link-test-vectors.json`; их можно перенести в `app/src/test/resources/` как параметризованный тест.

### 3.8 UI-интеграция: «RoVS» и «Jorey»

Визуальная система (цвета, типографика, иконки, анимации) — за дизайн-тредом; здесь зафиксированы маршруты, поля, состояния и тексты.

**Точки входа:**
- Каталог протоколов (на экране «Добавить профиль» / онбординге): две карточки — **RoVS** («TURN/DTLS-туннель через VK Звонки или VK Workspace») и **Jorey** («SOCKS5 поверх HTTPS/WSS с выбором профиля маскировки»). Нажатие ведёт в форму ручного ввода или импорт из ссылки.
- Импорт из ссылки: поле «Вставьте ссылку rovs:// или jorey://», кнопка «Вставить из буфера», предпросмотр (протокол, сервер, провайдер/потоки для RoVS; wss/tlsName для Jorey), «Добавить». Ошибки парсера показываются под полем.
- Deep links: `MainActivity` с `launchMode="singleTop"`, intent-filter `VIEW`/`DEFAULT`/`BROWSABLE` для схем `rovs` и `jorey`; ссылка открывает тот же предпросмотр импорта (в `onCreate` и `onNewIntent`).
- Главный экран: карточка активного профиля (название, бейдж протокола, сервер, статус), большая кнопка «Подключить»/«Отключить», переключатель профилей, счётчики (RoVS — из `STATS`; Jorey — без счётчиков в MVP), время сессии.
- Список профилей: фильтр-чипы «Все / RoVS / Jorey», элементы с бейджем протокола, сервером, датой последнего подключения; меню: «Подключить», «Изменить», «Дублировать», «Удалить».
- Логи: живой вывод ядра (редактированный), кнопка «Копировать» (тоже редактированный), уровень/время.

**Форма RoVS:**
- Основное: Название (по умолчанию `host:port`), Адрес сервера, Порт (по умолчанию 46000), Пароль (скрытое поле, обязательное), Провайдер TURN: «VK Звонки (хеши)» / «VK Workspace».
- Для `vk_calls`: Потоки (слайдер/степпер 10..100 шаг 10, по умолчанию 10), Хеши VK (многострочное поле или чипы; 1..6; ссылки `vk.com/call/join/...` нормализуются).
- Расширенные (свёрнуто): obfs (audio/video/unified), TURN-транспорт (UDP/TCP-TLS), SRTP (auto/wrap-srtp/dtls-srtp), отпечаток TLS (firefox/chrome/safari/edge/opera), `client-ids`, режим капчи (auto/wv/rjs), переопределение TURN-хоста/порта, `custom-turn-ips`, доменная маршрутизация (вкл., whitelist, exclude-ru-zones, template-domains, direct-domains), IP-маршрутизация (вкл., whitelist, direct-ips).
- Для `vk_workspace`: поля хешей скрыты, подсказка «Хеши и VK-аккаунт не нужны — только адрес, порт и пароль».

**Форма Jorey:**
- Основное: Название (по умолчанию `wss`), WSS-адрес (`IP:порт`), HTTPS-адрес (`IP:порт`), TLS-имя, Seed, PSK (64 hex, скрытое), Client ID (32 hex, необязательно), CA-сертификат (PEM, многострочное, свёрнуто).
- Основной путь — импорт `jorey://`; ручная форма нужна для отладки/самостоятельного ввода.
- Пометка в карточке профиля: «TCP-туннель (UDP/QUIC не проходят)» — чтобы не было ложных ожиданий по играм/звонкам.

**Статусы и тексты (русский):** «Подключение…», «Ожидание конфигурации сервера…», «Туннель активен», «Переподключение…», «Отключение…»; ошибки: «Нужно разрешение VPN», «Ядро RoVS не установлено для этой архитектуры», «Ядро Jorey не установлено для этой архитектуры», «Сервер не выдал конфигурацию TUN», «Ядро не приняло TUN-интерфейс», «Неверный пароль подключения», «Хеш/звонок недоступен», «Требуется подтверждение VK (капча)», «Сервер отклонил подключение Jorey», «Профиль Jorey повреждён», «Соединение потеряно».

**Уведомление и разрешения:** канал «Mimic VPN» (low importance), заголовок «Mimic · <протокол>», текст — статус/имя профиля/трафик (RoVS), действие «Отключить» (`PendingIntent` на сервис с action STOP). Разрешения: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` (запрос на Android 13+), опционально `WAKE_LOCK`. «О приложении»: лицензии (RoVS — PolyForm Noncommercial 1.0.0, Jorey — provenance/атрибуция, tun2proxy — MIT, обёртка — Apache-2.0 с атрибуцией LaLune).

### 3.9 Логи и редактирование

- RoVS: события `__ROVS_EVENT__|...` парсятся и в логи не попадают целиком (только расшифрованные статусы); остальные строки проходят через `LogRedactor` (пароль, хеши, `VK_JS_BOOTSTRAP`, `CAPTCHA_RESULT`, `token`).
- Jorey: обёртка не печатает ссылку/`psk`/`seed`/`caPem`; дополнительно редактируем `jorey://...` и 64-hex-строки, похожие на PSK.
- Логи хранить в памяти сессии (кольцевой буфер ~2000 строк) + опционально файл в `filesDir/logs` (без секретов), очищать при удалении профиля.

---

## 4. Сборка, упаковка и CI

### 4.1 Нативные артефакты и lock-файл

`native/lock.json` (в репозитории) фиксирует: для RoVS — репозиторий, тег `2026.12.24.13.50.49`, коммит `3595de7…`, файл релиза, ABI, SHA-256, размер; для `mimic-jorey` — коммит upstream Jorey, версии зависимостей, NDK, флаги, SHA-256 собранных файлов (заполняется/проверяется в CI).

CI-шаг `fetch-rovs` (`scripts/fetch-rovs-core.py`): скачать три `libclient-android-<abi>.so` из релиза `2026.12.24.13.50.49`, сверить SHA-256 с таблицей (при несовпадении — падать), положить в `app/src/main/jniLibs/<abi>/librovs.so`, выставить `0755`.

CI-шаг `build-jorey` (`scripts/build-jorey-android.sh`, адаптация скрипта LaLune): NDK `27.0.12077973`, API 24 clang, три цели, `gcc-multilib`, короткий симлинк NDK, `-Wl,-z,max-page-size=16384`; положить в `app/src/main/jniLibs/<abi>/libmimic-jorey.so`.

Проверка артефактов в CI: ELF-магия, `e_machine` соответствует ABI (AArch64/ARM/x86-64), `PT_LOAD p_align == 16384`, файл не пустой, исполняемый бит в APK-упаковке (см. 4.2).

### 4.2 Gradle и упаковка

```kotlin
android {
    defaultConfig {
        applicationId = "app.mimic.vpn"
        minSdk = 26
        // compileSdk/targetSdk — как в скелете Mimic (ориентир: compileSdk 36/37, targetSdk 36)
    }
    packaging {
        jniLibs {
            // Критично: без распаковки и без сжатия .so ProcessBuilder не сможет exec (EACCES)
            useLegacyPackaging = true
            keepDebugSymbols += setOf("**/librovs.so", "**/libmimic-jorey.so")
        }
    }
    // ABI: arm64-v8a, armeabi-v7a, x86_64 (или splits по ABI для release)
}
```

`minSdk 26` согласуется с RoVS (SDK 26–37) и NDK-сборкой Jorey (API 24). Без `useLegacyPackaging = true` (или `android:extractNativeLibs="true"`) исполняемые файлы не окажутся в `nativeLibraryDir` пригодными к запуску — это главная грабля таких интеграций.

### 4.3 Тестирование

- **Unit (JVM):** парсеры ссылок на векторах из `handoffs/rovs-jorey/link-test-vectors.json`; сборка argv RoVS (все поля, `vk_workspace` без `--vk`, пароль не в argv); генератор имён handoff-сокетов (длина ≤ 107, уникальность); редьюсер состояний; валидация профилей; редактирование логов.
- **Instrumented (эмулятор/устройство):** запуск `librovs.so --help` и `libmimic-jorey.so` без аргументов (проверка exec из `nativeLibraryDir` и наличия нужного ABI); `TunHandoff` через `LocalServerSocket`/`LocalSocket` с передачей fd самому себе; smoke-проверка `VpnService.Builder` (с согласием пользователя).
- **Ручной чек-лист на реальном arm64-устройстве:**
  1. RoVS `vk_workspace`: импорт/ввод профиля → «Подключить» → согласие VPN → `CONFIG/TUNCONF` → ack fd → `curl`/браузер через туннель, DNS работает → «Отключить» → процессов `librovs.so` нет.
  2. RoVS `vk_calls` с валидными хешами: то же самое; неверный пароль → понятная ошибка.
  3. Jorey: импорт `jorey://` из панели → «Подключить» → `JOREY_TUN_READY android` → HTTPS-сайт открывается, DNS через туннель → «Отключить» → процесса `libmimic-jorey.so` нет.
  4. Обрыв сети/переключение Wi-Fi↔LTE: RoVS `TUN_LOST`/переподключение; Jorey — перезапуск обёртки или ошибка с повтором.
  5. Свернуть приложение, заблокировать экран: туннель жив (FGS), уведомление с «Отключить» работает.
  6. Повторный вход в приложение после аварийного завершения: «сирот» нет.

---

## 5. Принятые решения и риски

**Решения (приняты без вопросов владельцу):**
1. RoVS: только `--tun-uds` (push), случайное имя сокета на запуск, MTU 1040, пароль через `ROVS_PASSWORD`, `ROVS_EVENTS=1`, stdin не закрывать до остановки, workers по умолчанию 10 (шаг 10, 10..100).
2. Jorey: собственная обёртка `mimic-jorey` (Rust, upstream-крейт Jorey по закреплённому rev + tun2proxy 0.8.6), pull-handoff через `LocalServerSocket`, MTU 1400, DNS-over-TCP 1.1.1.1, IPv4-only, статичный TUN `10.66.67.12/32`, TCP-only.
3. Профили: Room + Keystore-шифрование секретов; секреты не в argv и не в логах.
4. Своя лицензия Mimic: рекомендуется Apache-2.0 (совместима с обёрткой LaLune/ToTS); RoVS-бинарник — PolyForm Noncommercial 1.0.0 с текстом в приложении; upstream Jorey без файла лицензии — использовать как зависимость с атрибуцией и provenance, не перелицензировать.
5. Дизайн-документ и тест-векторы положить в `docs/` репозитория Mimic (или в drive Captain — на усмотрение Captain); реализация — в потоке-скелете Mimic.

**Риски и как закрываем:**
- **Jorey без лицензии upstream.** Нет `LICENSE` в `Endlad2/Jorey`. Решение: атрибуция + provenance, запрос лицензии у автора (Endlad2) при первой возможности; до этого не выдавать код Jorey за свой.
- **Jorey: loopback SOCKS без авторизации.** Другое приложение на устройстве может подключиться к эфемерному `127.0.0.1:<port>`, пока туннель поднят. Митигация сейчас: эфемерный порт, только на время сессии; в перспективе — патч обёртки/upstream на UDS или авторизацию.
- **Jorey: только TCP.** UDP/QUIC не проходят (SOCKS5 только CONNECT). В UI — явная пометка; для UDP-приложений использовать RoVS/другие протоколы.
- **LuaJIT/armv7 на CI.** Нужен `gcc-multilib` и короткий путь к NDK; без этого armv7-сборка падает. arm64 и x86_64 собираются без этой особенности.
- **RoVS: интерактивная капча и авто-VK.** В MVP только `auto`-капча и ручные хеши/`vk_workspace`; при `CAPTCHA_REQUEST` — понятная ошибка. WebView-флоу и OAuth VK — фаза 2.
- **RoVS: PolyForm Noncommercial.** Некоммерческое распространение; при коммерциализации — отдельная лицензия/замена ядра.
- **Android 15+ 16-KB страницы.** Проверено для RoVS arm64 (`p_align=16384`), обёртка Jorey собирается с `-Wl,-z,max-page-size=16384`; CI проверяет выравнивание всех артефактов.
- **Vendor ROM особенности `peerCredentials`.** На части Android 10 `LocalSocket.peerCredentials` может быть недоступен — не блокировать handoff, полагаться на случайное имя сокета и запуск процесса самим приложением (так делает LaLune).
- **`useLegacyPackaging`.** Без него `ProcessBuilder` получит EACCES/отсутствие файла — закреплено в Gradle и CI-проверке.

---

## 6. План работ

- **M1 — RoVS (основной объём):** модель профиля и секретов, `RovsLinkParser` (+ векторы), `RovsAdapter` (argv/env/события/TUNCONF/STOP), `TunHandoff.Push`, `MimicVpnService` + FGS + уведомление, форма RoVS и импорт ссылки, `fetch-rovs-core.py` + CI-проверки, unit/instrumented-тесты. Готово, когда RoVS-профиль (`vk_workspace` и `vk_calls`) поднимает туннель на реальном устройстве и корректно останавливается.
- **M2 — Jorey:** крейт `native/jorey` (`mimic-jorey`), `scripts/build-jorey-android.sh`, `TunHandoff.Pull`, `JoreyAdapter`, `JoreyLinkParser`, форма/импорт Jorey, CI-сборка и проверки ELF. Готово, когда `jorey://`-профиль поднимает туннель и открывает HTTPS через туннель, процесс корректно завершается.
- **M3 — полировка:** редактирование логов в UI, `TUN_LOST`-восстановление, deep links, подписки RoVS, WebView-капча и VK OAuth, per-app маршрутизация, плитка быстрых настроек, Always-on VPN, `--check`-«Пинг» для Jorey, счётчики трафика Jorey (если tun2proxy отдаёт callback на Android).

---

## 7. Источники и сопутствующие файлы

- `Endlad2/RoVS` — https://github.com/Endlad2/RoVS (релиз `2026.12.24.13.50.49`): `rust-client/main.rs`, `tun.rs`, `events.rs`, `dispatcher.rs`, `protocol.rs`, `app/src/main/java/rovs/censorship/ru/{TunVpnService,TunnelManager,TunnelEventParser,Constants,SubscriptionImporter}.kt`, `ui/legacy/utils/UiUtils.kt`, `ANDROID-CI.md`, `.github/workflows/build.yml`.
- `Endlad2/Jorey` — https://github.com/Endlad2/Jorey (commit `669a2a0`): `README.md`, `src/cli.rs`, `src/client.rs`, `src/ffi.rs`, `src/profile.rs`, `src/socks.rs`, `.github/workflows/build.yml`.
- `Endlad2/LaLune` — https://github.com/Endlad2/LaLune: `Core/Jorey/{Cargo.toml,src/main.rs,src/android.rs}`, `Backend/Android/{LaLuneVpnService,CoreManager,Backend}.kt`, `scripts/build-jorey-android.sh`, `.github/workflows/build.yml`, `NOTICE`, `Frontend/android/app/build.gradle.kts`.
- `ttrroyy/RawlineMobile` — https://github.com/ttrroyy/RawlineMobile — только справочные заметки (раздел 2.3).
- Тест-векторы парсеров ссылок: [`docs/link-test-vectors.json`](link-test-vectors.json).
- Провенанс и параметры сборки нативных артефактов: [`docs/native-binaries.json`](native-binaries.json).
