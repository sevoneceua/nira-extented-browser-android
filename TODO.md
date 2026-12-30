# NiraEx: what is planned (ToDo)

What is already done is in [CHANGELOG.md](CHANGELOG.md). This file lists what is still ahead;
items move to the changelog when a version is published (see "Publishing rules" in README.md).

## Next: 0.5 — identity (fingerprint) and location
- [ ] Built-in "identity" WebExtension (content script + native messaging) as the carrier for the items below
- [ ] **Geolocation = the proxy's location** (until then geolocation is switched off, since 0.31). Sites that ask for the position get the exit-IP coordinates, answered as if the user had allowed it
- [ ] User-Agent, browser version, OS / platform, device type and name (consistent sets)
- [ ] 20-30 realistic ready-made profile templates, selectable and editable (ixBrowser-style)
- [ ] Fingerprint configuration like ixBrowser: language, time zone, resolution/screen, WebRTC mode, WebGL / canvas / audio, fonts, hardware concurrency, Do-Not-Track, media devices
- [ ] Our own consistency checker for the settings (no contradicting values); the external "what sites see" check is in 0.4 (BrowserScan)
- [ ] Replace the BrowserScan page scraping with checks of our own inside the engine (it is fragile)
- [ ] Random fingerprint from a template on each launch (optional)

## Later
- [ ] uBlock Origin updates (it is bundled; update it with each release, or add automatic updating)
- [ ] Extensions: install from a local XPI file; show extension names/icons from AMO; remember a declined install
- [ ] Cookie manager in the profile settings: view, edit, delete, import/export (clearing from inside a running profile is done)
- [ ] Backup / restore of all or selected profiles to a file (optionally encrypted), moving to another device
- [ ] Move profiles to microSD (archive on card, work on internal storage); cache limits per profile
- [ ] Profile groups, tags, search, duplicate profile, batch proxy import
- [ ] Remaining isolation: tab groups and a few app-wide settings are still shared between profiles
- [ ] Sync between devices (Syncthing or a marker service) — to be designed last
- [ ] Proxy hardening: authentication on the local gateway, Xray / SS2022 / VLESS upstream (placeholder exists)
- [ ] Timezone: verify on devices that the engine really takes it (experimental in 0.3)

## 1.2 и далее
- [ ] Выбор из сохранённых точек доступа телефона: обычному приложению список сохранённых сетей недоступен (Android 10+), нужен root; в версии с root читать сохранённые сети и предлагать их для выбора (сейчас есть выбор из ближайших сетей)
## 1.1 и далее
- [ ] Поделиться профилем (выбор профилей): обмен между устройствами с этим браузером через QR; обмен должен быть двусторонним и работать там, где нет камеры (будущая версия для компьютера): показ QR на одном устройстве и чтение на другом, а запасным путём - код/ссылка для ввода вручную или файл. Не реализуется сейчас, только записано. Продумать: что именно передаётся (прокси с паролями, настройки, cookie?), шифрование и одноразовость
- [ ] Видеоплеер: масштабирование щипком (приблизить/отдалить) в полноэкранном видео; идея - встроенный скрипт, который по жесту двумя пальцами меняет масштаб элемента video
- [ ] Видео в плавающем окне: кнопка «отсоединить» (в приложении уже есть системная картинка-в-картинке); окно, которое двигают и меняют размер поверх других приложений, как у браузера Quetta, потребует разрешения «поверх других приложений» и своей поверхности для видео - отдельная большая задача
- [ ] Интеграция KeePass как полный менеджер паролей (не расширение): выбор файла базы, работа с ней напрямую (чтение и запись KDBX, разблокировка паролем/ключевым файлом/биометрией, автозаполнение в Gecko). Очень большая функция, пока только обдумывание
## 0.92 и далее
- [ ] Отпечаток браузера: свой для каждого профиля (сейчас нет: общий режим защиты от отпечатков либо реальные параметры устройства)
- [ ] DNS профиля и обход VPN: способ разрешения имён - через шлюз (как сейчас), через 1.1.1.1 / 8.8.8.8 и свои серверы, порядок приоритета настраивается; режимы «предпочитать шифрованный» и «только шифрованный» (DoH/DoT, где возможно); опция профиля «обходить VPN телефона» (сокеты шлюза к физической сети, в том числе DNS)
- [ ] WebRTC: статистика (getStats) не подменяется; звонки работают только через TURN по TCP
- [ ] Cookies: общее хранилище со списком всех cookie (удаление для всех сайтов) и такое же управление в настройках каждого профиля
- [ ] Время устройства: часы телефона не подменяются (если они спешат/отстают, сайт видит расхождение с IP)
## 0.9 и далее
- [ ] Обновление «критическое»: решить, чем помечается релиз (строка в описании, файл-флаг, минимальная поддерживаемая версия); карточка обновления уже умеет светло-красный фон (`UpdateTone.Critical`, `ReleaseProbe.isCritical`)
- [ ] Обход включённого на телефоне VPN для профиля (опция в настройках профиля): сокеты шлюза привязываются к физической сети
- [ ] Миниатюры вкладок: убрать подмену снимка и у обычных вкладок (снимок сохраняется под id вкладки, выбранной к моменту ответа движка) - сейчас защищены только страницы Info и New Tab
- [ ] LibreSpeed: кнопка-спойлер со списком серверов (servers.php) + замер в новой вкладке, локальный fallback ассетов

## Скорость: что дальше (0.74)

- [ ] **Тестовые серверы надо перепроверять.** Встроенный список в `app/src/main/java/com/prirai/
      android/nira/proxy/SpeedServers.kt` скопирован из `server-list.json` проекта LibreSpeed
      (декабрь 2026): https://github.com/librespeed/speedtest/blob/master/server-list.json .
      Публичные инстансы умирают, меняют пути или уходят только на HTTPS. Если перестало мериться -
      сначала сверяем с этим файлом, потом смотрим список, который пользователь вёл сам
      (Настройки на экране списка профилей, одно сервера в строку).
- [ ] Отдача (upload) не измеряется: только пинг и приём. Цель для POST - `empty.php` того же
      бэкенда (или `__up` у Cloudflare).
- [ ] Пинг/джиттер как в JS-клиенте (серия коротких запросов несколько секунд), а не 3 запроса на
      одном соединении.
- [ ] Опция «самый быстрый прокси всегда на первом месте» (сейчас это кнопка в редакторе профиля,
      нажатие вручную).
- [ ] Замер скорости отдельного прокси из его карточки, без прогона всего списка профилей.
