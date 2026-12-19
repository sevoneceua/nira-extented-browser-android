// Run by hand: node app/src/test/js/webrtc.test.js (a fake engine stands in for Gecko).
const assert = require('assert');
const mod = require(require('path').join(__dirname, '../../main/assets/extensions/niraex-identity/webrtc.js'));

class IceEvent extends Event { constructor(t, i) { super(t); this.candidate = i && i.candidate || null; } }
class IceCandidate { constructor(i) { Object.assign(this, i); } }
class SessionDescription { constructor(i) { Object.assign(this, i); } }

function makeWindow() {
  const sdp = "v=0\r\no=- 1 1 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\nc=IN IP4 0.0.0.0\r\na=mid:0\r\na=sctp-port:5000\r\n";
  class NativePC extends EventTarget {
    constructor() { super(); this._g = "new"; this._sdp = null; NativePC.created++; }
    get iceGatheringState() { return this._g; }
    get localDescription() { return this._sdp ? { type: "offer", sdp: this._sdp } : null; }
    get currentLocalDescription() { return null; }
    get pendingLocalDescription() { return this._sdp ? { type: "offer", sdp: this._sdp } : null; }
    setLocalDescription() {
      this._sdp = sdp;
      // what the engine really does: gathers, and (leaky case) finds a real host address
      setTimeout(() => {
        this._g = "gathering"; this.dispatchEvent(new Event("icegatheringstatechange"));
        this.dispatchEvent(new IceEvent("icecandidate", { candidate: new IceCandidate({ candidate: "candidate:0 1 UDP 2122252543 192.168.1.77 50000 typ host" }) }));
        this.dispatchEvent(new IceEvent("icecandidate", { candidate: new IceCandidate({ candidate: "candidate:9 1 UDP 41885439 203.0.113.99 3478 typ relay raddr 0.0.0.0 rport 0" }) }));
        this._g = "complete"; this.dispatchEvent(new Event("icegatheringstatechange"));
        this.dispatchEvent(new IceEvent("icecandidate", { candidate: null }));
      }, 5);
      return Promise.resolve();
    }
    set onicecandidate(fn) { this.addEventListener('icecandidate', fn); }
    static generateCertificate() { return "cert"; }
  }
  NativePC.created = 0;
  const win = new EventTarget();
  Object.assign(win, { RTCPeerConnection: NativePC, RTCIceCandidate: IceCandidate, RTCPeerConnectionIceEvent: IceEvent, RTCSessionDescription: SessionDescription, Event, EventTarget, setTimeout, crypto: globalThis.crypto });
  return { win, NativePC };
}

async function scenario(config, delayConfig) {
  const { win, NativePC } = makeWindow();
  mod.install(win);
  const send = () => win.dispatchEvent(new CustomEvent("niraex:identity", { detail: JSON.stringify(config) }));
  if (!delayConfig) send();
  const pc = new win.RTCPeerConnection();
  assert(pc instanceof NativePC, "instanceof still holds");
  assert.strictEqual(win.RTCPeerConnection.name, "RTCPeerConnection");
  assert.strictEqual(win.RTCPeerConnection.generateCertificate(), "cert");
  const seen = []; let states = [];
  pc.onicecandidate = (e) => seen.push(e.candidate && e.candidate.candidate);
  pc.addEventListener("icegatheringstatechange", () => states.push(pc.iceGatheringState));
  await pc.setLocalDescription();
  if (delayConfig) setTimeout(send, 50);
  await new Promise((r) => setTimeout(r, 400));
  return { seen, states, pc };
}

(async () => {
  // replace mode with a known address
  let r = await scenario({ webrtc: { mode: "replace", ip: "198.51.100.7" } });
  const text = r.seen.join("\n");
  assert(!text.includes("192.168.1.77"), "real host address hidden:\n" + text);
  assert(r.seen.some((c) => c && /typ host/.test(c) && /[0-9a-f-]{36}\.local/.test(c)), "masked host candidate");
  assert(r.seen.some((c) => c && /198\.51\.100\.7 \d+ typ srflx/.test(c)), "exit address as srflx");
  assert(r.seen.some((c) => c && /203\.0\.113\.99 .* typ relay/.test(c)), "relay passes through");
  assert.strictEqual(r.seen[r.seen.length - 1], null, "ends with the null candidate");
  assert.strictEqual(r.pc.iceGatheringState, "complete");
  assert.strictEqual(r.states[r.states.length - 1], "complete");
  const sdp = r.pc.localDescription.sdp;
  assert(/c=IN IP4 198\.51\.100\.7/.test(sdp) && /a=candidate:1 1 UDP 1686052607 198\.51\.100\.7/.test(sdp) && /a=end-of-candidates/.test(sdp), "sdp patched\n" + sdp);
  console.log("replace ok:", r.seen.length, "events");

  // config arrives after the page already started
  r = await scenario({ webrtc: { mode: "replace", ip: "198.51.100.8" } }, true);
  assert(r.seen.some((c) => c && /198\.51\.100\.8/.test(c)) && !r.seen.join().includes("192.168.1.77"), "late config\n" + r.seen.join("\n"));
  console.log("late config ok");

  // unknown address: no srflx, never the real one
  r = await scenario({ webrtc: { mode: "replace", ip: "" } });
  assert(!r.seen.join().includes("srflx") && !r.seen.join().includes("192.168.1.77"), "no address, no leak");
  console.log("no ip ok");

  // real mode passes everything through untouched
  r = await scenario({ webrtc: { mode: "real", ip: "" } });
  assert(r.seen.join().includes("192.168.1.77"), "real mode keeps the engine's own candidates");
  console.log("real mode ok");

  // pure helpers
  const lines = mod.candidateLines("198.51.100.7", globalThis);
  assert.strictEqual(lines.length, 2);
  assert.strictEqual(mod.candidateLines("", globalThis).length, 1);
  console.log("all ok");
  process.exit(0);
})().catch((e) => { console.error("FAIL", e); process.exit(1); });
