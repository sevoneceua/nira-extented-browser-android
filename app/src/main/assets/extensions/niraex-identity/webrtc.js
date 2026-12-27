// Page-world script ("world": "MAIN", or injected as a web-accessible script when that did not
// happen): runs before the page's own scripts.
//
// WebRTC can tell a site the device's real address (over UDP, around any proxy). The engine is
// told not to gather one (see WebRtcPolicy.kt: no local addresses, one address, only through the
// proxy), so nothing real can come out. What is left is a page that, finding no address at all,
// can tell it is looking at a browser that hides something. In "replace" mode this script makes up
// what an ordinary browser behind this proxy shows: a local candidate with a masked (.local) name
// and, when the page names a STUN server, a server-reflexive candidate carrying the proxy's exit
// address - after a delay like the round trip to that server.
//
// Real events are hidden from the page except relay candidates (the address of a TURN server, not
// the device's), so a call that works through the proxy still can.
//
// Every stage is reported (a DOM event the isolated script relays to the app), so the profile
// card can say whether this script runs and where it stopped.
(function (root) {
  "use strict";

  const EVENT = "niraex:identity";
  const NEED = "niraex:identity-need";
  const STATUS = "niraex:identity-status";
  const MARK = "data-niraex-id";

  function rnd(min, max) { return min + Math.floor(Math.random() * (max - min + 1)); }

  function mdnsName(win) {
    try {
      if (win.crypto && typeof win.crypto.randomUUID === "function") return win.crypto.randomUUID() + ".local";
    } catch (e) { /* fall through */ }
    const h = () => rnd(0, 0xffff).toString(16).padStart(4, "0");
    return h() + h() + "-" + h() + "-4" + h().slice(1) + "-a" + h().slice(1) + "-" + h() + h() + h() + ".local";
  }

  // The candidate lines an ordinary Firefox gives with masked local addresses behind a NAT.
  // The server-reflexive one only when the page asked for a STUN server (as a real browser).
  function candidateLines(ip, withReflexive, win) {
    const lines = ["candidate:0 1 UDP 2122252543 " + mdnsName(win) + " " + rnd(32768, 60999) + " typ host"];
    if (ip && withReflexive) {
      lines.push("candidate:1 1 UDP 1686052607 " + ip + " " + rnd(32768, 60999) + " typ srflx raddr 0.0.0.0 rport 0");
    }
    return lines;
  }

  // What the page asked for: the host of its first STUN server, and whether it named a TURN one.
  function serversOf(args) {
    const out = { stun: "", turn: false };
    try {
      const list = args && args[0] && Array.isArray(args[0].iceServers) ? args[0].iceServers : [];
      for (const s of list) {
        const urls = [].concat((s && (s.urls || s.url)) || []);
        for (const u of urls) {
          const m = /^(stuns?|turns?):(\[[^\]]+\]|[^?:\/]+)/i.exec(String(u));
          if (!m) continue;
          if (/^stun/i.test(m[1])) { if (!out.stun) out.stun = m[2]; } else { out.turn = true; }
        }
      }
    } catch (e) { /* no servers */ }
    return out;
  }

  // A stable round-trip time per server name (70-210 ms), as a real server would show.
  function rttFor(host) {
    let h = 0;
    for (let i = 0; i < host.length; i++) h = (h * 31 + host.charCodeAt(i)) >>> 0;
    return 70 + (h % 141) + rnd(-10, 10);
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
    return out.join("\r\n");
  }

  function install(win, reportFn) {
    const sent = {};
    function report(stage, detail) {
      if (sent[stage]) return;
      sent[stage] = true;
      try {
        if (reportFn) { reportFn(stage, detail || ""); return; }
        win.dispatchEvent(new win.CustomEvent(STATUS, { detail: JSON.stringify({ stage: stage, detail: detail || "" }) }));
      } catch (e) { /* reporting must never break the page */ }
    }

    try {
      const NativePC = win.RTCPeerConnection;
      if (typeof NativePC !== "function") { report("absent"); return; } // WebRTC off (mode "disabled")

      let cfg = null;
      const waiting = [];
      const states = new WeakMap();
      const ours = new WeakSet();

      function setConfig(c) {
        cfg = c;
        report("config", (c && c.webrtc ? c.webrtc.mode : "?") + (c && c.webrtc && c.webrtc.ip ? " ip" : " no-ip"));
        waiting.splice(0).forEach((f) => { try { f(); } catch (e) { report("error", "config: " + e); } });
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
        // the isolated script is asked, and gives up waiting soon: a page must not hang on us
        try { win.dispatchEvent(new win.CustomEvent(NEED)); } catch (e) { /* ignore */ }
        win.setTimeout(() => { if (!cfg) setConfig({ webrtc: { mode: "replace", ip: "" } }); }, 1200);
      }

      const proto = NativePC.prototype;
      const addListener = win.EventTarget.prototype.addEventListener;
      const dispatch = win.EventTarget.prototype.dispatchEvent;
      const gatherDesc = Object.getOwnPropertyDescriptor(proto, "iceGatheringState");
      const origSetLocal = proto.setLocalDescription;

      function nativeGathering(pc) { try { return gatherDesc.get.call(pc); } catch (e) { return "new"; } }
      function fire(pc, ev) { ours.add(ev); dispatch.call(pc, ev); }
      function guarded(fn) { return function () { try { fn(); } catch (e) { report("error", String(e && e.message || e)); } }; }

      function finish(pc, st) {
        if (st.done) return;
        st.done = true;
        st.gathering = "complete";
        fire(pc, new win.RTCPeerConnectionIceEvent("icecandidate", { candidate: null }));
        fire(pc, new win.Event("icegatheringstatechange"));
      }

      function maybeFinish(pc, st) {
        if (!st.emitted) return;
        // with a TURN server the real relay candidates are worth waiting for; without, nothing else will come
        if (!st.turn || st.realComplete || nativeGathering(pc) === "complete") finish(pc, st);
      }

      function begin(pc, st) {
        if (st.started || !active()) return;
        st.started = true;
        report("begin");
        whenKnown(guarded(() => {
          if (!active()) { st.started = false; st.passThrough = true; return; }
          st.gathering = "gathering";
          fire(pc, new win.Event("icegatheringstatechange"));
          const ip = exitIp();
          st.ip = ip;
          st.lines = candidateLines(ip, !!st.stun, win);
          let mid = "0";
          try {
            const d = pc.localDescription;
            const m = d && /a=mid:(\S+)/.exec(d.sdp);
            if (m) mid = m[1];
          } catch (e) { /* ignore */ }
          const rtt = st.stun ? rttFor(st.stun) : 0;
          st.lines.forEach((line, i) => {
            const delay = i === 0 ? rnd(6, 16) : rtt;
            win.setTimeout(guarded(() => {
              fire(pc, new win.RTCPeerConnectionIceEvent("icecandidate", {
                candidate: new win.RTCIceCandidate({ candidate: line, sdpMid: mid, sdpMLineIndex: 0 }),
              }));
              if (i === st.lines.length - 1) {
                st.emitted = true;
                report("emitted", (ip && st.stun ? "srflx " : "host-only ") + st.lines.length);
                win.setTimeout(guarded(() => maybeFinish(pc, st)), rnd(4, 14));
              }
            }), delay);
          });
          // gathering that never completes for real still ends for the page
          win.setTimeout(guarded(() => finish(pc, st)), Math.max(2500, rtt + 1500));
        }));
      }

      function track(pc, args) {
        const wanted = serversOf(args);
        const st = {
          started: false, done: false, emitted: false, realComplete: false, gathering: "new",
          lines: [], ip: "", passThrough: false, stun: wanted.stun, turn: wanted.turn,
          handlers: {}, forwarding: {},
        };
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
        try { track(pc, arguments); report("ctor"); } catch (e) { report("error", "track: " + e); }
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

      // Gecko calls an event-handler property (pc.onicecandidate = fn) only for events the engine
      // itself fires; a script-made event reaches addEventListener listeners but not that property
      // (found by running this in Firefox). Pages use both, so the two properties the made-up events
      // go through are served by a listener: the handler is kept here and forwarded to.
      for (const evName of ["icecandidate", "icegatheringstatechange"]) {
        const prop = "on" + evName;
        const d = Object.getOwnPropertyDescriptor(proto, prop);
        Object.defineProperty(proto, prop, {
          configurable: true,
          enumerable: true,
          get: function () {
            const st = states.get(this);
            if (!st) return d && d.get ? d.get.call(this) : null;
            return st.handlers[evName] || null;
          },
          set: function (fn) {
            const st = states.get(this);
            if (!st) { if (d && d.set) d.set.call(this, fn); return; }
            st.handlers[evName] = (typeof fn === "function") ? fn : null;
            if (!st.forwarding[evName]) {
              st.forwarding[evName] = true;
              // added now, so after the listeners registered by track(): like a native handler
              addListener.call(this, evName, (ev) => {
                const h = st.handlers[evName];
                if (typeof h === "function") {
                  try { h.call(this, ev); } catch (e) { win.setTimeout(() => { throw e; }, 0); }
                }
              });
            }
          },
        });
      }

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

      // tell the isolated script that this one runs (it injects a copy otherwise), and ask for the config
      try {
        if (win.document && win.document.documentElement) win.document.documentElement.setAttribute(MARK, "1");
      } catch (e) { /* ignore */ }
      report("installed");
      try { win.dispatchEvent(new win.CustomEvent(NEED)); } catch (e) { /* ignore */ }
    } catch (e) {
      report("error", "install: " + String(e && e.message || e));
    }
  }

  if (typeof module !== "undefined" && module.exports) {
    module.exports = { install: install, candidateLines: candidateLines, patchSdp: patchSdp, serversOf: serversOf, rttFor: rttFor };
  } else {
    // a second copy (the fallback injection after the manifest one) must not wrap the wrapper
    const ran = Symbol.for("niraex.identity.ran");
    if (!root[ran]) {
      try { Object.defineProperty(root, ran, { value: true, enumerable: false }); } catch (e) { /* ignore */ }
      install(root);
    }
  }
})(typeof window !== "undefined" ? window : globalThis);
