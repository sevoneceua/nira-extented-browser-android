// Relays the extracted result from the content script to the app (native messaging port).
// The channel is (re)opened until the app answers, and the result is queued meanwhile.
let port = null;
let pending = null;

function connect() {
  try {
    const p = browser.runtime.connectNative("niraex.check");
    p.onDisconnect.addListener(() => { if (port === p) port = null; });
    port = p;
  } catch (e) {
    port = null;
  }
}

function flush() {
  if (!pending || !port) return;
  try {
    port.postMessage(pending);
    pending = null;
  } catch (e) {
    port = null;
  }
}

connect();
setInterval(() => {
  if (!port) connect();
  flush();
}, 1000);

browser.runtime.onMessage.addListener((msg) => {
  if (!msg || msg.type !== "niraex.check.result") return;
  pending = msg;
  if (!port) connect();
  flush();
});
