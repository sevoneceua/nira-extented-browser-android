# NiraEx (Nira Extended)

NiraEx is an Android browser built on Mozilla GeckoView, forked from [Nira Browser](https://github.com/prirai/nira-browser).
Goal: every profile is an isolated "identity" with its own proxies (SOCKS4a/5, HTTP(S), Shadowsocks, with failover),
leak protection and a built-in uBlock Origin. Work in progress, see [CHANGELOG.md](CHANGELOG.md).

<!-- STATUS:START -->
## Статус работ

Обновляется с каждой версией. Текущая версия: **1.2**.

| # | Задача | Состояние |
|---|--------|-----------|
| 1 | Время и часовой пояс в JavaScript по IP прокси | **сделано** (0.92), подтверждено на телефоне |
| 2 | WebRTC: подставлять адрес прокси, а не скрывать | **готово, тесты testmuai зелёные** (1.12): причина найдена запуском расширения в настоящем Firefox (Gecko не вызывает `pc.onicecandidate = …` для событий, созданных скриптом); в Firefox тест с 4 STUN-серверами проходит (126-213 мс). **Осталось:** повторить тест testmuai на телефоне; getStats не подменяется; getDisplayMedia на Android недоступен |
| 3 | Отпечаток браузера: свой для каждого профиля | не начато |
| 4 | User-Agent профиля (Firefox и форки, свой) | **сделано** (1.0); проверить на телефоне |
| 5 | Cookies: общий список и удаление для всех сайтов и по профилю | не начато |
| 6 | DNS профиля и обход VPN телефона (шлюз / 1.1.1.1 / 8.8.8.8 / свои, приоритет, шифрованный DNS) | спроектировано, не начато |
| 7 | Профиль только в выбранных сетях Wi-Fi (обрыв и блокировка, прокси не обязателен) | сделано в 1.1; **1.2**: исправлено чтение имени сети (не хватало разрешений), причина сбоя в тексте ошибки, выбор из ближайших сетей, блокировка при уходе трафика в мобильный интернет. **Осталось:** проверить на телефоне; сохранённые сети телефона только с root (TODO) |
| 8 | Поделиться профилями (QR, двусторонний обмен, без камеры на компьютере) | записано в TODO, не реализуется пока |
| 9 | Видеоплеер: масштаб щипком | не начато |
| 10 | Видео в плавающем окне (как в Quetta; картинка-в-картинке уже есть) | не начато |
| 11 | Интеграция KeePass как полный менеджер паролей | обдумывание |

Раньше сделано: страница Info (всегда первая, одна, не закрывается), страница New Tab с недавними, проверка профиля (по расписанию, сохранение результата, без ложных красных пунктов), цвет блока версии, миниатюры стартовых страниц, диагностика прокси с причиной сбоя.
Страница Info: в 1.12 исправлено восстановление, если сохранённые вкладки не читаются; в 1.13 исправлено то, что страница создавалась в другом контейнере (cookie-контейнере профиля) и не показывалась в списке вкладок; в карточке профиля есть строка «Правила страницы Info» для диагностики.
Ещё в списке: условие «критическое обновление». Подробности: [TODO.md](TODO.md), [CHANGELOG.md](CHANGELOG.md).
<!-- STATUS:END -->

## Publishing rules / Правила публикации

**Версия** хранится в одном месте: файл `VERSION` в корне репозитория (например `0.1`).
`versionName` = `VERSION`, `versionCode` = `VERSION × 100` (0.1 → 10, 0.12 → 12, 0.2 → 20).

**Нумерация.** Первая публикация — `0.1`.
- Появилась новая функциональность → прибавляем **0.1** (0.1 → 0.2 → 0.3), сотые обнуляются.
- Только исправления, ничего нового → прибавляем **0.01** (0.1 → 0.11 → 0.12). Сотые переходят в десятые как в обычной десятичной дроби (0.19 → 0.2).
- Опубликованную версию не перевыпускают и тег не двигают: исправление — это всегда новая версия.

**Как опубликовать релиз:**
1. Обновить `VERSION`.
2. Добавить в `CHANGELOG.md` раздел `## <версия>` с изменениями и обновить `TODO.md` (сделанное переносится в changelog, остальное остаётся в ToDo) (он станет описанием релиза; без него публикация не пройдёт).
3. Закоммитить и запушить в основную ветку.
4. Создать и запушить тег `v<версия>` (например `v0.1`). Тег обязан совпадать с `VERSION`.
5. Workflow `Release` (`.github/workflows/release.yml`) соберёт подписанные APK и создаст GitHub Release «NiraEx <версия>» с файлами `NiraEx-<версия>-<abi>.apk` и `SHA256SUMS.txt`.

**Подпись.** Все релизы подписываются одним и тем же ключом, чтобы новая версия ставилась поверх старой. Ключ и пароли хранятся только в секретах репозитория: `ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Ключ нельзя коммитить в репозиторий.

**Не релизы.** Сборки `Dev build` из GitHub Actions (отладочные APK из артефактов) — рабочие, у них нет номера версии из релизов.

*English summary:* one `VERSION` file drives versionName/versionCode (code = version × 100). First release is 0.1; new features +0.1, fixes-only +0.01. Update `VERSION` and `CHANGELOG.md`, push tag `v<version>`; the `Release` workflow builds signed APKs and publishes the GitHub Release. Never re-release a published version.

---

<div align="center">

# Nira Browser (alpha)

Nira (निरा) means pure — शुद्ध / absolute — पूर्ण / the only one - एकमात्र.

### A Privacy-Focused Android Browser Built on Mozilla's GeckoView

[![Issues](https://img.shields.io/github/issues-raw/prirai/nira-browser)](https://github.com/prirai/nira-browser/issues)
[![Release](https://img.shields.io/github/v/release/prirai/nira-browser)](https://github.com/prirai/nira-browser/releases)
[![Stars](https://img.shields.io/github/stars/prirai/nira-browser?style=social)](https://github.com/prirai/nira-browser/stargazers)
[![License](https://img.shields.io/badge/License-MPL%202.0-blue.svg)](LICENSE)

*Experience the web with power, privacy, and performance*

[Features](#features) • [Installation](#installation) • [Screenshots](#screenshots) • [Contributing](#contributing)

</div>

> [!WARNING]  
> This browser is still in alpha stage and may contain bugs or issues. Use at your own risk. Please submit issues in the [issues tab](https://github.com/prirai/nira-browser/issues) and feature requests in discussions under the "Ideas" section [here](https://github.com/prirai/nira-browser/discussions/new?category=ideas).

---

## Features

### Core Browsing Experience

- Uses the GeckoView Engine and features Material 3 Design
- **Private Browsing** - Built-in private browsing mode with no history or cookie tracking
- **Multi-Profile System** - Create multiple browser profiles with isolated cookies, sessions, and browsing data
- **Progressive Web Apps** - Full PWA support with installation, offline capabilities, and app management
- **Tab groups and bar** - First of its kind support for tab grouping and quick bar for faster navigation
- **Privacy & Security** - Built-in ad and tracker blocking, enhanced tracking protection and safe browsing

### Complete feature-set

- **Tab Groups** support with multiple view modes: list, and bar with groups
- **Bookmark** support with import/export and folder organization
- **WebExtension** Support including sideloading from URLs or files (XPI support)
- **Theming** options including light, dark, material 3 dynamic color themes and amoled
- **Toolbar Positioning** on top or bottom toolbar
- **Contextual Toolbar** is a smart toolbar that adapts based on page context
- **Homepage** shows shortcuts and bookmarks for easy access
- **Allow showing/hiding** different components of the app for full freedom
- **Multiple Search Engines** like Google, DuckDuckGo, Bing, Baidu, Brave, Naver, Qwant, Startpage, Yandex and you can add your own search engines with custom URLs
- Distraction-free **reading** with customizable fonts and colors
- Convert any **webpage to PDF** with one tap
- **Custom Tab integration** when opening links from other apps
- Built-in **download manager** with external downloader support
- LRU tab navigation by swiping left or right to backward to navigation tabs by their order of recency
- **Background audio/video** with media session controls
- **Multiple Language support** - Support for Arabic, French, Italian, Japanese, Polish, Portuguese (BR & PT), Russian, Turkish, Vietnamese, Chinese (CN)
- Create separate profiles for work, personal, shopping, or any use case with full cookie and data isolation and a unique color and emoji to easily identify profiles
- Switch between profiles seamlessly without losing your tabs
- Install web apps as standalone applications with one tap with smart suggestions including binding pwa storage with a specific profile
- Enable/disable, update, or uninstall PWAs from settings

---

## Screenshots

*Screenshots will be updated here.*

---

## Installation

### From Releases

Download the latest APK from the [Releases page](https://github.com/prirai/nira-browser/releases) and install it on your device.

### From Source

1. **Clone the repository**
   ```bash
   git clone https://github.com/prirai/nira-browser.git
   cd nira-browser
   ```

2. **Build the project**
   ```bash
   ./gradlew assembleDebug
   ```
   *On Windows, use `gradlew.bat assembleDebug`*

3. **Run recommended checks**
   ```bash
   ./gradlew lintDebug testDebugUnitTest
   ```
   *On Windows, use `gradlew.bat lintDebug testDebugUnitTest`*

4. **Install on device**
    
   The build creates architecture-specific APKs:
   ```bash
   # For ARM64 devices (most modern Android phones)
   adb install app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
   
   # For ARMv7 devices (older phones)
   adb install app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
   
   # For x86_64 devices (emulators and chromebooks)
   adb install app/build/outputs/apk/debug/app-x86_64-debug.apk
   ```

---

## Contributing

We welcome contributions! Here's how you can help:

### Ways to Contribute

- **Report Bugs** - Found an issue? [Open an issue](https://github.com/prirai/nira-browser/issues/new). Make sure to include your device model, Android version, and steps to reproduce.
- **Suggest Features** - Have an idea? We'd love to hear it!
- **Translate** - Help translate Nira into your language
- **Code** - Submit pull requests to improve the browser
- **Documentation** - Improve docs and help others

### Development Guidelines

1. **Fork the repository**
2. **Create a feature branch** (`git checkout -b feature/amazing-feature`)
3. **Follow the code style** - Kotlin coding conventions
4. **Test your changes** - Ensure everything works
5. **Commit with clear messages** - Describe what and why
6. **Open a Pull Request** - We'll review it promptly

---

## Roadmap

### Recently Added
- [x] Multi-profile system with cookie isolation
- [x] Progressive Web App (PWA) support including management and settings interface
- [x] UI/UX refinements
- [x] Tab/Bookmark/History search
- [x] Material 3 Theming
- [x] Amoled theming support
- [x] Edge-to-edge design
- [x] Sending tabs and groups to other profiles
- [x] QR scanning for opening URLs

### Coming Soon
- [ ] Profile context passing
- [ ] Better and more curated PWA suggestion interface
- [ ] Sync across devices
- [ ] Profile import/export
- [ ] More customization options (never ends?)
- [ ] Accessibility improvements
- [ ] User js inspired by arkenfox, betterfox and co
- [ ] Download management interface
- [ ] New icon representing the project

## Support

Need help? Have questions?

- [Open an Issue](https://github.com/prirai/nira-browser/issues)
- [Discuss here](https://t.me/nirafoss)
- Discussions tab in github can be used as a high priority entry point for discussing a feature or general usability comments.

## Star History

[![Star History Chart](https://api.star-history.com/svg?repos=prirai/nira-browser&type=date&legend=top-left)](https://www.star-history.com/#prirai/nira-browser&type=date&legend=top-left)

## License

This project is licensed under the **Mozilla Public License Version 2.0**.

See [LICENSE](LICENSE) file for details.

## Disclaimer

This is an open-source project intended to provide freedom of web browser configuration on mobile. It is worked on in free time and there are **no guarantees of stability or updates**.

### Warranty

```
THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY
APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT
HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY
OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO,
THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM
IS WITH YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF
ALL NECESSARY SERVICING, REPAIR OR CORRECTION.
```

### Liability

```
IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING
WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS
THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY
GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE
USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF
DATA OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD
PARTIES OR A FAILURE OF THE PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS),
EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED OF THE POSSIBILITY OF
SUCH DAMAGES.
```

---

## Acknowledgments

- **SmartCookieWeb browser** - The browser which started it all at [github.com/CookieJarApps/SmartCookieWeb/](https://github.com/CookieJarApps/SmartCookieWeb/)
- **Mozilla** - For the incredible GeckoView engine and Android Components
- **All Contributors** - Thank you for making Nira better
- **Open Source Community** - For the tools and libraries that make this possible

---

<div align="center">

**Built with care for privacy and freedom**

Copyright © prirai

[Back to Top](#nira-browser)

</div>
