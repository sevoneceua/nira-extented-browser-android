// Runs on browserscan.net. The scan fills the page progressively, so poll until the sections we
// need are present and the extracted data stops changing.
//
// The app reads the result from the TAB TITLE (no messaging needed, so it cannot be lost):
//   "NIRAEX0:<status>"  progress / what the script currently sees
//   "NIRAEX1:<base64>"  the finished result (UTF-8 JSON, base64)
// The same result is also sent to the background script (native messaging) as a second path.
(function () {
  const P0 = "NIRAEX0:";
  const P1 = "NIRAEX1:";
  let last = "";
  let stable = 0;
  let tries = 0;
  let payload = null;
  let holds = 0;

  function setTitle(t) {
    try { document.title = t; } catch (e) { /* ignore */ }
  }

  function toBase64(str) {
    return btoa(unescape(encodeURIComponent(str)));
  }

  const timer = setInterval(() => {
    tries++;
    if (payload) {
      // keep the result in the title for a while: the page may rewrite its own title
      setTitle(P1 + payload);
      if (++holds > 40) clearInterval(timer);
      return;
    }
    if (tries > 150) { clearInterval(timer); return; }

    let r;
    try {
      r = bsExtract(document);
    } catch (e) {
      setTitle(P0 + "extract error: " + String(e).slice(0, 60));
      return;
    }
    const s = r.summary || {};
    const sec = r.sections || {};
    const names = Object.keys(sec);
    setTitle(P0 + "sections=" + names.length + " ip=" + (s.ip ? 1 : 0) + " auth=" + (s.authenticity ? 1 : 0) + " [" + names.join("|").slice(0, 60) + "]");

    const ready = s.ip && s.authenticity && sec["Software"] && sec["Hardware"] && sec["IP address"];
    if (!ready) return;
    const json = JSON.stringify(r);
    if (json === last) stable++; else { stable = 0; last = json; }
    if (stable >= 2) {
      payload = toBase64(json);
      setTitle(P1 + payload);
      try { browser.runtime.sendMessage({ type: "niraex.check.result", result: r, url: location.href }); } catch (e) { /* ignore */ }
    }
  }, 1000);
})();
