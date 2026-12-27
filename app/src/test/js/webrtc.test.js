// Run by hand: node app/src/test/js/webrtc.test.js (a fake engine stands in for Gecko).
const assert = require('assert');
const mod = require(require('path').join(__dirname, '../../main/assets/extensions/niraex-identity/webrtc.js'));

class IceEvent extends Event { constructor(t, i) { super(t); this.candidate = i && i.candidate || null; } }
const real = (e) => { e.__real = true; return e; };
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
        this.dispatchEvent(real(new IceEvent("icecandidate", { candidate: new IceCandidate({ candidate: "candidate:0 1 UDP 2122252543 192.168.1.77 50000 typ host" }) })));
        this.dispatchEvent(real(new IceEvent("icecandidate", { candidate: new IceCandidate({ candidate: "candidate:9 1 UDP 41885439 203.0.113.99 3478 typ relay raddr 0.0.0.0 rport 0" }) })));
        this._g = "complete"; this.dispatchEvent(new Event("icegatheringstatechange"));
        this.dispatchEvent(real(new IceEvent("icecandidate", { candidate: null })));
      }, 5);
      return Promise.resolve();
    }
    // Gecko: the handler property is called for the engine's own events only, not for script-made ones
    set onicecandidate(fn) { this._h = fn; if (!this._hReg) { this._hReg = true; this.addEventListener('icecandidate', (e) => { if (e.__real && this._h) this._h(e); }); } }
    get onicecandidate() { return this._h || null; }
    static generateCertificate() { return "cert"; }
  }
  NativePC.created = 0;
  const win = new EventTarget();
  Object.assign(win, { CustomEvent, RTCPeerConnection: NativePC, RTCIceCandidate: IceCandidate, RTCPeerConnectionIceEvent: IceEvent, RTCSessionDescription: SessionDescription, Event, EventTarget, setTimeout, crypto: globalThis.crypto });
  return { win, NativePC };
}

async function scenario(config, delayConfig, iceServers) {
  const { win, NativePC } = makeWindow();
  const stages = {};
  mod.install(win, (stage, detail) => { stages[stage] = detail; });
  const send = () => win.dispatchEvent(new CustomEvent("niraex:identity", { detail: JSON.stringify(config) }));
  if (!delayConfig) send();
  const pc = new win.RTCPeerConnection(iceServers === undefined ? { iceServers: [{ urls: 'stun:stun.l.google.com:19302' }] } : iceServers);
  assert(pc instanceof NativePC, "instanceof still holds");
  assert.strictEqual(win.RTCPeerConnection.name, "RTCPeerConnection");
  assert.strictEqual(win.RTCPeerConnection.generateCertificate(), "cert");
  const seen = []; let states = [];
  pc.onicecandidate = (e) => seen.push(e.candidate && e.candidate.candidate);
  pc.addEventListener("icegatheringstatechange", () => states.push(pc.iceGatheringState));
  await pc.setLocalDescription();
  if (delayConfig) setTimeout(send, 50);
  const t0 = Date.now(); await new Promise((r) => setTimeout(r, 700));
  return { seen, states, pc, stages };
}

(async () => {
  // replace mode with a known address
  let r = await scenario({ webrtc: { mode: "replace", ip: "198.51.100.7" } });
  const text = r.seen.join("\n");
  assert(!text.includes("192.168.1.77"), "real host address hidden:\n" + text);
  assert(r.seen.some((c) => c && /typ host/.test(c) && /[0-9a-f-]{36}\.local/.test(c)), "masked host candidate");
  assert(r.seen.some((c) => c && /198\.51\.100\.7 \d+ typ srflx/.test(c)), "exit address as srflx");
  assert(r.stages.installed !== undefined && r.stages.ctor !== undefined && r.stages.begin !== undefined && /srflx 2/.test(r.stages.emitted) && /replace ip/.test(r.stages.config), "status stages: " + JSON.stringify(r.stages));
  assert.strictEqual(r.seen[r.seen.length - 1], null, "ends with the null candidate");
  assert.strictEqual(r.pc.iceGatheringState, "complete");
  assert.strictEqual(r.states[r.states.length - 1], "complete");
  const sdp = r.pc.localDescription.sdp;
  assert(/c=IN IP4 198\.51\.100\.7/.test(sdp) && /a=candidate:1 1 UDP 1686052607 198\.51\.100\.7/.test(sdp) && /a=end-of-candidates/.test(sdp), "sdp patched\n" + sdp);
  console.log("replace ok:", r.seen.length, "events");

  // a TURN server in the page's config: the real relay candidate still reaches it
  r = await scenario({ webrtc: { mode: "replace", ip: "198.51.100.7" } }, false, { iceServers: [{ urls: ["stun:stun.cloudflare.com:3478", "turn:turn.example.org:3478"] }] });
  assert(r.seen.some((c) => c && /203\.0\.113\.99 .* typ relay/.test(c)), "relay passes through\n" + r.seen.join("\n"));
  assert(!r.seen.join().includes("192.168.1.77"));
  console.log("turn ok");

  // no STUN server named: a real browser has no server-reflexive candidate, and neither do we
  r = await scenario({ webrtc: { mode: "replace", ip: "198.51.100.7" } }, false, {});
  assert(!r.seen.join().includes("srflx") && r.seen.some((c) => c && /typ host/.test(c)) && r.seen[r.seen.length - 1] === null, "no stun, no srflx\n" + r.seen.join("\n"));
  console.log("no stun ok");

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
  assert.strictEqual(mod.candidateLines("198.51.100.7", true, globalThis).length, 2);
  assert.strictEqual(mod.candidateLines("198.51.100.7", false, globalThis).length, 1);
  assert.strictEqual(mod.candidateLines("", true, globalThis).length, 1);
  assert.deepStrictEqual(mod.serversOf([{ iceServers: [{ urls: "stun:stun.l.google.com:19302" }, { urls: ["turn:t.example.org:3478?transport=tcp"] }] }]), { stun: "stun.l.google.com", turn: true });
  assert.deepStrictEqual(mod.serversOf([]), { stun: "", turn: false });
  const rtt = mod.rttFor("stun.l.google.com"); assert(rtt >= 60 && rtt <= 220, "rtt " + rtt);
  console.log("all ok");
  process.exit(0);
})().catch((e) => { console.error("FAIL", e); process.exit(1); });
