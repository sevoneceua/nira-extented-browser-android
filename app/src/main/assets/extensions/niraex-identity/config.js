// Isolated half of the identity extension. It
//  - fetches the config from the background page and passes it to the page-world script
//    (webrtc.js) as a string in a DOM event (strings cross the boundary untouched);
//  - relays the page-world script's status reports to the app (through the background page);
//  - injects a copy of webrtc.js into the page when the manifest's page-world injection did not
//    happen (the script marks the page when it runs).
(function () {
  "use strict";
  const EVENT = "niraex:identity";
  const NEED = "niraex:identity-need";
  const STATUS = "niraex:identity-status";
  const MARK = "data-niraex-id";
  const top = window === window.top;

  let config = null;

  function pass(c) {
    if (!c) return;
    config = c;
    try {
      window.dispatchEvent(new CustomEvent(EVENT, { detail: JSON.stringify(c) }));
    } catch (e) { /* ignore */ }
  }

  // 1. is the page-world script there? If not, put it there.
  try {
    const root = document.documentElement;
    if (root && root.hasAttribute(MARK)) {
      root.removeAttribute(MARK);
    } else if (root) {
      const s = document.createElement("script");
      s.src = browser.runtime.getURL("webrtc.js");
      s.onload = () => s.remove();
      root.appendChild(s);
      if (top) browser.runtime.sendMessage({ type: "niraex.identity.status", stage: "fallback-injected", detail: "" }).catch(() => {});
    }
  } catch (e) { /* ignore */ }

  // 2. status reports of the page-world script, to the app
  window.addEventListener(STATUS, (ev) => {
    if (!top) return; // frames repeat the top page's story
    try {
      const m = JSON.parse(ev.detail);
      browser.runtime.sendMessage({ type: "niraex.identity.status", stage: m.stage, detail: m.detail || "" }).catch(() => {});
    } catch (e) { /* ignore */ }
  });

  // 3. the config: pushed by the background page, asked for, and re-sent when the page asks
  browser.runtime.onMessage.addListener((msg) => {
    if (msg && msg.type === "niraex.identity.config") pass(msg.config);
  });
  window.addEventListener(NEED, () => { if (config) pass(config); });

  // The background page may not have the config yet (the app answers a moment after the process
  // starts): ask again a few times, then leave it to the push above.
  let tries = 0;
  (function ask() {
    browser.runtime.sendMessage({ type: "niraex.identity.get" }).then((c) => {
      if (c) { pass(c); return; }
      if (++tries < 8) setTimeout(ask, 400);
    }).catch(() => { if (++tries < 8) setTimeout(ask, 400); });
  })();
})();
