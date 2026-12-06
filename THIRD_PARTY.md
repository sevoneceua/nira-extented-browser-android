# Third-party components

## uBlock Origin (bundled extension)
- Version 1.77.4, bundled unpacked in `app/src/main/assets/extensions/ublock-origin/`
- Source: https://github.com/gorhill/uBlock (release 1.77.4, `uBlock0_1.77.4.firefox.signed.xpi`, SHA-256 `5ffd52b863d5a02a639423e90252f7a7f8866c5599e360970f4d1f69dfc4b74a`)
- License: GNU GPLv3 (the full text is in `app/src/main/assets/extensions/ublock-origin/LICENSE.txt`)
- Changes: none to the code. Only the `META-INF` signature folder and most translations (`_locales`) were left out to save space. It runs as a separate extension inside the browser engine.
- Updating it means replacing this folder with a newer release and publishing a new NiraEx version.
