// Page-world script ("world": "MAIN"): runs before the page's own scripts.
//
// WebRTC can tell a site the device's real address (over UDP, around any proxy). The engine is
// told not to gather one (see WebRtcPolicy.kt: no local addresses, one address, only through the
// proxy), so nothing real can come out. What is left is a page that, finding no address at all,
// can tell it is looking at a browser that hides something. In "replace" mode this script makes up
// what an ordinary browser behind this proxy shows: a local candidate with a masked (.local) name
// and a server-reflexive candidate carrying the proxy's exit address - the address of the config.
//
// Real events are hidden from the page except relay candidates (the address of a TURN server, not
// the device's), so a call that works through the proxy still can.
(function (root) {
  "use strict";

  const EVENT = "niraex:identity";

  function rnd(min, max) { return min + Math.floor(Math.random() * (max - min + 1)); }

  function mdnsName(win) {
    try {
      if (win.crypto && typeof win.crypto.randomUUID === "function") return win.crypto.randomUUID() + ".local";
    } catch (e) { /* fall through */ }
    const h = () => rnd(0, 0xffff).toString(16).padStart(4, "0");
    return h() + h() + "-" + h() + "-4" + h().slice(1) + "-a" + h().slice(1) + "-" + h() + h() + h() + ".local";
  }

  // The candidate lines an ordinary Firefox gives with masked local addresses behind a NAT.
  function candidateLines(ip, win) {
    const lines = ["candidate:0 1 UDP 2122252543 " + mdnsName(win) + " " + rnd(32768, 60999) + " typ host"];
    if (ip) lines.push("candidate:1 1 UDP 1686052607 " + ip + " " + rnd(32768, 60999) + " typ srflx raddr 0.0.0.0 rport 0");
    return lines;
  }

  // The SDP with the candidates in the first media section (where a bundled session has them)
  // and the default connection address replaced.
  function patchSdp(sdp, lines, ip) {
    const src = String(sdp).split(/\r\n|\n/);
    const out = [];
    let media = 0;
    let flushed = false;
    const flush = () => {
      if (flushed) return;
      flushed = true;
      for (const l of lines) out.push("a=" + l);
      out.push("a=end-of-candidates");
    };
    for (const line of src) {
      if (line.startsWith("m=")) {
        if (media === 1) flush();
        media++;
      }
      if (ip && line === "c=IN IP4 0.0.0.0") { out.push("c=IN IP4 " + ip); continue; }
      if (line === "" && media >= 1 && !flushed && out.length) { flush(); }
      out.push(line);
    }
    if (media >= 1) flush();
    // the split dropped nothing but the final empty element: the SDP ends with CRLF again
    return out.join("\r\n");
  }

  function install(win) {
    const NativePC = win.RTCPeerConnection;
    if (typeof NativePC !== "function") return; // WebRTC absent (mode "disabled"): nothing to do

    let cfg = null;
    const waiting = [];
    const states = new WeakMap();
    const ours = new WeakSet();

    function setConfig(c) {
      cfg = c;
      waiting.splice(0).forEach((f) => { try { f(); } catch (e) { /* ignore */ } });
    }
    win.addEventListener(EVENT, (ev) => {
      try { setConfig(JSON.parse(ev.detail)); } catch (e) { /* ignore */ }
    });

    function mode() { return cfg && cfg.webrtc ? cfg.webrtc.mode : "replace"; } // unknown = the safe one
    function active() { return mode() === "replace"; }
    function exitIp() { return (cfg && cfg.webrtc && cfg.webrtc.ip) || ""; }

    function whenKnown(fn) {
      if (cfg) { fn(); return; }
      waiting.push(fn);
      // no answer from the app: go on without an address rather than wait for ever
      win.setTimeout(() => { if (!cfg) setConfig({ webrtc: { mode: "replace", ip: "" } }); }, 3000);
    }

    const proto = NativePC.prototype;
    const addListener = win.EventTarget.prototype.addEventListener;
    const dispatch = win.EventTarget.prototype.dispatchEvent;
    const gatherDesc = Object.getOwnPropertyDescriptor(proto, "iceGatheringState");
    const origSetLocal = proto.setLocalDescription;

    function nativeGathering(pc) { try { return gatherDesc.get.call(pc); } catch (e) { return "new"; } }

    function fire(pc, ev) { ours.add(ev); dispatch.call(pc, ev); }

    function finish(pc, st) {
      if (st.done) return;
      st.done = true;
      st.gathering = "complete";
      fire(pc, new win.RTCPeerConnectionIceEvent("icecandidate", { candidate: null }));
      fire(pc, new win.Event("icegatheringstatechange"));
    }

    function begin(pc, st) {
      if (st.started || !active()) return;
      st.started = true;
      whenKnown(() => {
        if (!active()) { st.started = false; st.passThrough = true; return; }
        st.gathering = "gathering";
        fire(pc, new win.Event("icegatheringstatechange"));
        const ip = exitIp();
        st.ip = ip;
        st.lines = candidateLines(ip, win);
        let mid = "0";
        try {
          const d = pc.localDescription;
          const m = d && /a=mid:(\S+)/.exec(d.sdp);
          if (m) mid = m[1];
        } catch (e) { /* ignore */ }
        st.lines.forEach((line, i) => {
          win.setTimeout(() => {
            fire(pc, new win.RTCPeerConnectionIceEvent("icecandidate", {
              candidate: new win.RTCIceCandidate({ candidate: line, sdpMid: mid, sdpMLineIndex: 0 }),
            }));
            if (i === st.lines.length - 1) { st.emitted = true; maybeFinish(pc, st); }
          }, 15 * (i + 1));
        });
        // gathering that never completes for real still ends for the page
        win.setTimeout(() => finish(pc, st), 2500);
      });
    }

    function maybeFinish(pc, st) {
      if (st.emitted && (st.realComplete || nativeGathering(pc) === "complete")) finish(pc, st);
    }

    function track(pc) {
      const st = { started: false, done: false, emitted: false, realComplete: false, gathering: "new", lines: [], ip: "", passThrough: false };
      states.set(pc, st);
      // registered first, so these see every real event before any listener of the page
      addListener.call(pc, "icecandidate", (ev) => {
        if (ours.has(ev) || !active() || st.passThrough) return;
        const c = ev.candidate;
        if (c && / typ relay/.test(c.candidate || "")) return; // a TURN server's address: not the device's
        ev.stopImmediatePropagation();
        if (!c) { st.realComplete = true; maybeFinish(pc, st); }
      });
      addListener.call(pc, "icegatheringstatechange", (ev) => {
        if (ours.has(ev) || !active() || st.passThrough) return;
        ev.stopImmediatePropagation();
        if (nativeGathering(pc) === "complete") { st.realComplete = true; maybeFinish(pc, st); }
      });
    }

    function Wrapped() {
      const pc = Reflect.construct(NativePC, arguments, new.target || Wrapped);
      try { track(pc); } catch (e) { /* the engine's own behaviour, which is already leak-free */ }
      return pc;
    }
    Wrapped.prototype = proto;
    // as for the native constructor: Object.getPrototypeOf(RTCPeerConnection) is EventTarget
    Object.setPrototypeOf(Wrapped, Object.getPrototypeOf(NativePC));
    Object.defineProperty(Wrapped, "name", { value: "RTCPeerConnection" });
    Object.defineProperty(Wrapped, "length", { value: 0 });
    for (const key of Object.getOwnPropertyNames(NativePC)) {
      if (key === "prototype" || key === "name" || key === "length") continue;
      try { Object.defineProperty(Wrapped, key, Object.getOwnPropertyDescriptor(NativePC, key)); } catch (e) { /* ignore */ }
    }
    Wrapped.toString = function () { return "function RTCPeerConnection() {\n    [native code]\n}"; };

    proto.setLocalDescription = function () {
      const result = origSetLocal.apply(this, arguments);
      const st = states.get(this);
      if (st) {
        Promise.resolve(result).then(() => begin(this, st), () => {});
      }
      return result;
    };

    Object.defineProperty(proto, "iceGatheringState", {
      configurable: true,
      enumerable: true,
      get: function () {
        const st = states.get(this);
        if (st && active() && !st.passThrough && st.started) return st.gathering;
        return gatherDesc.get.call(this);
      },
    });

    for (const prop of ["localDescription", "currentLocalDescription", "pendingLocalDescription"]) {
      const d = Object.getOwnPropertyDescriptor(proto, prop);
      if (!d || !d.get) continue;
      Object.defineProperty(proto, prop, {
        configurable: true,
        enumerable: true,
        get: function () {
          const real = d.get.call(this);
          const st = states.get(this);
          if (!real || !st || !st.done || !active() || st.passThrough) return real;
          return new win.RTCSessionDescription({ type: real.type, sdp: patchSdp(real.sdp, st.lines, st.ip) });
        },
      });
    }

    Object.defineProperty(proto, "constructor", { value: Wrapped, writable: true, configurable: true, enumerable: false });
    for (const name of ["RTCPeerConnection", "webkitRTCPeerConnection", "mozRTCPeerConnection"]) {
      if (name === "RTCPeerConnection" || win[name]) {
        Object.defineProperty(win, name, { value: Wrapped, writable: true, configurable: true, enumerable: false });
      }
    }
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = { install: install, candidateLines: candidateLines, patchSdp: patchSdp };
  } else {
    install(root);
  }
})(typeof window !== "undefined" ? window : globalThis);
