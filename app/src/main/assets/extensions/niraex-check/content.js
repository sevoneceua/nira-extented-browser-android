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
  // The page has live clocks ("Time From IP", "Time From Javascript") that change every second.
  // Waiting for the whole extract to stop changing therefore never ends once those fields fill in:
  // that was the 90-second watchdog failure with a complete scan (ip=1, vals=23, "data NO").
  // Stability is judged on the extract WITHOUT such fields.
  const VOLATILE = /\b(time|date|clock|now)\b(?!\s*zone)/i;
  // Ticks (one per second) without any change in the stable part before the result is delivered:
  // quickly when the address is known, patiently when it is missing (the page may still be asking).
  const SETTLED_WITH_IP = 4;
  const SETTLED_WITHOUT_IP = 12;
  // Hard stop, whatever still changes: well inside the app's own watchdog (90 s) even after a slow load.
  const DELIVER_BY = 50;

  // What this page's JavaScript says about time: the thing a detector compares with the IP's
  // time zone. Read here, in the page's own engine, so it is what a site would read.
  function jsTime() {
    const d = new Date();
    let tz = "";
    try { tz = Intl.DateTimeFormat().resolvedOptions().timeZone || ""; } catch (e) { /* ignore */ }
    return { tz: tz, offset: -d.getTimezoneOffset(), epoch: d.getTime(), text: String(d) };
  }

  // What the page's own JavaScript reads as the browser's identity.
  function navInfo() {
    const n = navigator;
    return { ua: String(n.userAgent || ""), platform: String(n.platform || ""), oscpu: String(n.oscpu || ""), appVersion: String(n.appVersion || "") };
  }

  function signature(r) {
    const sections = {};
    for (const n of Object.keys(r.sections || {})) {
      const kept = {};
      for (const k of Object.keys(r.sections[n])) if (!VOLATILE.test(k)) kept[k] = r.sections[n][k];
      sections[n] = kept;
    }
    return JSON.stringify({ summary: r.summary, sections });
  }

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
    let filled = 0;
    for (const n of names) for (const k of Object.keys(sec[n])) if (sec[n][k]) filled++;
    // sections that fill in on scrolling are asked for: harmless where the tab is visible
    if (tries < 25) { try { window.scrollTo(0, (document.body.scrollHeight || 0) * ((tries % 5) / 5)); } catch (e) { /* ignore */ } }
    setTitle(P0 + "sections=" + names.length + " ip=" + (s.ip ? 1 : 0) + " auth=" + (s.authenticity ? 1 : 0) + " vals=" + filled +
      " [" + names.join("|").slice(0, 60) + "]" + (!s.ip && tries > 8 ? " head=" + (r.head || []).join("/").slice(0, 70) : ""));

    // The address is the one thing the page may never show (its own lookup can fail through a
    // slow proxy) while everything else is there: that is delivered as a partial result.
    const core = s.authenticity && sec["Software"] && sec["Hardware"] && sec["IP address"];
    if (!core) return;
    const sig = signature(r);
    if (sig === last) stable++; else { stable = 0; last = sig; }
    const settled = stable >= (s.ip ? SETTLED_WITH_IP : SETTLED_WITHOUT_IP);
    if (settled || tries >= DELIVER_BY) {
      if (!s.ip) r.partial = ["ip"];
      r.jsTime = jsTime();
      r.nav = navInfo();
      const json = JSON.stringify(r);
      payload = toBase64(json);
      setTitle(P1 + payload);
      try { browser.runtime.sendMessage({ type: "niraex.check.result", result: r, url: location.href }); } catch (e) { /* ignore */ }
    }
  }, 1000);
})();
