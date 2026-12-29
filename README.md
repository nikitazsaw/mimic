# Mimic

**Mimic** — VPN-клиент для Android, написанный с нуля: Kotlin, Jetpack Compose (Material 3), собственная архитектура и интерфейс. Проект не является форком других VPN-клиентов.

Сейчас в репозитории — каркас приложения: навигация, экраны, `VpnService` с foreground-уведомлением, поднятие TUN-интерфейса, выбор протокола и профилей, журнал событий и CI-сборка APK. Нативные клиенты протоколов ещё не встроены: подключение работает через `NoopTransport`, который удерживает TUN и не передаёт трафик.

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
- **VPN** — запрос согласия через `VpnService.prepare`, foreground-сервис с уведомлением и кнопкой «Отключить», TUN `10.111.222.1/24`, MTU 1500, маршрут `0.0.0.0/0`, DNS `1.1.1.1` и `8.8.8.8`.

## Сборка

Требования:

- JDK 17;
- Android SDK с платформой `android-36` и build-tools `36.0.0` (переменная `ANDROID_HOME`/`ANDROID_SDK_ROOT` или `sdk.dir` в `local.properties`);
- Gradle Wrapper из репозитория (Gradle 9.1.0).

```bash
# Windows
gradlew.bat assembleDebug

# Linux / macOS
./gradlew assembleDebug
```

Готовый APK: `app/build/outputs/apk/debug/app-debug.apk`.

CI (`.github/workflows/android.yml`) запускается на push в `main` и вручную (`workflow_dispatch`): JDK 17 (Temurin), `android-actions/setup-android`, кэш Gradle, `./gradlew assembleDebug`, артефакт `mimic-debug-apk`.

## Структура проекта

```
mimic/
├── .github/workflows/android.yml      CI: сборка debug APK
├── gradle/libs.versions.toml          версии зависимостей и плагинов
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/                       строки (русский), тема, иконки
│       └── java/app/mimic/vpn/
│           ├── MimicApplication.kt    инициализация контейнера и канала уведомлений
│           ├── MainActivity.kt        Activity + Compose
│           ├── core/
│           │   ├── AppContainer.kt
│           │   ├── data/              ProfileRepository (JSON), SettingsStore
│           │   ├── log/               LogRepository (кольцевой буфер), LogEntry
│           │   ├── model/             Protocol, Profile, ConnectionState
│           │   ├── transport/         Transport, NoopTransport, TransportFactory, TunFdSocket
│           │   └── vpn/               MimicVpnService, VpnStatusStore
│           └── ui/
│               ├── MimicRoot.kt       Scaffold, нижняя навигация, NavHost
│               ├── MimicViewModel.kt  StateFlow с состоянием приложения
│               ├── navigation/        описание вкладок
│               ├── screens/           Home, Protocols, Profiles, Logs, Settings
│               └── theme/             Color.kt, Type.kt, Theme.kt (заглушка дизайна)
```

## Интеграция нативных клиентов протоколов

Ключевые точки расширения:

- `core/transport/Transport.kt` — интерфейс транспорта: `protocol`, `start()`, `stop()`, `status()`. Сервис создаёт TUN, вызывает `TransportFactory.create(...)`, затем `start()` и `stop()`; TUN-дескриптор принадлежит сервису и закрывается им после `stop()`.
- `core/transport/TransportFactory.kt` — единая точка выбора реализации для протокола. Сейчас возвращает `NoopTransport`.
- `core/transport/TunFdSocket.kt` — передача TUN-дескриптора дочернему процессу:
  - `TunFdSocket.startChild(context, binaryName, args, tunFd)` создаёт абстрактный `LocalServerSocket` (`mimic_tun_<pid>_<n>`), запускает `binaryName` из `applicationInfo.nativeLibraryDir`, подставляя имя сокета вместо `{socket}` в аргументах, принимает подключение и отправляет TUN fd через `LocalSocket.setFileDescriptorsForSend` и один байт `0x01` (SCM_RIGHTS). Возвращает `ChildProcess` с `process` и `close()`.
  - Схема работает на всех поддерживаемых API (26+): используется `LocalSocket.setFileDescriptorsForSend`/`LocalServerSocket`, доступные с API 1.
  - Протокол обмена на стороне клиента: подключиться к абстрактному сокету `\0<socketName>`, вызвать `recvmsg()` и получить 1 байт-маркер `0x01` и SCM_RIGHTS с TUN fd. Именно так работают `libtots.so --tun-fd-socket <name>` (ToTS) и Android-сборка Jorey.
  - stdout/stderr дочернего процесса пишутся в `filesDir/logs/<binaryName>.log`.
  - Для запуска исполняемых файлов из `jniLibs` включён `useLegacyPackaging = true` — библиотеки извлекаются в `nativeLibraryDir`.
  - Примечание: RoVS использует обратную схему (нативный клиент слушает абстрактный сокет `rovs_tun_uds`, а приложение подключается и отправляет fd). Для такого протокола понадобится отдельный вариант отправки fd на существующий сокет.
- `MimicVpnService` исключает собственный пакет из VPN (`addDisallowedApplication`), поэтому управляющий трафик дочерних процессов (тот же UID) не заворачивается обратно в TUN.

## Тема и дизайн

Визуальный стиль пока placeholder. Все цвета, типографика и цветовые схемы собраны в `ui/theme/Color.kt`, `ui/theme/Type.kt` и `ui/theme/Theme.kt`; экраны используют только `MaterialTheme.colorScheme` и `MaterialTheme.typography`, поэтому финальную тему можно заменить без переписывания UI.
