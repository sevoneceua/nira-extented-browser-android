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

## 0.8 и далее
- [ ] LibreSpeed: кнопка-спойлер со списком серверов (servers.php) + замер в новой вкладке, локальный fallback ассетов
