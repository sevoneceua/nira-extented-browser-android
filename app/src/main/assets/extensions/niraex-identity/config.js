// Isolated half of the identity extension: fetches the config from the background page and passes
// it to the page-world script (webrtc.js) as a string in a DOM event. Strings cross the
// extension/page boundary untouched; objects would need cloning.
(function () {
  "use strict";
  const EVENT = "niraex:identity";

  function pass(config) {
    if (!config) return;
    try {
      window.dispatchEvent(new CustomEvent(EVENT, { detail: JSON.stringify(config) }));
    } catch (e) { /* ignore */ }
  }

  browser.runtime.onMessage.addListener((msg) => {
    if (msg && msg.type === "niraex.identity.config") pass(msg.config);
  });

  // The background page may not have the config yet (the app answers a moment after the process
  // starts): ask again a few times, then leave it to the push in onMessage.
  let tries = 0;
  (function ask() {
    browser.runtime.sendMessage({ type: "niraex.identity.get" }).then((config) => {
      if (config) { pass(config); return; }
      if (++tries < 8) setTimeout(ask, 400);
    }).catch(() => { if (++tries < 8) setTimeout(ask, 400); });
  })();
})();
