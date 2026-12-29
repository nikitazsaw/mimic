# RoVS M1 — что проверено и что нужно проверить на устройстве

Дата: 2026-12-29. Реализация Milestone M1 (RoVS) по `docs/rovs-jorey-integration.md`:
нативное ядро `librovs.so` (3 ABI), push-handoff TUN fd, `RovsAdapter`, парсер `rovs://`,
хранение конфигурации профиля с шифрованием секретов, per-protocol TUN в `MimicVpnService`,
`VpnStatusStore` + логи, JVM-тесты и CI.

## Проверено локально (JVM и сборка)

- `./gradlew testDebugUnitTest` — 68 тестов, 0 падений:
  - все 22 вектора из `docs/link-test-vectors.json` (15 RoVS + 7 Jorey) — `RovsLinkParserTest`,
    `JoreyLinkParserTest` (копия векторов лежит в `app/src/test/resources/link-test-vectors.json`);
  - argv/env RoVS (`RovsLaunchSpecTest`): все поля конфигурации, `vk_workspace` без `--vk` и с
    `--vk-auth-mode vkcalls`/`--vk-hash-mode manual`, пароль только в env `ROVS_PASSWORD` и не в argv,
    нормализация workers 10..100 с шагом 10, IPv6 в скобках, лимит 6 хешей, доменная/IP-маршрутизация,
    валидация конфигурации;
  - парсер событий `__ROVS_EVENT__|...` и `TUNCONF` (`RovsEventParserTest`), маппинг ошибок на русские
    сообщения (`RovsErrorMessagesTest`);
  - параметры TUN (`TunHandoffTest`): RoVS — session `Mimic · RoVS`, MTU 1040, адрес /32 из TUNCONF,
    DNS сервера + маршрут `dns/32`, `0.0.0.0/0`; генератор имён `mimic-rvs-<16hex>`;
  - JSON-кодек профиля (`RovsProfileStoreTest`): round-trip всех полей, секреты не хранятся открыто,
    повреждённый/подменённый JSON отклоняется с «Профиль RoVS повреждён», сырые `rovs://`-ссылки
    и JSON ручной формы UI (`host`/`port`/`secret` → `vk_workspace`) поддерживаются для совместимости;
  - редактор логов (`LogRedactorTest`): пароль, хеши, VK-токен, `VK_JS_BOOTSTRAP`, `CAPTCHA_RESULT`,
    ссылки `rovs://`/`jorey://`, `token=`/`password=`/`hashes=`.
- `scripts/fetch-rovs-core.py`: скачивает `libclient-android-<abi>.so` релиза `2026.12.24.13.50.49`,
  сверяет размер, SHA-256 и ELF (PIE `ET_DYN`, класс/machine ABI, `PT_LOAD p_align`: 16384 для
  arm64-v8a и x86_64, 4096 для armeabi-v7a — так собран upstream 32-битный бинарник), кладёт в
  `app/src/main/jniLibs/<abi>/librovs.so`; повторный запуск идемпотентен.
- `scripts/verify-native-artifacts.py`: проверка установленных файлов по `native/lock.json`.
- `./gradlew assembleDebug`: APK содержит `lib/{arm64-v8a,armeabi-v7a,x86_64}/librovs.so`,
  `assets/licenses/ROVS-LICENSE.txt`, в манифесте `extractNativeLibs=true`
  (`useLegacyPackaging = true`), `keepDebugSymbols` для `librovs.so`.
- Gradle-задача `fetchRovsCore` автоматически запускает скрипт локально, если файлов нет
  (в CI шаг выполняется явно до сборки).

## Требует реального Android-устройства и/или сервера RoVS

JVM-тесты не покрывают Android-зависимые части; это нужно проверить на arm64-устройстве
(эмулятор x86_64 — для базового запуска ядра):

1. Запуск `librovs.so` из `nativeLibraryDir` (распаковка APK, exec-бит, 16-KB страницы Android 15+).
2. Push-handoff `TunHandoff.pushFd`: подключение `LocalSocket` к абстрактному сокету
   `mimic-rvs-<16hex>`, передача TUN fd через `SCM_RIGHTS`, получение ack `1`.
3. `CONFIG/TUNCONF` → `VpnService.Builder` с MTU 1040, `addAddress(ip, 32)`, `addRoute("0.0.0.0", 0)`,
   `addDnsServer(dns)`, `addRoute(dns, 32)`, `addDisallowedApplication("app.mimic.vpn")`.
4. Реальное подключение `vk_workspace` (без хешей) и `vk_calls` (валидные хеши): трафик и DNS идут
   через туннель; неверный пароль даёт «Неверный пароль подключения»; недоступный хеш —
   «Хеш/звонок недоступен»; `CAPTCHA_REQUEST` — «Требуется подтверждение VK (капча)».
5. Остановка: `STOP\n` + закрытие stdin → процесс `librovs.so` завершается, TUN закрывается,
   после аварийного завершения приложения `StaleCoreCleaner` не оставляет сирот.
6. `TUN_LOST`: переотправка действующего fd; повторная потеря в окне 30 с — пересоздание TUN.
7. Android Keystore (`AndroidKeystoreSecretCipher`): шифрование/расшифровка `secrets` на устройстве
   (JVM-тесты используют тестовый шифр), профиль переживает перезапуск приложения.
8. Уведомление foreground-сервиса: статус, кнопка «Отключить», счётчики `↑/↓` из `STATS`.
9. Ручной чек-лист из раздела 4.3 `docs/rovs-jorey-integration.md` (сеть Wi-Fi↔LTE, свёрнутое
   приложение, повторный запуск после аварийного завершения).

## Известные ограничения M1

- Полная UI-форма RoVS (провайдер, хеши, расширенные параметры) и импорт ссылки с предпросмотром —
  в потоке редизайна UI. В текущей интеграции `MimicViewModel`: импорт `rovs://` сохраняет профиль
  как шифрованный JSON RoVS; ручная форма (host/port/secret) сохраняет шифрованный `RovsConfig`
  с провайдером `vk_workspace` (ему нужны только адрес, порт и пароль); подключение передаёт
  `profile.id` в `MimicVpnService.start`, сервис декодирует конфигурацию активного профиля.
- Интерактивная капча, `auto_js` (VK OAuth/WebView), подписки — фаза 2; в M1 при `CAPTCHA_REQUEST`
  возвращается понятная ошибка.
- Jorey (M2) не подключён к VPN-сервису; в M1 добавлен только `JoreyLinkParser` для покрытия
  всех 22 тест-векторов.
