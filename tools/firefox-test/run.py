#!/usr/bin/env python3
"""Runs the niraex-identity extension in a real (desktop) Firefox and prints what test pages see.

The app's engine is Gecko, so this catches what a fake engine cannot: for example that Gecko calls
`pc.onicecandidate = fn` only for the engine's own events (found this way in 1.12).

Setup (once):  micromamba create -n ff -c conda-forge firefox geckodriver python=3.12 selenium
Run:           FIREFOX_ENV=/path/to/envs/ff python3 tools/firefox-test/run.py [ext|noext] [page.html]
Pages: stun-probe.html (like the testmuai test), sdp-and-timing.html, handlers.html.
The desktop Firefox has no app behind the native port, so the config is fixed (replace, 198.51.100.7).
"""
import http.server, json, os, shutil, socketserver, sys, tempfile, threading, time
from selenium import webdriver
from selenium.webdriver.firefox.options import Options
from selenium.webdriver.firefox.service import Service

HERE = os.path.dirname(os.path.abspath(__file__))
ENV = os.environ.get("FIREFOX_ENV", "/tmp/mm/root/envs/ff")
EXT_SRC = os.path.join(HERE, "../../app/src/main/assets/extensions/niraex-identity")
mode = sys.argv[1] if len(sys.argv) > 1 else "ext"
page = sys.argv[2] if len(sys.argv) > 2 else "stun-probe.html"

tmp = tempfile.mkdtemp()
ext = os.path.join(tmp, "ext")
shutil.copytree(EXT_SRC, ext)
bg = open(os.path.join(ext, "background.js"), encoding="utf-8").read()
bg = bg.replace("let config = null;", 'let config = {type:"config", webrtc:{mode:"replace", ip:"198.51.100.7"}};', 1)
bg = bg.replace('connect();\nsetInterval(() => { if (!port) connect(); }, 1000);', "")
open(os.path.join(ext, "background.js"), "w", encoding="utf-8").write(bg)
mf = json.load(open(os.path.join(ext, "manifest.json"), encoding="utf-8"))
mf["permissions"] = [p for p in mf["permissions"] if p != "geckoViewAddons"]
json.dump(mf, open(os.path.join(ext, "manifest.json"), "w", encoding="utf-8"))

os.chdir(HERE)
class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
socketserver.TCPServer.allow_reuse_address = True
srv = socketserver.TCPServer(("127.0.0.1", 0), Quiet)
threading.Thread(target=srv.serve_forever, daemon=True).start()

o = Options(); o.add_argument("-headless"); o.binary_location = os.path.join(ENV, "bin/firefox")
# the app's WebRTC preferences for "replace", and a dead proxy so that the engine is "behind a proxy"
for k, v in {
    "media.peerconnection.enabled": True, "media.peerconnection.ice.default_address_only": True,
    "media.peerconnection.ice.no_host": True, "media.peerconnection.ice.proxy_only_if_behind_proxy": True,
    "media.peerconnection.ice.obfuscate_host_addresses": True, "network.proxy.type": 1,
    "network.proxy.socks": "127.0.0.1", "network.proxy.socks_port": 19999,
    "network.proxy.no_proxies_on": "localhost, 127.0.0.1",
}.items():
    o.set_preference(k, v)
d = webdriver.Firefox(options=o, service=Service(os.path.join(ENV, "bin/geckodriver")))
try:
    if mode == "ext":
        d.install_addon(ext, temporary=True); time.sleep(2)
    d.get("http://localhost:%d/%s" % (srv.server_address[1], page))
    for _ in range(60):
        if d.execute_script("return !!window.done || (window.result && !!window.result.done)"): break
        time.sleep(1)
    out = d.execute_script("return window.result || window.log")
    print(json.dumps(out, indent=1, ensure_ascii=False)[:6000])
finally:
    d.quit(); srv.shutdown(); shutil.rmtree(tmp, ignore_errors=True)
