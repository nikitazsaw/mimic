# Mimic

**Mimic** — VPN-клиент для Android, написанный с нуля: Kotlin, Jetpack Compose (Material 3), собственная архитектура и интерфейс. Проект не является форком других VPN-клиентов.

Сейчас в репозитории — приложение с навигацией, экранами, `VpnService` с foreground-уведомлением, поднятием TUN-интерфейса, выбором протокола и профилей, журналом событий и CI-сборкой APK. Для **RoVS** уже подключено нативное ядро `librovs.so` (push-handoff TUN fd, разбор событий, парсер ссылок `rovs://`, шифрованное хранение секретов профиля). Для **ToTS** подключено ядро `libtots.so` (`tots://`, pull-handoff TUN fd через `LocalServerSocket`, провайдеры `wb-chat` и `vk-workspace`/`max`, сессия ВБ Чата и `max-turn.json` в WebView). Остальные протоколы пока работают через `NoopTransport`, который удерживает TUN и не передаёт трафик.

## Протоколы

Приложение рассчитано на девять протоколов:

| Протокол | Описание |
|---|---|
| WDTT | VPN-туннель поверх VK Calls (WDTT Plus) |
| qWDTT | VPN-туннель поверх VK Calls (qWDTT) |
| CSQTT | VPN-туннель поверх VK Calls (CSQTT) |
| RoVS | Защищённый туннель поверх TURN/RTP (на базе CSQTT) |
| Soar | DNS-туннель (getlantern/soar) |
| Jorey | Прокси SOCKS5 поверх KCP/UDP |
| MRTT | VPN-туннель поверх VK Calls (MRTT) |
| ToTS · ВБ Чат | Tun over Trusted Services · вариант «ВБ Чат» |
| ToTS · VK Workspace / MAX | Tun over Trusted Services · VK Workspace и MAX |

В дальнейшем каждый протокол будет поставляться отдельным нативным Android-клиентом (бинарник в `jniLibs`), который запускается дочерним процессом и получает TUN-дескриптор от `MimicVpnService` по `SCM_RIGHTS`.

## Что уже работает

- **Главная** — статус подключения, большая кнопка «Подключить»/«Отключить», текущий протокол и профиль, заглушка статистики (трафик 0 Б, таймер времени подключения).
- **Протоколы** — список из девяти протоколов, выбор сохраняется между запусками.
- **Профили** — список, добавление по ссылке или вручную (заглушки), QR-код — диалог-заглушка; профили хранятся в `filesDir/profiles.json`.
- **Настройки** — переключатели-заглушки (автоподключение, Kill Switch, подробный журнал), сохраняются в `SharedPreferences`.
- **Журнал** — кольцевой буфер на 500 событий приложения и VPN-сервиса.
- **VPN** — запрос согласия через `VpnService.prepare`, foreground-сервис с уведомлением и кнопкой «Отключить»; для большинства протоколов TUN `10.111.222.1/24`, MTU 1500, маршрут `0.0.0.0/0`, DNS `1.1.1.1` и `8.8.8.8`; для RoVS — TUN по `TUNCONF` (`/32`, MTU 1040, DNS сервера).
- **RoVS** — профиль из ссылки `rovs://` (v2, легасия, AES-GCM) хранится в `Profile.config` как JSON с зашифрованным блоком секретов (Android Keystore, AES-256-GCM). Ядро `librovs.so` запускается из `nativeLibraryDir`, пароль передаётся через `ROVS_PASSWORD`, TUN fd уходит в ядро через абстрактный unix-сокет (`--tun-uds`, случайное имя `mimic-rvs-<16hex>`), события `__ROVS_EVENT__|...` обновляют статус, счётчики и журнал.
- **ToTS · ВБ Чат и ToTS · VK Workspace / MAX** — ссылка `tots://` (base64url JSON) разбирается и валидируется (`core/tots/TotsLink.kt`), виртуальный IPv4 и MTU берутся из неё, эффективный конфиг собирается под выбранный вариант (`TotsEffectiveConfig`). Сервис создаёт TUN (`10.77.a.b/32`, MTU из ссылки, `0.0.0.0/0`, DNS `1.1.1.1`/`8.8.8.8`, свой пакет исключён) и запускает `libtots.so` из `nativeLibraryDir` с `--config`, `--n`, `--workers_percent`, `--relay-only`, `--tun-fd-socket mimic-tots-<16hex>`. Ядро подключается к абстрактному сокету, приложение отвечает байтом `0x01` + fd (`SCM_RIGHTS`). Строки `ToTS status` обновляют воркеры и трафик. Для ВБ Чата нужна сессия клиентского аккаунта (`filesDir/tots/wb-session.json`, экран входа в WebView), для MAX — привязка группы (`max-binding.json`) и скрытый WebView, публикующий `max-turn.json` до истечения TURN-назначения.

## Сборка

Требования:

- JDK 17;
- Android SDK с платформой `android-36` и build-tools `36.0.0` (переменная `ANDROID_HOME`/`ANDROID_SDK_ROOT` или `sdk.dir` в `local.properties`);
- Gradle Wrapper из репозитория (Gradle 9.1.0);
- Python 3 — для загрузки закреплённых ядер протоколов (локально задача `fetchRovsCore` запускается автоматически перед сборкой, если `app/src/main/jniLibs/<abi>/librovs.so` ещё нет).

Ядра RoVS не хранятся в git: `scripts/fetch-rovs-core.py` скачивает `libclient-android-<abi>.so` релиза `2026.12.24.13.50.49`, сверяет размер, SHA-256 и ELF-заголовки по `native/lock.json` и кладёт их как `app/src/main/jniLibs/<abi>/librovs.so` (arm64-v8a, armeabi-v7a, x86_64). Проверка установленных файлов: `python3 scripts/verify-native-artifacts.py`. Лицензия ядра (PolyForm Noncommercial 1.0.0) лежит в `app/src/main/assets/licenses/ROVS-LICENSE.txt`.

Ядро ToTS тоже скачивается скриптом: `scripts/fetch-tots-core.py` берёт `tots-android-multiabi.zip` релиза `26.25.12.14.54`, сверяет SHA-256 архива, распаковывает `libtots.so` (arm64-v8a, armeabi-v7a, x86_64) и лицензионные файлы (`LICENSE`, `NOTICE`, `JAZZ-SESSION-LICENSE`, `illegal.lst`) в `app/src/main/assets/licenses/tots/` (ENDLAD LICENSE 1.0). `libtots.so` собран с выравниванием сегментов 4 КБ: на устройствах с 16 КБ страницами памяти возможны проблемы запуска (в логе появится предупреждение).

```bash
# Windows
gradlew.bat assembleDebug

# Linux / macOS
./gradlew assembleDebug
```

Готовый APK: `app/build/outputs/apk/debug/app-debug.apk`.

CI (`.github/workflows/android.yml`) запускается на push в `main` и вручную (`workflow_dispatch`): JDK 17 (Temurin), `android-actions/setup-android`, кэш Gradle, загрузка и проверка ядер RoVS и ToTS, Node-тесты JS-ассетов ToTS (`node scripts/test-tots-js.mjs`), `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, артефакты `mimic-unit-test-report` и `mimic-debug-apk`.

```bash
# только JVM-тесты
./gradlew testDebugUnitTest
```

## Структура проекта

```
mimic/
├── .github/workflows/android.yml      CI: загрузка ядер, тесты, сборка debug APK
├── gradle/libs.versions.toml          версии зависимостей и плагинов
├── native/lock.json                   закреплённые SHA-256/ELF ядер протоколов
├── scripts/                           fetch-rovs-core.py, verify-native-artifacts.py
├── docs/                              дизайн интеграции RoVS/Jorey, тест-векторы
├── app/
│   ├── build.gradle.kts
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── assets/licenses/           лицензии нативных ядер (RoVS)
│   │   ├── res/                       строки (русский), тема, иконки
│   │   └── java/app/mimic/vpn/
│   │       ├── MimicApplication.kt    инициализация контейнера и канала уведомлений
│   │       ├── MainActivity.kt        Activity + Compose
│   │       ├── core/
│   │       │   ├── AppContainer.kt
│   │       │   ├── data/              ProfileRepository (JSON), SettingsStore, SecretCipher, RovsProfileStore
│   │       │   ├── log/               LogRepository (кольцевой буфер), LogEntry, LogRedactor
│   │       │   ├── model/             Protocol, Profile, ConnectionState, RovsConfig
│   │       │   ├── rovs/              RovsLinkParser, JoreyLinkParser, RovsEvents, RovsErrorMessages, RovsLaunchSpec
│   │       │   ├── transport/         Transport, NoopTransport, RovsAdapter, TransportFactory, TunFdSocket, TunHandoff, TunConfig
│   │       │   └── vpn/               MimicVpnService, VpnStatusStore, StaleCoreCleaner
│   │       └── ui/
│   │           ├── MimicRoot.kt       Scaffold, нижняя навигация, NavHost
│   │           ├── MimicViewModel.kt  StateFlow с состоянием приложения
│   │           ├── navigation/        описание вкладок
│   │           ├── screens/           Home, Protocols, Profiles, Logs, Settings
│   │           └── theme/             Color.kt, Type.kt, Theme.kt (заглушка дизайна)
│   └── src/test/                      JVM-тесты (22 вектора ссылок, argv, события, редактор логов)
```

## Интеграция нативных клиентов протоколов

Ключевые точки расширения:

- `core/transport/Transport.kt` — интерфейс транспорта: `protocol`, `start()`, `stop()`, `status()`. Для протоколов со статичным TUN сервис создаёт TUN заранее и передаёт его в `TransportFactory.create(...)`; для RoVS TUN создаётся адаптером через `TunProvider` после `CONFIG/TUNCONF`. В обоих случаях дескриптор принадлежит сервису и закрывается им после `stop()`.
- `core/transport/TransportFactory.kt` — единая точка выбора реализации для протокола: для `Protocol.ROVS` — `RovsAdapter`, для остальных — `NoopTransport`.
- `core/transport/TunHandoff.kt` — push-передача TUN fd для RoVS: приложение подключается `LocalSocket` к абстрактному сокету `mimic-rvs-<16hex>` (`--tun-uds`), отправляет 1 байт + fd (`SCM_RIGHTS`) и ждёт ack `1` (ретраи подключения 500 мс до 15 с, таймаут ack 3 с). При `TUN_LOST` действующий fd переотправляется, при повторной потере TUN пересоздаётся через `TunProvider` (`MimicVpnService`).
- `core/transport/TunFdSocket.kt` — передача TUN-дескриптора дочернему процессу (pull, для будущих ToTS/Jorey):
  - `TunFdSocket.startChild(context, binaryName, args, tunFd)` создаёт абстрактный `LocalServerSocket` (`mimic_tun_<pid>_<n>`), запускает `binaryName` из `applicationInfo.nativeLibraryDir`, подставляя имя сокета вместо `{socket}` в аргументах, принимает подключение и отправляет TUN fd через `LocalSocket.setFileDescriptorsForSend` и один байт `0x01` (SCM_RIGHTS). Возвращает `ChildProcess` с `process` и `close()`.
  - Схема работает на всех поддерживаемых API (26+): используется `LocalSocket.setFileDescriptorsForSend`/`LocalServerSocket`, доступные с API 1.
  - Протокол обмена на стороне клиента: подключиться к абстрактному сокету `\0<socketName>`, вызвать `recvmsg()` и получить 1 байт-маркер `0x01` и SCM_RIGHTS с TUN fd. Именно так работают `libtots.so --tun-fd-socket <name>` (ToTS) и Android-сборка Jorey.
  - stdout/stderr дочернего процесса пишутся в `filesDir/logs/<binaryName>.log`.
  - Для запуска исполняемых файлов из `jniLibs` включён `useLegacyPackaging = true` — библиотеки извлекаются в `nativeLibraryDir`.
- `core/transport/RovsAdapter.kt` — запуск `librovs.so` (`--peer`, `--provider`, `-n`, `--tun-uds`, `--vk`, ...), env `ROVS_PASSWORD`/`ROVS_EVENTS=1`/`RAYON_NUM_THREADS=2`/`LD_LIBRARY_PATH`, разбор `__ROVS_EVENT__|...` и `TUNCONF:<ip>:<dns>[:suffix]`, создание TUN после `CONFIG`, передача fd, статистика `STATS`, восстановление при `TUN_LOST`, остановка через `STOP\n` + закрытие stdin. Пароль не попадает в argv и логи (`LogRedactor`).
- `core/data/RovsProfileStore.kt` — JSON-конфигурация RoVS в `Profile.config`: несекретные поля открыто, `password`/`hashes`/`vkAccessToken` — в зашифрованном AES-256-GCM блоке `secrets` (ключ в Android Keystore, `core/data/SecretCipher.kt`). Сырые ссылки `rovs://` при декодировании тоже принимаются.
- `MimicVpnService` исключает собственный пакет из VPN (`addDisallowedApplication`), поэтому управляющий трафик дочерних процессов (тот же UID) не заворачивается обратно в TUN.

## Тема и дизайн

Визуальный стиль пока placeholder. Все цвета, типографика и цветовые схемы собраны в `ui/theme/Color.kt`, `ui/theme/Type.kt` и `ui/theme/Theme.kt`; экраны используют только `MaterialTheme.colorScheme` и `MaterialTheme.typography`, поэтому финальную тему можно заменить без переписывания UI.
