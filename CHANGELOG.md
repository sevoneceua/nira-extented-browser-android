# Changelog

Release notes for NiraEx. Every published version has a `## <version>` section here; the release
workflow uses it as the GitHub Release description and fails if it is missing.

## 1.2

### Fixed
- **"Add current network" said the name could not be read although Location was allowed.** The app
  did not declare the ordinary permissions `ACCESS_WIFI_STATE` and `ACCESS_NETWORK_STATE`, which
  reading a Wi-Fi name and watching the network need; the error was swallowed and reported as an
  unreadable name. Both are declared now. The name is also read the way Android 12+ wants (a network
  callback that may see location-sensitive fields), with the old call as a fallback, and when it still
  cannot be read, the message says why: only approximate location granted, Location switched off in
  the quick settings, no Wi-Fi connected, an unknown name from Android (with the raw values).
- **A profile limited to some Wi-Fi networks could leave them through mobile data.** An allowed
  Wi-Fi without internet makes Android send the traffic through mobile data. The profile is now
  blocked while the phone's default network is mobile data, with its own message on the blocking
  page. The gateway also checks the network again once an upstream connection is made, so a
  connection started just before the network changed is closed too.

### Added
- **"Choose from nearby networks"** in the Wi-Fi settings of a profile: the networks in range from the
  phone's last scan, tap to allow. (A normal app cannot read the phone's list of saved networks;
  Android closed that in version 10 - see TODO.)
- A hint in the proxy section: a proxy is optional (a profile can work without one, e.g. only on
  selected Wi-Fi networks).

## 1.13

### Fixed
- **The Info page existed but was not in the profile's tab list** ("typing `about:info` shows it,
  but the first tab is again the old page after switching"). The tab list of a profile shows only
  the tabs of that profile's container (`contextId`), and the Info tab was created in the container
  the profile object names, which can differ from the one the profile's other tabs are in; such a
  tab is in the store, selectable by typing its address, and invisible in the list. The Info tab is
  now created in the container the other tabs are in (the most common one), and an Info tab found in
  another container is replaced (and selected again if it was selected). The "Info page rules" line
  shows the containers involved.

## 1.12

### Fixed
- **WebRTC substitution did not reach the page: the testmuai test still hung ("Gathering ICE
  candidates", every STUN server "timed out") although the script ran.** Found by running the
  extension in a real Firefox (162): Gecko calls an event-handler *property* (`pc.onicecandidate =
  fn`) only for events the engine fires itself, never for script-made ones; `addEventListener`
  listeners do get them. The made-up candidates therefore reached nobody that used the property,
  which most pages and detectors do. The two handler properties (`onicecandidate`,
  `onicegatheringstatechange`) are now served by a forwarding listener. In the same Firefox the
  probe page of the test now gets 4 of 4 STUN servers answered in 126-213 ms with the proxy's
  address, a masked local candidate, a patched session description (connection address and
  candidates), a gathering that ends after about 0.2 s, no server-reflexive candidate when the
  page names no STUN server, and `instanceof RTCPeerConnection` intact.
- **The Info page did not come back in a profile whose saved tabs could not be restored.** The
  rules that create and guard it were switched on after the restore in the same step, so an
  exception in the restore (a damaged session file) skipped them for good, and nothing created the
  page at any later start. The restore is now guarded, and the rules go on in every case; typing
  `about:info` also switches them on and creates the page when it is missing. If the page still
  cannot be shown, the reason is shown on screen instead of nothing.

### Added
- The profile card has an "Info page rules" line (rules on/off, where the Info page is among the
  tabs, the last events: created, moved, duplicate removed, restore failed).
- `tools/firefox-test`: runs the extension in a real desktop Firefox against test pages (setup in
  the file's header), so engine behaviour is checked against Gecko and not against a fake.
- The Node test's fake engine now has Gecko's handler-property behaviour, so it fails on the bug
  above.

## 1.11

### Fixed
- **WebRTC tests hung ("Gathering ICE candidates", every STUN server "timed out")** on a profile
  with a proxy, where an ordinary browser answers within a fraction of a second. The page-side
  script is reworked to behave like the browser it imitates, and made observable:
  - a masked local candidate comes at once; the server-reflexive one (the proxy's exit address) only
    when the page names a STUN server, after a delay like the round trip to that server (70-210 ms,
    stable per server) - not instantly, and not when there is no server to ask;
  - gathering ends right after the last candidate; it waits for the real events only when the page
    gave a TURN server (whose relay candidates are real);
  - if the config from the app is late, the script asks for it and gives up waiting after 1.2 s
    (it was 3 s) instead of holding the page;
  - **if the manifest's page-world injection did not happen, a copy of the script is injected into
    the page** (a web-accessible script, exempt from the page's CSP);
  - every stage (installed, config received, gathering began, candidates delivered, errors) is
    reported to the app. The profile card has a "WebRTC script" line and the check a "WebRTC
    substitution script" row that say whether the script runs on pages and where it stopped.

## 1.1

### Added
- **A profile can be limited to some Wi-Fi networks.** New profile setting "Work only on selected
  Wi-Fi networks" with a list of network names (typed, or "Add current network"). Off by default:
  then the profile works on any network. Independent of the proxy: a profile may have a proxy, a
  Wi-Fi limit, both or neither.
  - On any other network, or without Wi-Fi, the connections that are open are cut and every new one
    is refused by the profile's gateway, and a page covers the browser saying why, with buttons for
    the Wi-Fi settings and the profile list. Back on an allowed network, the page that failed is
    reloaded.
  - It fails closed: until the first answer about the network, and whenever the network's name
    cannot be read (no Location permission, or Location off), the profile is blocked. Reading a
    Wi-Fi name needs the Location permission; "Add current network" asks for it.
  - A profile without proxies but with a Wi-Fi limit goes through its gateway too (directly), which
    is what lets it refuse and cut; its WebRTC is kept behind the gateway as well.
  - The profile card shows the allowed networks and whether the profile is connected or blocked now.

## 1.0

### Added
- **WebRTC shows the proxy's address instead of hiding.** New profile setting "WebRTC": by default,
  for a profile with proxies, WebRTC exists and works as far as a proxy allows, and what a page can
  read is a masked local candidate (`<uuid>.local`) and a server-reflexive candidate carrying the
  proxy's exit address (also in the session description). The engine itself is kept from gathering
  any real address (no local addresses, one address, only through the proxy), so nothing real can
  come out even if the page-side script fails. Real relay (TURN) candidates still reach the page.
  Other choices: "Disabled" (no WebRTC, as before) and "Real" (the engine's own; reveals the device's
  address behind a proxy). Built-in extension `niraex-identity` (page-world script, config from the
  app over a native port).
- **User-Agent per profile.** Presets of the Firefox family only (the engine is Gecko; a Chrome
  string is easy to catch): Firefox for Android 12-15 and a tablet, Firefox on Windows, macOS, Linux
  and Ubuntu, and a Mullvad/Tor/LibreWolf-style uniform string; or a string of your own. The version
  in a preset is always the engine's own, and `navigator.platform`, `oscpu` and `appVersion` are set
  to match (a typed string gets the platform of the OS named in it). Desktop presets on a phone
  remain easier to see through than the Android ones: the screen and touch are the device's.
- The profile check has a "User-Agent and platform in JavaScript" row (compared with the profile's
  setting) and judges WebRTC by every address it shows, not by the text of the value.
- The profile card shows the WebRTC mode and the User-Agent.

## 0.92

### Fixed
- **A profile with proxies no longer shows the device's real time zone to JavaScript.** The zone
  used to follow the exit IP only when "By proxy" was chosen; a new profile started on "Device
  default", so sites saw the real zone (and clock offset) of the phone behind the proxy. Now:
  - a profile that has proxies and no explicit zone follows the exit IP (new profiles start on "By
    proxy"; the "Device default" choice is offered only to a profile without proxies);
  - when the exit IP's zone is not known yet, UTC is presented (wrong, but it does not say where
    the device is); the profile card shows the zone actually applied;
  - the zone is also found when ip-api.com is rate-limited: `ipinfo.io` and `worldtimeapi.org` are
    asked next (both carry the zone), before the sources that only give the address.
- The automatic check is repeated when the detected zone of the profile changes.

### Added
- **"Time in JavaScript" row in the profile check**: zone, UTC offset and clock time as the page's
  own JavaScript (`Date`, `Intl`) reports them, compared with the offset the profile's time zone
  should give. A mismatch is red, and says whether the device's own zone is showing.

## 0.91

### Fixed
- **The Info page could be lost and did not come back.** It was created like an ordinary tab, so
  the engine was asked to load `about:info` - a page it does not know - and nothing guaranteed it
  stayed first or stayed at all. Now it is held by rules in the store itself
  (`StartPageLockMiddleware`), checked after every change of the tab list:
  - exactly **one** Info tab: a missing one is created (also at start, once the saved tabs are
    restored), an extra one is removed;
  - it is always the **first** normal tab;
  - it **cannot be closed** (one tab, a selection, "close all"), whichever way the closing comes;
  - it exists **only in the state**: the engine is never asked to load it.
- **Anything typed over the Info page opens in a new tab** (address bar, search, a link), also from
  the browser view of the page, and the Info page stays.
- **`about:…` addresses typed or pasted into the address bar** are addresses, not searches:
  `about:info` selects the Info page (never a second one), `about:homepage` (also `about:home`,
  `about:newtab`) opens a New Tab page - in a new tab, or stays if one is already shown - and any
  other `about:something` is loaded exactly as typed instead of being prefixed with `https://`.

## 0.9

### Changed
- **The profile's first tab is now the Info page, and the New Tab page is a tab like any other.**
  They used to be one page (`about:homepage`) that carried both the tests and the links, and the
  links ("Jump back in", shortcuts) could replace the page that must stay in place.
  - **Info page** (`about:info`): always the first tab, cannot be closed or moved, never navigates
    away. It has the profile card, the checks and the information block - no links at all.
    Anything typed in the address bar or searched while it is selected opens in a new tab. Closing it
    (one tab, a selection, "close all") leaves it in place and removes the rest as asked. An older
    profile's first `about:homepage` tab is adopted once as the Info page.
  - **New Tab page** (`about:homepage`): what every new tab shows - the recent pages ("Jump back
    in", recently closed), shortcuts and library links; no tests. A normal tab: it opens pages in
    itself and closes like any other.
- **The profile check runs when it is due, not every time the page is shown.** It runs when the
  profile changed since the last check, when the last check is an hour old, or when there is none;
  otherwise the stored result of the last check is shown (also after a restart), and the two
  buttons run it by hand.

### Fixed
- **The check failed on the 90-second watchdog although the scan was complete** (`ip=1`, `vals=23`,
  "data NO"). The page has live clocks ("Time From Javascript"); the script waited for the whole
  extract to stop changing, which never happens once they fill in. Stability is now judged without
  such fields: a result with an address is delivered after 4 quiet seconds (5 s in a test), one
  without an address after 12, and everything is delivered after 50 s at the latest.

## 0.8

### Added
- **The update card on the profile list shows its state by colour.** Light green when the installed
  version is the current one, light amber when a newer release exists (as before), neutral while
  the check runs or when it got no answer (a colour would claim something we do not know). The light
  red state for a *critical* update is built in (`UpdateTone.Critical`, `ReleaseProbe.isCritical`)
  but never triggers yet: what marks a release as critical is still to be decided.

### Fixed
- **The start page's thumbnail in the tab tray showed another tab.** The stock screenshot feature
  files the engine view's picture under whichever tab is selected when the screenshot comes back.
  The start page is native UI with no engine content, so the engine view still held the tab the
  user came from, and that page became the start page's thumbnail. Screenshots filed under the
  start page are now dropped (`StartPageThumbnailGuardMiddleware`, in front of the thumbnails
  middleware); the start page's own picture is drawn from its native view and saved straight to
  the thumbnail storage, also right before the tab tray opens, so a quick tap on the tab counter no
  longer finds an old or foreign picture. The placeholder icon is no longer drawn on top of it.
- **"Check my profile" failed after 90 seconds with `ip=0`.** BrowserScan shows `---.---.---.---`
  until its own IP lookup answers, and through a slow proxy it may not. The script insisted on that
  address, so a finished scan hung until the watchdog. The address is now also looked for near the
  top of the page and in the "IP address" section, and when the page still has none after 30 s the
  rest is delivered as a partial result with the IP row shown as "—". The title progress line now
  also carries `vals=` (how many fields have a value) and, while the address is missing, the first
  tokens of the page head.
- **False red marks in the check result.** `WebRTC: disabled` was reported as "WebRTC shows an
  address different from the IP" - disabled is the goal, only a *different address* is a leak
  now. An unread "Bot Detection" row and a missing time zone are "not read" (info) instead of a
  problem, and rows with nothing read show "—" instead of a bare ", ". Rules live in `CheckRules`
  with unit tests.

## 0.79

### Fixed
- **"proxy connected, but the test servers did not answer" for a proxy that works.** The message was
  a catch-all: a proxy that refused the connection and a proxy that worked but could not reach the
  test server printed the same words, so the profile list could not say which it was. The check now
  tells them apart and keeps the reason: "proxy unreachable: ip-api: connect: connection refused"
  against "proxy answers, but no test server did (ip-api: http 429; cloudflare: timeout; ...)".
- **A complete answer was thrown away when the tunnel did not pass the close on.** The exit-geo
  lookup waited for the server to close the connection; through a local proxy core that does not
  relay the close, it ran into the timeout and discarded the reply it had already received. The
  reply is now read up to its Content-Length (or last chunk) and used at once.
- **One filtered or rate-limited geo service no longer blinds the check.** After ip-api.com and
  Cloudflare's trace, two plain-IP services (ipify, icanhazip) are tried, so a profile at least
  shows its exit IP. A proxy that is down is detected on the first attempt instead of waiting out
  all of them.

## 0.78

The path-join fix below is what 0.77 was supposed to contain: the 0.77 tag was cut from a commit
before it landed, so that build still reports 400 and 404 for servers it never asked correctly.


### Fixed
- **"Everything is red" after a check with the speed test on, on proxies that work fine.** Three
  bugs stacked on top of each other, and the first one made the other two look like proxy problems.
  - The request path was joined by concatenation: an instance published under a subdirectory
    (`…/backend` plus `empty.php`) was asked for `/backendempty.php` - **404** - and one without a
    path (`speed.cloudflare.com` plus `__down`) got `GET __down?bytes=1`, a request line without a
    leading slash - **400**. Every server in the list answered the same way through every proxy, so
    the report was full of http codes and no measurement. Paths are now joined with exactly one
    slash and always a leading one.
  - TLS was put on the *socket* under the tunnel. For Socks and HTTP-connect that is the same pipe,
    so those measured; for shadowsocks and xray the tunnel is already encrypted by its own layer,
    so raw TLS bytes went into a ciphertext pipe and the peer hung up - every proxy of such a
    profile then reported "tls connection closed". TLS is now layered over the tunnel's streams,
    which is right for every transport; the socket route stays as a fallback.
  - The Cloudflare endpoint was asked for `bytes=0`, which it refuses. It asks for one byte now, and
    it is tried *first*: it is anycast and does not filter by the exit network, so a number exists
    even when a public instance does not like the address the proxy exits from.
- **A proxy that works but could not be measured is no longer an error line.** Three states:
  measured (the numbers and the server that gave them), working but refused by the test point
  (grey, with the reason), unreachable (red). A profile whose speed test has not reached its turn
  says so instead of showing nothing.
- **The report stopped spilling.** A proxy that did produce numbers no longer lists the servers that
  refused it along the way; one attempt now contributes one reason instead of two; the reasons are
  cut short and the `ssl=0x7894…` pointer of a TLS stack message is replaced by "tls handshake
  rejected"; and no more than six attempts are described at all.

## 0.76

### Fixed
- **The update row on the profile list stopped being all-or-nothing.** It re-read GitHub's
  `releases/latest` on every visit, anonymously: sixty requests an hour per IP address, and a phone
  behind a provider's shared address shares that window with strangers. One 403 and the card had
  nothing to say. Now the response is cached with its `ETag` and re-asked conditionally (a 304 does
  not count against the quota at all), a rate-limited or failed read falls back to the last release
  actually seen and marks itself as such, and a real error names the reason plus the quota hint
  GitHub sends (requests left, when the window resets). A newer release whose files are still being
  attached is reported as that instead of offering an empty link, and so is a device ABI with no
  build.
- **A debug build no longer reports "no updates".** It never looks at GitHub (a release APK cannot
  install over a debug signature), and pretending otherwise hid "current" from "did not check".

## 0.75

### Fixed
- **Ping is a ping now.** The number the profile list showed as latency was the whole exit-geo
  lookup: two third-party HTTP endpoints in a row through the proxy, each with an eight-second
  timeout, so a slow or blocked geo service came out as "8 seconds of latency". Latency is now
  measured the way it should be - several round trips to the test point on one already open
  connection, with a 2.5 s ceiling - and a timeout is reported as a timeout instead of becoming a
  huge number. The connection set-up and the TLS handshake are separate numbers (`+18ms connect`,
  `ping 140±12 ms`), and the geo lookup time is still there but labelled "geo".
- **The speed test survives its own servers.** Only two servers of the list are tried per proxy,
  and after them Cloudflare's speed endpoints (`speed.cloudflare.com/__down`) are always tried, so
  a stale or blocked LibreSpeed list costs a second instead of losing the measurement. The server
  that produced the numbers is named in the result; when nothing answered, the reason of every
  attempt is shown instead of a bare dash.
- **Downloads stop early on purpose**: 6 MB or 3 seconds, whichever comes first, so a fast proxy
  and a slow one are both measured inside the same window.

### New
- **The check runs in two phases and says where it is.** Reachability of all profiles at once
  (four at a time), then - only if the speed test is on - one chain after another, because several
  parallel downloads measure the access point and not the proxies. A spinner and "12 / 19" next to
  the button, and below it the exact profile and proxy being measured right now.
- **Every proxy of a profile is listed under it** in the result panel, ranked: connection, ping
  with its spread, throughput, the test server used, or why that proxy did not measure.
- **Fullscreen video can rotate the screen**, ignoring the system rotation lock while the video is
  fullscreen and restoring what was asked before when it ends. Switch: settings on the profile
  screen, on by default.

### Changed
- The stored snapshot and the sort-by-speed measurements keep the new stages (connection, ping,
  jitter, throughput); the old "ttfb" numbers from 0.74 simply disappear rather than pretend to be
  comparable.

## 0.74

### Fixed
- **The bottom toolbar no longer sits under the Android navigation bar after a fullscreen video.**
  The bar takes its bottom padding from the navigation-bar insets, and the last dispatch it received
  in immersive mode said "there is no navigation bar". Re-asking from the fragment never reached it
  - the toolbar lives in another branch of the view tree - so the request now starts at the window's
  decor view and is repeated after the bars finish animating back.
- **The outline of the current tab is thicker**: 2.6 dp instead of 1.5 dp, dash 7 dp, inset 4 dp.

### New
- **Speed test of every proxy of every profile, straight from the profile list.** A switch next to
  "Check all": each proxy is measured through its own chain against LibreSpeed test servers -
  latency and download throughput, not just "does it answer". The report lists the proxies of a
  profile ranked, the fastest one is the number shown for the profile, and the whole thing goes to
  the clipboard as before.
- **"Sort by speed" in the profile editor** reorders the proxy list by those measurements, because
  the order of that list is the order of the failover. Manual arrows stay; the numbers are one
  run's opinion.
- **The test servers belong to the user now.** The settings on the profile screen gained an editor:
  one server per line, `name|url` or just `url`, with optional `|pingFile|downloadFile` for a
  backend that is not the reference PHP one, plus "restore the built-in list". The built-in eight
  come from the official server-list.json of LibreSpeed (December 2026) and are in TODO.md together
  with what still has to be measured (upload, real ping/jitter).

## 0.73

### Fixed
- **A dragged tab now lands where the finger says.** The pointer was converted to screen
  coordinates with the geometry captured when the drag started, so once the list scrolled under the
  finger the release hit nothing and the tab snapped back. The live coordinates of the row are used
  now, and a release that lands in the gap between two cards falls back to the nearest one instead
  of silently doing nothing.
- **The profile page is first in the saved order, not only in the flat list.** The sheets render the
  saved order, which is why pinning the list kept letting the page drift into the middle. The order
  is pinned on every write, and an order saved by an older build is pinned on load as well.
- **A group with more tabs than fit in a line** no longer runs off the edge of the screen: the cards
  wrap into rows of three, all of them visible.

### New
- The tab menu has "Add to group" / "Move to another group" with a list of the groups of this
  profile, so membership changes one tab at a time instead of only "ungroup the whole group".
- In the thumbnails view a tab inside a group answers as a group member when another tab is dropped
  on it; before that, such a drop created a new group instead of joining the existing one.
- The dashed frame of the current tab swaps its blue and red every second.

## 0.72

### Changed
- **The check panel folds away.** An arrow in its header collapses the result list, and it stays
  collapsed - after leaving the screen and after a restart - until the next finished check, which is
  the only thing that unfolds it again.
- **The last check survives navigation.** Results and their timestamp are stored on disk, so opening
  a profile and coming back no longer loses them. The line says when it was measured, and turns red
  once the numbers are older than a day.
- **The update block moved** to the bottom of the profile list, on a pale amber background.
- **The menu names the profile it belongs to**: "Profiles — (name)". A long name wraps to a second
  line and is cut with an ellipsis only when two lines are not enough.
- **The current tab is marked in the thumbnails view**: an amber title plate and a thin blue/red
  dashed frame around the picture.

## 0.71

### Fixed
- **The profile page is the first tab in every profile, in every view.** A tab that was not in the
  saved order used to be appended at the end, which is how the start page kept landing in the middle
  of the list after a restart.
- **The bundled extensions can finally talk to the app.** `runtime.connectNative` only works in
  GeckoView when the manifest declares `geckoViewAddons`; `niraex-check` and `nira-bg-play` did not,
  so the privacy-check port never connected and every result had to arrive through the tab title.
  Both manifests now declare it, the app keeps the port, and the check reports which channel -
  `port` or `title` - carried the result.
- **Tab dragging.** Item positions are no longer frozen while the sheet scrolls, so the hover state
  and the insertion line follow the rows that are really under the finger. The long press is watched
  on the initial pointer pass, where the row's own click handler cannot eat the gesture, and a drop
  that finds no target is written to logcat as `NiraExDrag` instead of doing nothing silently.
- **Two timeouts instead of one.** The check now separates "the page said nothing" (45 s) from "the
  page loaded but the result never arrived" (20 s); the watchdog stays as a 90 s cap and says so.

### New
- The profile list shows the running build at the bottom left, on the same line as the `+` button.

## 0.7

### New
- **Fast check of all profiles** on the profile list (the screen before any profile is opened):
  for every profile it answers two questions - is there internet through its chain, and what is
  the exit geo (IP, country, city, latency). Profiles are probed one after another, the line
  appears as soon as its profile is done, and the whole table can be copied. No profile is opened,
  no browser is started: the check runs in the ":profiles" process over plain sockets.
- **Updates on the same screen**: installed version, "is there something newer" and a jump to the
  releases page, so updating does not require opening a profile and going to settings.

### Fixed
- **In-app updates never worked on this fork**: the channel pointed at the upstream
  `prirai/nira-browser` repository, and the tag parser only understood three-part tags (`v0.5.15`)
  while this repository publishes `v0.61`, `v0.7`. Both are corrected, and the two-part scheme is
  ordered the way `VERSION` arithmetic in app/build.gradle orders it.
- **Switching ABI required an uninstall.** The ABI part of `versionCode` made armeabi-v7a (2000+)
  stronger than arm64-v8a (1000+), so installing the 64-bit APK over a 32-bit one looked like a
  downgrade and was refused - with an uninstall, which wipes the profiles. arm64 is now the highest
  base, so a 64-bit build updates over a 32-bit install and keeps everything.
- **The check diagnosis was unreadable**: "OK: 5 · problems: 1" named nothing. The section now
  lists which items are problems and which warnings, names the clean ones, and has a
  "copy result" button that puts the whole report (rows, values, notes) on the clipboard.
- **A proxy profile was punished for using a proxy**: "Proxy / VPN detected" counted as a warning
  even though the profile is routed through a proxy on purpose. It is now reported as expected
  behavior when the profile has proxies.

### Tests
- `ReleaseProbeTest` for the version ordering (0.61 vs 0.7 vs 0.71) and `CheckReportTest` for the
  text of the report.

## 0.61

### Fixed
- **The "checking" animation was frozen.** It decoded a GIF through an API that needs Android 12
  while the code only asked for Android 9, and started the drawable before the view was on screen.
  The indicator is now drawn by Compose itself (a rotating arc in the theme colour), so it spins on
  every supported Android version and costs no 174 kB asset decode.
- **The check could lock the section forever.** A stuck run kept the state at "running", which
  disabled *Refresh* and *Full report*, and a second tap did nothing. Tapping either button now
  takes over the old run (its timers and its page tab are released first), and a hard 60 s watchdog
  ends any run with a reason. There is no state in which the buttons are dead.
- **A closed page tab ended as "timeout" after 2.5 minutes.** The tab is now checked on every
  second tick; two consecutive misses end the run with "the page was closed before the result
  arrived".
- **The profile card could hang on "..."** when a proxy connects but never answers: exit-IP lookup
  and per-proxy tests are capped at 20 s and report `no answer in 20 s`.
- uBlock Origin on the profile page no longer prints engine jargon ("ok (built in)") when it is
  fine; the raw text is kept for failures, where it is the only clue.

### New
- **Diagnostics** under the check: an expandable block with app version, Android API, profile,
  proxy types and gateway state, which step the check is at, the page tab state and the last
  reported title. One button copies it, so a failing check can be reported without logcat.
- Debug builds from any machine share one signing key (`app/keystore/niraex-debug.jks`, a
  throwaway debug key), so a CI debug APK installs over a previously installed debug APK instead
  of "app not installed".

### Build
- One kind of APK on the phone: `Dev build` now only verifies (unit tests + packaging) and no
  longer uploads installable APKs. Everything meant to be tested comes from a GitHub Release, so
  every version installs over the previous one and keeps profiles, proxies and settings.
- The CI check also refuses a `VERSION` that already has a tag, and a debug signing key is now
  committed (`app/keystore/niraex-debug.jks`) so local debug builds no longer collide.

## 0.6

### Fixed
- **The privacy check could never finish** ("channel NO ... timeout"): the result is now handed over through the title of the check tab instead of an extension message channel, which never connected. The status line now shows what the page script sees ("sections=… ip=… auth=…"), so a failure can be traced.
- **Layout of the check block**: the "Full report" button was squashed into a thin column and left a large empty gap. Both buttons are now side by side and always visible.

### New
- The detailed rows of the check are a **spoiler** (collapsed by default; tap the title). A one-line summary stays visible.
- A small **animated emoji** is shown while the check runs.

## 0.51

### Changed
- **One "Profiles" entry in the browser menu** (instead of several): it opens a list with To profiles, Profile note, Clear profile cookies, **Clear profile cache** (page cache only; cookies and extension data stay) and Close profile.
- **Cache size setting** (gear on the profile list): 25 / 50 / 100 / 250 / 500 MB per profile, 100 MB recommended, with the space the profiles use now. Applied when a profile starts.

### Fixed
- uBlock Origin did not show up. Its install state (and the error, if any) is now shown on the profile page, and if the engine refuses the bundled copy it is installed from addons.mozilla.org instead.

## 0.5

### New
- **uBlock Origin is built in** (version 1.77.4, bundled; GPLv3, see `THIRD_PARTY.md`) and on in every profile, each profile with its own settings and filter lists. It is reachable from the extensions menu (puzzle icon); the power button in its popup switches it off for a site.
- **Extensions from the profile list screen.** A new "Extensions" button on the main screen opens an app-wide list: add an extension by its addons.mozilla.org link or name. In the profile settings you tick which of them a profile gets; each is installed into that profile when it starts (through its own proxy chain, with the browser's normal permission prompt).
- **The privacy check now runs in a tab** and shows the step it is at (extension / channel / page / data) when it fails, and the channel from the extension retries until the app answers. A new **"Full report"** button opens BrowserScan in a visible tab; the result is read from it too.

### Changed
- The check no longer uses a hidden engine session (it never completed on devices).

## 0.4

### New
- **Extended privacy check on the profile start page**, under the profile card (which stays on top). When the browser starts, the engine opens BrowserScan in a hidden tab through the profile's own proxy and fingerprint, and a built-in extension passes the result to the page: IP and place, same-IP check against our own lookup, provider, proxy/VPN detection, WebRTC leak, DNS servers, time zone (IP vs browser), language, browser/OS, screen, video card, automation detection and fingerprint authenticity, with OK / warning / problem colours. "Refresh" runs it again. (It reads a third-party page, so it can stop working if that site changes.)
- **The start page is pinned.** Anything opened from it (address bar, search, bookmark, link) opens in a new tab; the start page stays. Works in every profile and in the default one.

## 0.31

Privacy fix.

### Fixed
- **The phone's real location can no longer be shared with websites.** Geolocation is switched off in every profile, so a site that asks for the position gets nothing (no prompt, no GPS). Answering with the proxy's location is planned for 0.4.

## 0.3

### New
- **"Close profile"** in the browser menu: ends the session (tabs are saved) and returns to the profile list.
- **The profile page is always the first tab.** It is a real tab; if it was closed, it is created again the next time the profile starts and put first.
- **Tab tray thumbnail** for the profile page (it used to be blank).
- **Proxy names.** Every proxy can have an optional name; shown as "Name (host:port)".
- **Language and time zone pickers** (searchable lists). Time zone can be a UTC offset, an IANA zone, the device's, or **by proxy**: the zone of the exit IP is detected when the profile starts.
- **Proxy check shows exit IP, country and time zone** (and ping), in the editor, the launch check and the profile page. Uses plain-HTTP lookups through each proxy (ip-api.com, fallback Cloudflare trace).
- **Clear cookies** from the browser menu of a running profile.
- `TODO.md`: the list of what is still planned.

## 0.21

Fix release.

### Fixed
- **Sites did not open through proxies** ("The proxy server refused the connection", and "secure version unavailable" in HTTPS-only mode). The local gateway now listens explicitly on IPv4 `127.0.0.1`; before, it used the platform's "loopback" address, which can be IPv6 `::1` and then cannot be reached by the engine.
- The gateway no longer drops a connection silently on an unexpected error.

### New
- The profile page shows a gateway line (address, accepted / opened / failed connections) and the last gateway error, to make connection problems traceable.

## 0.2

Profiles become real, separate sessions.

### New
- **One profile = one browser session.** Launching a profile starts the browser with that profile only; every non-default profile has its own folder with engine data (cookies, site storage, extensions), history, bookmarks, tabs/session and caches. Deleting a profile removes that folder.
- **Proxies are now applied.** A profile with proxies browses only through a local gateway (SOCKS4a/5, HTTP(S), Shadowsocks) with ordered failover. If no proxy works, nothing connects; there is no direct fallback. Remote DNS, DoH off, prefetch/speculative connections off and WebRTC off are enforced for such profiles.
- **Check before launch.** Starting a profile with proxies first checks them and shows the result; it starts only if at least one works.
- **"To profiles" in the browser menu** opens the profile list while the current session keeps running. Choosing another profile asks: close the running one and open the new one, go back, or cancel. Choosing the running profile returns to it.
- **Previous session restored** on every profile launch (all tabs).
- **Profile note** can be edited from the browser menu while the profile is running.
- **Profile page** at the top of the home page: name, exit IP and country (detected through the profile's own proxies), proxies with a fresh availability check and the active one marked, note, time zone, language.
- The profile list shows the description as 3 small lines; tap opens the full text. A banner shows which profile is running.
- Profile language is applied as the browser's accepted languages. Profile time zone is applied experimentally (see limitations).
- Cookies and sessions are no longer wiped when the browser engine stops.
- New final icon (yellow sun rays, transparent background).

### Known limitations
- The Default profile keeps using the old shared storage so existing data stays; custom profiles are isolated.
- Time zone and language are applied through engine settings; whether the time zone takes effect is still being verified on devices.
- Some small app-wide settings and tab-group data are still shared between profiles.
- Identity templates (User-Agent, device, screen, WebGL ...) and uBlock Origin come in later versions.

## 0.1

First NiraEx release (the fork of Nira Browser; app name NiraEx, new icon).

### New
- **Profiles start screen.** The app opens on the list of profiles instead of the browser. Each row shows the name, the proxy address (expandable when a profile has several proxies), a short expandable note and the last launch time. Tap to launch, long-press for the profile settings.
- **Profile editor.** Name, note, language, time zone and a prioritised list of proxies per profile (SOCKS5, SOCKS4a, HTTP, HTTPS, Shadowsocks). Every proxy has a "Test" button. Proxy passwords are stored encrypted with an Android Keystore key.
- **Proxy gateway (library, not wired in yet).** Local SOCKS5 gateway with SOCKS5 / SOCKS4a / HTTP(S) / Shadowsocks (aes-128/192/256-gcm, chacha20-ietf-poly1305) upstreams, ordered failover and a fail-closed design. Covered by unit tests and checked against a reference Shadowsocks server.
- Xray upstream placeholder with documentation (`docs/xray-upstream.md`).

### Known limitations
- **Proxies are saved but NOT yet applied to browsing**: a launched profile still connects directly. Do not rely on this build for privacy.
- There is no way back to the profile list from the browser yet (close the app).
- Profiles still share one engine data directory (separate engine directories per profile come next).
