# mimic-jorey

Собственная обёртка Mimic вокруг клиента протокола [Jorey](https://github.com/Endlad2/Jorey) (rev `669a2a06e6ab46ba4edd5e01ca63ca5fb659be75`) и [tun2proxy](https://github.com/tun2proxy/tun2proxy) 0.8.6. Результат сборки — исполняемый ELF-файл `libmimic-jorey.so`, который приложение Mimic запускает как дочерний процесс (`app/src/main/jniLibs/<abi>/libmimic-jorey.so`, ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64`).

## Контракт обёртки

- Аргументы: `<имя абстрактного unix-сокета>` либо `--check`.
- stdin: одна строка `jorey://<base64url(JSON)>` (payload ≤ 32768 байт, допускается padding); строка пишется приложением после запуска процесса, stdin остаётся открытым. Закрытие stdin = штатная остановка обёртки.
- Порядок работы:
  1. Декодирует ссылку (`URL_SAFE_NO_PAD`, затем `URL_SAFE`), проверяет `version == 1` и обязательные поля (`wss`, `https` как `IP:port` с портом ≠ 0, `tlsName`, `seed`, `caPem`, `psk`, опциональный `clientId`).
  2. Поднимает встроенный Jorey через FFI `jorey_client_start` на `127.0.0.1:0` (SOCKS5) и `127.0.0.1:0` (KCP).
  3. Health-check: SOCKS5 `CONNECT 1.1.1.1:443`, таймаут 20 с.
  4. Режим `--check`: печатает `JOREY_PROXY_READY` и выходит.
  5. Иначе подключается к абстрактному сокету из argv, принимает 1 байт + fd TUN (`SCM_RIGHTS`), запускает tun2proxy (MTU 1400, DNS over TCP → `1.1.1.1`, IPv4 only, proxy `socks5://127.0.0.1:<порт>`) и печатает `JOREY_TUN_READY android`.
- Ограничения: туннелируется только TCP (SOCKS5 CONNECT); UDP/QUIC не проходят. Сокеты Jorey слушают только loopback, порт эфемерный.
- Секреты (`psk`, `seed`, `caPem`, сама ссылка) никогда не печатаются в stdout.

## TUN со стороны приложения (pull-handoff)

Приложение создаёт TUN **до** запуска ядра: `setSession("Mimic · Jorey")`, MTU 1400, адрес `10.66.67.12/32`, маршрут `0.0.0.0/0`, DNS `1.1.1.1` + маршрут `1.1.1.1/32`, собственный пакет исключён (`addDisallowedApplication`). Затем создаёт `LocalServerSocket` (`mimic-jry-<16 hex>`, абстрактное пространство имён), запускает `libmimic-jorey.so <имя>`, пишет ссылку в stdin и после `accept()` отправляет fd (1 байт + `setFileDescriptorsForSend`). Готовность — строка `JOREY_TUN_READY android` (ожидание до 25 с после accept); строка `Error:` или выход процесса — ошибка.

## Сборка

Требуются Rust (пинается в CI как 1.99.0), NDK 27.0.12077973 и на Linux-хосте пакет `gcc-multilib` (кодогенератор LuaJIT для armv7 — 32-битное host-приложение):

```bash
bash native/mimic-jorey/build-android.sh "$ANDROID_HOME/ndk/27.0.12077973" dist
# dist/arm64-v8a/libmimic-jorey.so
# dist/armeabi-v7a/libmimic-jorey.so
# dist/x86_64/libmimic-jorey.so
```

В CI это делает job `jorey-core` (`.github/workflows/android.yml`): артефакт `mimic-jorey-core` и релиз `jorey-core` с SHA-256, закреплёнными в `native/lock.json`. Установка в jniLibs — `scripts/fetch-jorey-core.py` (проверяет размер, SHA-256 и ELF-заголовки перед сборкой APK).

## Состав и лицензии

- Код обёртки (`src/`, `build-android.sh`) — Apache-2.0 (см. `LICENSE`), производён от `Core/Jorey` проекта LaLune (атрибуция в `NOTICE`).
- `vendor/jorey` — точная копия upstream-крейта Jorey на rev `669a2a0…`; upstream не публикует файл лицензии, все права за авторами upstream (см. `NOTICE`).
- `vendor/tun2proxy` — точная копия крейта tun2proxy 0.8.6 с crates.io, MIT (`vendor/tun2proxy/LICENSE`).
- Остальные зависимости — из crates.io, версии закреплены в `Cargo.lock`.
