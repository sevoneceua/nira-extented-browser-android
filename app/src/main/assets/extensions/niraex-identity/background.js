// Holds the profile's configuration, pushed by the app over the native port, and hands it to the
// content scripts. Nothing is cached across runs: a profile whose address changed must not show the
// old one, so until the app has answered the config is simply "not known" (the page side then
// shows no address at all rather than a stale one).
let config = null;
let port = null;

function connect() {
  try {
    const p = browser.runtime.connectNative("niraex.identity");
    p.onMessage.addListener((msg) => {
      if (msg && msg.type === "config") {
        config = msg;
        broadcast();
      }
    });
    p.onDisconnect.addListener(() => { if (port === p) port = null; });
    port = p;
  } catch (e) {
    port = null;
  }
}

function broadcast() {
  // tabs already open get the new value; new ones ask when their script starts
  browser.tabs.query({}).then((tabs) => {
    for (const t of tabs) {
      browser.tabs.sendMessage(t.id, { type: "niraex.identity.config", config: config }).catch(() => {});
    }
  }).catch(() => {});
}

connect();
setInterval(() => { if (!port) connect(); }, 1000);

browser.runtime.onMessage.addListener((msg) => {
  if (msg && msg.type === "niraex.identity.get") return Promise.resolve(config);
  if (msg && msg.type === "niraex.identity.status") {
    // what the page-world script did, for the app to show
    if (port) { try { port.postMessage({ type: "status", stage: msg.stage, detail: msg.detail || "" }); } catch (e) { /* ignore */ } }
    return undefined;
  }
  return undefined;
});
