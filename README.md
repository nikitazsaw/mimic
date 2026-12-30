# Mimic

**Mimic** (`app.mimic.vpn`) — VPN-клиент для Android, написанный с нуля: Kotlin, Jetpack Compose (Material 3), собственная архитектура и интерфейс. Проект не является форком других VPN-клиентов; нативные ядра протоколов — отдельные upstream-проекты, поставляемые бинарниками с лицензиями и указанием авторства.

Все девять протоколов подключены к реальному транспорту: для каждого поднято нативное ядро, статус «Защищено» появляется только при работающем туннеле, а неподключённый протокол показывает явную ошибку.

## Протоколы

| Протокол | Ядро | Как передаётся трафик |
|---|---|---|
| WDTT (WDTT Plus) | `libwdttplus.so` | ядро поднимает локальный SOCKS5, TUN обслуживает мост hev (TUN→SOCKS) |
| qWDTT | `libqwdtt.so` | режим WG/legacy — через мост hev; режим raw — ядро получает TUN напрямую (push-handoff) |
| CSQTT | `libqwdtt.so -csqtt-config` + бэкенд `libcsqtt_transport.so`/`libcsqttr.so`/`libcsqtt26.so` | ядро поднимает SOCKS5, TUN обслуживает мост hev |
| RoVS | `librovs.so` | push-handoff TUN fd через абстрактный unix-сокет, TUN создаётся после `CONFIG/TUNCONF` |
| Soar | `libsoar.so` | ядро поднимает SOCKS5, TUN обслуживает мост hev |
| Jorey | `libmimic-jorey.so` | pull-handoff TUN fd (ядро подключается к сокету приложения) |
| MRTT | `libmrtt.so` | режим rawtun, TUN fd передаётся push-handoff'ом |
| ToTS · ВБ Чат | `libtots.so` | pull-handoff TUN fd; сессия ВБ Чата (`wb-session.json`, вход в WebView) |
| ToTS · VK Workspace / MAX | `libtots.so` | pull-handoff TUN fd; привязка группы MAX (`max-binding.json`, `max-turn.json`) |

Мост **hev-socks5-tunnel** (`libhev-socks5-tunnel.so`) превращает TUN-интерфейс приложения в локальный SOCKS5-клиент: ядра, работающие как SOCKS5-серверы (WDTT Plus, CSQTT, Soar, qWDTT в режимах WG/legacy), не знают о TUN, а счётчики трафика моста публикуются в статус VPN и на «Главную».

TUN-дескриптор создаёт `MimicVpnService` и передаёт его ядру по схеме SCM_RIGHTS (`TunFdSocket`/`TunHandoff`); управляющий трафик собственного пакета исключён из VPN. Счётчики воркеров и трафика ядер разбираются из stdout (`ToTS status`, `__ROVS_EVENT__`, STATS и т. п.) и обновляют уведомление и «Главную».

## Импорт профилей по ссылкам

Ссылку можно вставить из буфера, отсканировать или ввести вручную — форма редактирования подставляет все поля из ссылки. Поддерживаются схемы:

| Схема | Формат |
|---|---|
| `wdtt://` | 1) `wdtt://connect?v=1&host=…&dtls=…&wg=…&local=…&password=…&hashes=…` 2) легаси `wdtt://host:dtls:wg:local:password[:hashes]#name` 3) base64 JSON панели WDTT |
| `qwdtt://` | `qwdtt://config?peer=host:port&pass=…&hashes=…&mode=…&workers=…`, а также легаси `wdtt://host:port:wg:local:pass[:hashes]#name` |
| `csqtt://` | открытая ссылка `csqtt://connect?v=2&host=…&peer=…&password=…` (ID звонков через `+`, `token=` для Auto JS) или шифрованный base64url-контейнер AES-GCM |
| `rovs://` | v2 `connect?…`, легаси `password@host:port`, зашифрованные AES-GCM ссылки |
| `soar://` | `soar://<base64 whitedns.profile JSON>` (домен, публичный ключ сервера, резолверы) |
| `jorey://` | `jorey://<base64url JSON>` (version=1, wss/https как IP:port, PEM-сертификат, psk, clientId) |
| `mrtt://` | шифрованная ссылка MRTT 1.3 (AES-256-GCM, url-safe base64) |
| `tots://` | `tots://<base64url JSON>` конфигурации ToTS (виртуальный IPv4, MTU, провайдер) |

## Установка

- **Из Releases** — скачайте `Mimic-vX.Y.Z-signed.apk` со страницы [Releases](https://github.com/nikitazsaw/mimic/releases) и установите его (Android 8.0+, arm64-v8a / armeabi-v7a / x86_64).
- **Встроенное обновление** — «Настройки → Обновление»: приложение раз в 6 часов сверяет свою версию с релизами GitHub (выбирается релиз с наибольшей версией приложения, служебные релизы ядер не мешают), скачивает APK и проверяет SHA-256 перед установкой.

## Сборка из исходников

Требования: JDK 17; Android SDK (платформа `android-36`, build-tools `36.0.0`; `sdk.dir` в `local.properties` или `ANDROID_HOME`); Python 3.

```bash
./gradlew testDebugUnitTest   # JVM-тесты
./gradlew assembleDebug       # debug APK
```

Ядра протоколов не хранятся в git. Их версии, ссылки, размеры, SHA-256 и ELF-заголовки закреплены в `native/lock.json`, а скрипты скачивают и проверяют их перед сборкой:

- `scripts/fetch-rovs-core.py`, `fetch-tots-core.py`, `fetch-mrtt-core.py`, `fetch-jorey-core.py`, `fetch-qwdtt-core.py` (агрегатор — `fetch-protocol-cores.py`);
- `scripts/verify-native-artifacts.py` — проверка установленных бинарников;
- `scripts/test-tots-js.mjs` — Node-тесты JS-ассетов ToTS.

CI (`.github/workflows/android.yml`) на push в `main`: загрузка ядер, их верификация, Node-тесты ToTS, `testDebugUnitTest`, `assembleDebug` и `assembleRelease` (APK подписывается постоянным ключом релизов), артефакты `mimic-unit-test-report` и `mimic-debug-apk`.

## Лицензии

Сам код Mimic — под лицензией проекта; нативные ядра — сторонние проекты, каждый поставляется со своей лицензией (файлы в `app/src/main/assets/licenses/`):

| Ядро | Upstream | Лицензия |
|---|---|---|
| RoVS | Endlad2/RoVS | PolyForm Noncommercial 1.0.0 |
| ToTS | Endlad2/ToTS | ENDLAD LICENSE 1.0 |
| Jorey | Endlad2/Jorey | Apache-2.0 |
| MRTT, qWDTT | Rawline core / RawlineMobile | GPL-3.0 |
| WDTT Plus | RawlineMobile | WDTT-Plus-LICENSE |
| Soar | RawlineMobile | Soar-LICENSE |
| CSQTT | RawlineMobile | GPL-3.0 (+ файлы совместимости) |
| hev-socks5-tunnel | heiher/hev-socks5-tunnel | hev-LICENSE.txt |

## Структура проекта

```
mimic/
├── .github/workflows/android.yml   CI: загрузка ядер, тесты, сборка APK
├── native/lock.json                закреплённые SHA-256/ELF ядер протоколов
├── native/mimic-jorey/             wrapper-crate для сборки ядра Jorey
├── scripts/                        fetch-*.py, verify-native-artifacts.py
├── docs/                           дизайн интеграций, тест-векторы ссылок
└── app/src/main/
    ├── assets/licenses/            лицензии нативных ядер
    ├── res/                        строки (русский), тема, иконки
    └── java/app/mimic/vpn/
        ├── MimicVpnService (core/vpn)  — VpnService, TUN, handoff, счётчики
        ├── core/<protocol>/            — адаптеры, конфиги, парсеры ссылок каждого протокола
        ├── core/transport/             — TransportFactory, SocksTunBridge (hev), TunFdSocket/TunHandoff
        ├── core/update/UpdateChecker   — встроенное обновление по релизам GitHub
        ├── core/data/                  — репозиторий профилей, настройки, шифрование секретов
        └── ui/                         — Compose-экраны: Главная, Протоколы, Профили, Журнал, Настройки
```
