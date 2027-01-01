# Hex Pro VPN 6.0 — clean navy theme redesign (2027-01-01)

VersionCode 32, versionName 6.0, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 5.2,
installs over it preserving data. Output APK:
`HamidVPN-Pro-v6.0.apk`. JVM tests: 404, run inside `build.sh`
before every build. Presentation only — all engines, Xray
subscriptions, Firefox, live stats, connection history, widget
and Quick Settings tile are preserved unchanged.

Logo: new navy ring + power launcher/in-app/widget/tile mark on light gray-blue, matching the theme.

Changes in 6.0 (owner reference image used for style/ideas only;
own implementation, no copied assets):
- **New default look: clean light navy.** Soft gray-blue
  background (`#EEF1F7`), white cards, deep navy primary
  (`#1B2A4A`). Light is the default for a fresh install; a
  stored dark/AMOLED choice is kept, and both variants are
  re-tuned to navy (deep-navy dark, true-black AMOLED with
  navy cards). The old stored "violet" accent migrates to the
  new "navy" accent; teal/blue/rose accents remain.
- **Home rebuilt to the reference layout:** connecting timer
  on top (always visible, `00:00:00` idle, connecting elapsed,
  then connected duration), white server/engine card with the
  exit-country flag, side-by-side download/upload cards with
  live rates (honest zero while idle), and a circular power
  button with a thick navy ring (blue progress arc while
  connecting, deep teal when connected) replacing the violet
  mountain/hex hero. Exit IP + hide-IP eye, engine display,
  stage/error/first-run notices all kept.
- **Every screen follows the palette:** profiles (white server
  rows, globe tile, navy selected border), Firefox tab +
  country picker (white list card, flags, ping pills) +
  Mozilla sign-in fallback sheet, tools (history bar chart now
  navy/pale alternating bars), speed test (thick navy gauge
  arc in a white card), guide, log/diagnostics, settings
  (light first, navy accent swatch), bottom sheets and inputs,
  QR scanner overlay (dark navy), home-screen widget (white
  card, thick navy ring), QS tile (ring + power), launcher
  background navy. Minimal bottom nav: soft navy selected pill,
  no glow line.
- **Tests:** palette/contrast coverage extended — per-mode
  (light/dark/AMOLED) text, accent, button, power ring/glyph,
  gauge and chart contrast, navy identity, AMOLED true black,
  accent migration, new i18n entries (404 total).

Unproven on a real phone: the new layout on small/large
screens, light-default first launch, dark/AMOLED variants,
widget/tile appearance, and every engine flow (unchanged code,
but not re-tested on device for this theme release).

## نسخه ۶٫۰ — فارسی

- ظاهر جدید روشن و سرمه‌ای: پس‌زمینه‌ی خاکستری-آبی ملایم،
  کارت‌های سفید و رنگ اصلی سرمه‌ای تیره. برای نصب تازه، تم
  روشن پیش‌فرض است؛ انتخاب قبلی تیره/AMOLED حفظ می‌شود و هر
  دو حالت با پالت سرمه‌ای بازتنظیم شده‌اند.
- صفحه‌ی اصلی مثل طرح مرجع: تایمر اتصال بالا، کارت سفید
  سرور/موتور با پرچم کشور خروجی، کارت‌های دانلود/آپلود کنار
  هم با سرعت زنده، و دکمه‌ی اتصال دایره‌ای با حلقه‌ی ضخیم
  سرمه‌ای (هنگام اتصال آبی، بعد از اتصال سبزآبی) به‌جای
  هیروی بنفش کوهستانی/شش‌ضلعی.
- همه‌ی صفحه‌ها (پروفایل‌ها، فایرفاکس و کشورها، ابزارها و
  نمودار تاریخچه، تست سرعت، راهنما، لاگ، تنظیمات، شیت‌ها،
  اسکن QR، ویجت و تایل) با همین پالت هماهنگ شده‌اند و
  ناوبری پایین مینیمال شده است. هیچ قابلیتی حذف نشده است.

# Hex Pro VPN 5.2 — Firefox pass-refresh routing, subscription update reliability (2026-12-31)

VersionCode 31, versionName 5.2, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 5.1,
installs over it preserving data. Output APK:
`HamidVPN-Pro-v5.2.apk`. JVM tests: 389, run inside
`build.sh` before every build.

Changes in 5.2:
- **Firefox ProxyPass refresh no longer hangs** when Mozilla
  direct is blocked. Root causes: control-plane requests tried
  direct first (3 x 15s+20s) and only then the engine SOCKS;
  and once Firefox was connected, the refresh rode our own
  tunnel whose proxy worker blocked on the pass-refresh lock
  the refresh thread itself held (circular wait until the HTTP
  read timeout). Now: running-engine SOCKS first, direct
  fallback, strict timeouts (6s connect, 8-10s read, max 3
  attempts, bounded worst case), and proxy workers get the
  current pass immediately during a refresh instead of
  blocking (a 401 then falls back to direct).
- **Xray subscriptions: verified + reliability fixes.** The
  v5.0/5.1 implementation was present (persisted links incl.
  Zeus defaults, auto-update after every verified connection
  through the tunnel SOCKS, ping-sort + delete no-ping), but:
  a hung ping delay-test wedged the refresh forever (no
  timeout on the ping latch, REFRESHING stuck, all later
  updates silently skipped) — now a 60s ping budget, unfinished
  configs stay untested; subscription fetches are parallel
  under a 60s budget with 8s/12s timeouts instead of sequential
  15s/20s stacking; subscription links and refreshed profiles
  are committed to disk synchronously; the v5.1 migration no
  longer resurrects deliberately removed default links; a
  failed/blocked auto-update retries on later watchdog
  verifications (max 3 per connection) instead of never.
- **Repo staging completed**: all current text source synced
  (app incl. res XML, assets, fetch-deps, docs, CI, build.sh
  with JVM tests, README, LICENSE, tests); CI test class list
  fixed to match build.sh. Binaries stay out (fetch-deps);
  launcher PNGs remain the only tracked binaries (project art).

Unproven on a real phone: Firefox pass refresh through the
own tunnel with Mozilla direct blocked, subscription
auto-update timing/fetch through each engine, Zeus feeds.

## نسخه ۵.۲ — فارسی

- تازه‌سازی مجوز فایرفاکس وقتی مسیر مستقیم موزیلا مسدود است
  دیگر گیر نمی‌کند: اول از SOCKS موتور در حال اجرا، بعد مستقیم،
  با مهلت‌های کوتاه و سقف تلاش مشخص.
- اشتراک‌های Xray: ذخیره‌سازی قطعی روی دیسک، گرفتن موازی با
  سقف زمانی، تست پینگ با سقف زمانی (دیگر به‌روزرسانی برای
  همیشه گیر نمی‌کند) و تلاش دوباره‌ی به‌روزرسانی خودکار بعد
  از اتصال در صورت ناموفق بودن.

# Hex Pro VPN 5.1 — Zeus subscriptions, ping sort + prune (2026-12-31)

VersionCode 30, versionName 5.1, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 5.0,
installs over it preserving data. Output APK:
`HamidVPN-Pro-v5.1.apk`.

Changes in 5.1 (owner requests):
- **Subscription defaults**: ShatakVPN light list replaced by the
  owner's two Zeus panel feeds; morpheusadam top list + jsDelivr
  mirror kept (4 defaults). One-time migration: an untouched
  ShatakVPN default is removed and the Zeus feeds added; a list
  the user already customised is left as-is.
- **Ping sort + prune (Xray)**: after a ping run (manual "ping
  all" and subscription refresh), subscription configs are
  auto-sorted by ping ascending and configs that did not ping
  (tested, no response) are deleted, with an honest deleted
  count in the toast / refresh summary. Manual profiles are
  never deleted; untested configs (beyond the ping cap) are
  kept after the sorted ones, not deleted unproven.

- **Battery**: home ticker 1s→2s while connected / 3s→5s idle
  (500ms while connecting unchanged, connect speed untouched),
  healthy watchdog exit re-check 30s→60s (failure backoff
  unchanged), ping concurrency 6→4. No wake locks are held.

Unproven on a real phone: Zeus feed fetch/parse on the tester's
network, prune counts with the real lists. Tester script:
install over 5.0, open Profiles (Shatak gone, two Zeus feeds),
update subscriptions, ping all and check sorting + deleted
count toast.

## نسخه ۵.۱ — فارسی

- لینک اشتراک ShatakVPN حذف و دو لینک Zeus جایگزین شد؛
  morpheusadam و آینه‌اش ماندند. اگر لیست را دست‌کاری کرده
  باشید، مهاجرت به آن دست نمی‌زند.
- مصرف باتری کمتر: تیکر خانه و بررسی خروجی کندتر در حالت
  سالم، پینگ موازی ملایم‌تر؛ سرعت اتصال دست نخورده است.
- بعد از تست پینگ، کانفیگ‌های اشتراک خودکار بر اساس پینگ
  مرتب می‌شوند و کانفیگ‌های بی‌پینگ حذف می‌شوند (تعداد حذف
  اعلام می‌شود)؛ پروفایل‌های دستی هرگز حذف نمی‌شوند.

# Hex Pro VPN 5.0 — live uplink/downlink, Xray subscriptions + auto-update, light hero (2026-12-31)

VersionCode 29, versionName 5.0, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 4.9,
installs over it preserving data. Output APK:
`HamidVPN-Pro-v5.0.apk`. JVM tests: 380, run inside `build.sh`
before every build.

Changes in 5.0 (owner requests):
- **Live Uplink/Downlink** on the home sheet while connected:
  prominent downlink/uplink rate cells (B/KB/MB per second) from
  the core counters, refreshed by the home ticker; session totals
  stay in the exit-IP row. Honest zero until two polls land.
- **Firefox activation is automatic** after account creation /
  sign-in, including the token-paste path (the v4.8 gap): saving
  a pasted session token immediately starts Guardian enrollment.
  The manual "Activate Firefox VPN" button remains as fallback;
  enrollment success is persisted (`firefox_enrolled`).
- **Xray subscription management** (Profiles tab): the owner's
  three public links ship as defaults (morpheusadam top list,
  its jsDelivr mirror, ShatakVPN light list) and are fully
  editable/removable; add your own HTTPS links too. Refresh
  fetches all together, merges/dedupes by config link (mirror
  duplicates collapse), keeps manual profiles untouched, keeps a
  failed subscription's old configs, drops removed
  subscriptions' configs, ping-tests newly seen configs
  (parallel, capped) and selects the best ping when the
  selection is auto-managed. A pasted/QR subscription link is
  saved as a subscription, not fetched once and forgotten.
- **Auto-update after every successful connection**: whichever
  engine/core connected (smart, WARP, Psiphon, Firefox, Xray),
  once the exit is verified the subscriptions refresh in the
  background THROUGH the tunnel (local SOCKS inbound; the app is
  excluded from its own TUN), once per connection, never
  blocking the connect flow.
- **Light theme hero**: the home mountain view, sky, glass power
  button and hero text are light-coloured in the light theme
  (dark/AMOLED keep the exact preview look); contrast checked
  in tests.

Unproven on a real phone: live rate accuracy/direction per
engine, subscription fetch through each engine's tunnel,
auto-update timing, best-ping selection with the real lists,
token-paste auto-enrollment, light-hero layout. Tester script:
install over 4.9, connect smart and watch uplink/downlink +
log `[subs]` lines, open Profiles to see the three default
subscriptions with config counts, switch to light theme and
check the hero, paste a Mozilla token and confirm activation
starts by itself.

## نسخه ۵.۰ — فارسی

- سرعت زنده‌ی دانلینک/آپلینک در صفحه‌ی خانه هنگام اتصال.
- فعال‌سازی فایرفاکس بعد از ساخت اکانت/ورود خودکار است؛
  مسیر چسباندن توکن هم خودکار فعال‌سازی را شروع می‌کند.
- سه لینک اشتراک Xray به‌صورت پیش‌فرض داخل اپ است و در تب
  پروفایل‌ها قابل ویرایش/حذف و افزودن لینک تازه است؛ بعد از
  هر اتصال موفق با هر موتور، اشتراک‌ها خودکار از مسیر همان
  اتصال به‌روز می‌شوند، کانفیگ‌ها ادغام و تکراری‌ها حذف
  می‌شوند و بهترین پینگ انتخاب می‌شود.
- نمای کوه و هیروی خانه در تم روشن، روشن است.

# Hex Pro VPN 4.9 — Psiphon protocol/Beast, AMOLED/accent, widget/tile, stealth, history (2026-12-31)

VersionCode 28, versionName 4.9, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 4.8,
installs over it preserving data. Output APK:
`HamidVPN-Pro-v4.9.apk`. JVM tests: 367, run inside `build.sh`
before every build.

Research input: shirokhorshid-android is a GPL-3.0 unofficial
Psiphon build (tunnel-core pinned 2026.12.28). Ideas only, NO
code copied; credit in
`assets/licenses/SHIROKHORSHID-IDEA-CREDIT.txt` and in-app
Guide → About. Protocol names/config keys were verified against
the bundled Aether core source (`research/aether/.../psiphon.rs`
NON_INPROXY/CHAINED lists) and the bundled tunnel-core binary
(`ConnectionWorkerPoolSize`, `LimitTunnelProtocols`).

Changes in 4.9:
- Psiphon protocol preference (Settings → سایفون): Auto
  (fronted-meek first, core shape decides — the v3.0 behaviour),
  Fronted (CDN/meek), Unfronted meek, Direct
  (SSH/OSSH/TLS-OSSH/SHADOWSOCKS-OSSH), QUIC, All, plus every
  single protocol (SSH, OSSH, TLS-OSSH, UNFRONTED-MEEK-*,
  QUIC-OSSH, SHADOWSOCKS-OSSH, FRONTED-MEEK-* incl. CDN/HTTP/
  QUIC variants). Wired into the overlay as
  `LimitTunnelProtocols` + `InitialLimitTunnelProtocols`
  (overlay replaces the core's shape list). QUIC/UDP protocols
  are filtered out in Psiphon-over-WARP (TCP upstream); a
  QUIC-only pick there falls back to fronted meek and logs it
  honestly. Inproxy/WebRTC is NOT selectable: the bundled core
  pins Inproxy selection probability to 0 and ships no broker
  specs, so it could only fail — the UI says so.
- Beast Mode workers slider (0–32, 0 = core default):
  `ConnectionWorkerPoolSize`, parallel Psiphon connection
  attempts, with an honest battery/data note in the UI.
- Psiphon exit regions expanded from 8 to the full 24-country
  egress list the core logged (AT AU BE CA CH CZ DE DK ES FR GB
  IE IN IT JP LT NL NO PL RO RS SE SG US), fa/en names; bounded
  first pass + auto fallback unchanged.
- Exit-IP row on home while connected: country, exit IP, session
  ↓/↑ totals, and a hide-IP eye (persisted; subtitle IP is
  masked too). Idle preview home is unchanged.
- Connection history (Tools): last 30 finished sessions
  (engine, exit country, duration, ↓/↑ bytes, ping — never the
  IP), totals, duration bar chart, clear button. Recorded on
  stop/revoke for sessions ≥ 3 s.
- AMOLED theme (true-black surfaces) + accent choice
  (violet/teal/blue/rose) beside dark/light; v4.6 light_theme
  migrates to theme_mode. Accent contrast checked in tests
  (>4.5:1 on dark and light backgrounds). Preview home identity
  kept; brand "VPN" follows the accent.
- Stealth/disguise launcher: activity-alias swap to a plain
  «یادداشت‌ها»/Notes icon+name (Settings → Privacy), exactly one
  alias enabled, DONT_KILL_APP so a running tunnel survives.
- Home-screen widget (state + engine/country, tap power to
  toggle with saved settings, tap text to open) and Quick
  Settings tile (same toggle; opens the app when VPN permission
  is not yet granted, since a tile/widget cannot show it).
- Optimisations: UI ticker 500 ms connecting / 1 s running+log /
  3 s idle (was 500 ms whenever running); exit-watchdog failure
  backoff 10→20→40→60 s (success cadence unchanged 30 s);
  exit-verify retry sleep 2 s→0.7 s; Psiphon overlay file only
  rewritten when its content changes. No parallel engine racing
  (single core/TUN ownership, as before).
- UI polish/a11y: consistent 48dp+ touch targets and
  contentDescriptions on the new rows/toggles/slider/swatches/
  eye/history chart; spacing/typography follow the existing
  card system in dark, light and AMOLED.

Deferred / not done, honestly:
- Inproxy/WebRTC selection and a user upstream-proxy setting
  (see above; upstream chaining is owned by the Aether core
  shapes and would conflict with them).
- Bundled fonts (Vazirmatn/Inter) — still system fonts.
- targetSdk 35 (toolchain still ships android-34 only).
- Portable passphrase backup; local SOCKS-port authentication
  (loopback-only, as before); AGPL/GPL vs MIT licensing decision
  (owner, see 4.6 notes).

Unproven on a real phone: manual protocol picks actually
connecting per network (esp. Direct/QUIC on Irancell/MCI),
Beast workers speeding (or thrashing) real connects, rare-region
exits, stealth alias icon redraw timing on the tester's
launcher, widget/tile toggle + state refresh, AMOLED/accent/
exit-row/history layout, and history recording across
revoke/network-change reconnects. Test: install over 4.8, try
Fronted + Beast 16 on mobile data, then Direct; toggle stealth
and check the launcher; add widget + QS tile and toggle;
connect, disconnect, check Tools history; send the diagnostics
log (`Psiphon protocol=… workers=…` line) on failure.

## نسخه ۴.۹ — فارسی

نسخه ۴.۹ (versionCode 28)، حداقل اندروید ۲۴، همان پکیج و
کلید امضای ۴.۸؛ روی آن نصب می‌شود و اطلاعات حفظ می‌شود.
تست‌ها: ۳۶۷.

- انتخاب پروتکل سایفون در تنظیمات: خودکار، فرانت‌شده
  (CDN/meek)، meek مستقیم، مستقیم (SSH/OSSH/TLS/Shadowsocks)،
  QUIC، همه، و هر پروتکل به‌تنهایی. در حالت سایفون روی وارپ
  پروتکل‌های QUIC (UDP) حذف می‌شوند و اگر فقط QUIC انتخاب
  شده باشد، meek فرانت‌شده جایگزین و در لاگ گفته می‌شود.
  Inproxy (WebRTC) در هسته‌ی فعلی فعال نیست و قابل انتخاب
  نیست (در برنامه هم صادقانه نوشته شده).
- حالت Beast: اسلایدر کارگرهای موازی سایفون (۰ تا ۳۲؛ صفر
  یعنی پیش‌فرض هسته) برای اتصال سریع‌تر روی شبکه‌های سخت،
  با مصرف باتری/داده‌ی بیشتر.
- کشورهای خروجی سایفون از ۸ به ۲۴ کشور کامل شد.
- ردیف IP خروجی در خانه هنگام اتصال (کشور، IP، حجم دانلود/
  آپلود) با چشم مخفی‌کردن IP.
- تاریخچه‌ی اتصال در ابزارها: ۳۰ اتصال اخیر با موتور، کشور،
  مدت، حجم و پینگ (بدون ذخیره‌ی IP)، نمودار مدت و دکمه‌ی
  پاک‌کردن.
- تم AMOLED (مشکی خالص) و انتخاب رنگ تأکیدی
  (بنفش/سبزآبی/آبی/صورتی) کنار تیره/روشن.
- آیکن مخفی: نام و آیکن لانچر به «یادداشت‌ها» عوض می‌شود.
- ویجت صفحه‌ی اصلی و دکمه‌ی Quick Settings برای اتصال/قطع
  با همان تنظیمات ذخیره‌شده.
- بهینه‌سازی باتری: رفرش رابط و نگهبان خروجی سبک‌تر شد.
- ایده‌ها از shirokhorshid-android (GPL-3.0) فقط در حد ایده
  است و کدی برداشته نشده؛ اعتبارش در برنامه و فایل مجوزها
  آمده است.
- هنوز روی گوشی واقعی تست نشده: اتصال واقعی پروتکل‌های
  دستی و Beast روی شبکه‌ی موبایل، آیکن مخفی روی لانچر،
  ویجت/تایل و ظاهر AMOLED. لطفاً بعد از تست، لاگ عیب‌یابی
  را بفرست.

# Hex Pro VPN 4.8 — Guardian enrollment; DE sign-in route removed (2026-12-30)

VersionCode 27, versionName 4.8, minSdk 24, targetSdk 34. Same
package and signing certificate as 4.7, installs over it
preserving data. Output APK: `HamidVPN-Pro-v4.8.apk`.
JVM tests: 313, run inside `build.sh` before every build.

Changes in 4.8:
- Owner rejected v4.7's internal Psiphon-DE sign-in route
  («مسیر آلمان حذف کن، مثل ورژن 4.6 باشه ولی این مشکل رو حل کن»),
  so it is removed completely: no login-only service mode, no
  pinned DE exit, no exit-country gate. Mozilla sign-in is back
  to the v4.4/v4.6 behavior — engine running: sign-in opens
  proxied through the chain HTTP inbound; no engine: one-tap
  smart connect then sign-in, or continue direct with the honest
  region warning.
- Root cause of the remaining failure (Firefox connect died at
  [firefox:guardian] HTTP 403 «این حساب موزیلا به VPN فایرفاکس
  دسترسی ندارد» even with a DE exit): the app never enrolled
  the account with Guardian. Sign-in only yields an FxA session;
  Firefox then enrolls via a hidden browser GET
  https://vpn.mozilla.org/api/v1/fpn/auth?experiment=alpha with
  the FxA session cookies, redirecting to /oauth/success?code=…
  or /api/v1/fpn/error?error=…. Only after enrollment does
  GET /api/v1/fpn/token work. Old accounts enrolled elsewhere
  worked; a new Gmail account was not a proxy user, hence 403.
  (Arman activates the entitlement similarly — ideas only.)
- Fix: after the session is captured and saved, the same
  sign-in WebView (cookies shared, bridge detached on
  vpn.mozilla.org) loads the enrollment URL and watches for the
  success/error redirect (`FirefoxAuth.enrollUrl()` /
  `parseEnrollResult()`, pure and JVM-tested; the success code
  value is never logged). Result is logged as
  [firefox:guardian] enroll ok/error and toasted fa/en; a 45 s
  timeout finishes with an honest warning. Already-signed-in
  accounts get a «فعال‌سازی VPN فایرفاکس» button in the Firefox
  tab that runs enrollment on its own (enroll-only mode).
- fetchPass 403 now says honestly that the account is not
  activated for Firefox VPN yet and to tap Activate in the
  Firefox tab (fa/en).
- Unproven on a real phone: Mozilla accepting enrollment from
  this WebView (cookie/session state, exit country), the
  enroll-only path when FxA cookies have expired (45 s may be
  short for re-typing credentials + 2FA; retrying Activate
  after sign-in should then work), and a full Firefox connect
  with the newly enrolled account. Test: sign in with the new
  Gmail account (or tap «فعال‌سازی VPN فایرفاکس» if already
  signed in), expect «VPN فایرفاکس فعال شد ✅», then connect
  Firefox; send the diagnostics log ([firefox:guardian] lines)
  on failure.

# Hex Pro VPN 4.7 — internal Mozilla sign-in route (2026-12-30)

VersionCode 26, versionName 4.7, minSdk 24, targetSdk 34. Same
package and signing certificate as 4.6, installs over it
preserving data. Output APK: `HamidVPN-Pro-v4.7.apk`.
JVM tests: 304, run inside `build.sh` before every build.

Changes in 4.7:
- Creating a Mozilla/Firefox account with a new Gmail was still
  blocked: the v4.4 route only checked "an engine is up", but
  WARP exits at the nearest Cloudflare PoP (usually Tehran,
  exitLoc=IR), so Mozilla still saw an Iranian IP. Arman VPN
  succeeds without the user turning on a VPN because it proxies
  Mozilla auth internally over its own upstream (ideas only,
  GPL, credited; no code copied).
- Now tapping Mozilla sign-in with no suitable exit automatically
  starts an internal sign-in route: Psiphon pinned to Germany
  (supported country), core HTTP proxy serving only the login
  WebView, NO TUN and no user VPN toggle. Exit country is
  verified suitable before sign-in opens; the route stops when
  the login screen closes. If already connected with a suitable
  exit, sign-in opens proxied as before; if connected with an
  unsuitable exit (e.g. WARP IR), the app asks before switching.
- Unproven on a real phone: Psiphon DE connect time on the
  tester's network and Mozilla accepting account creation from
  that exit. Test: sign out of Mozilla, tap sign-in with VPN
  off, create account with the new Gmail; send diagnostics log
  ([firefox:login] lines) on failure.

# Hex Pro VPN 4.6 — light theme, faster WARP, no standalone Aether (2026-12-30)

VersionCode 25, versionName 4.6, minSdk 24, targetSdk 34. Same
package (`ir.hamid.xrayvpn`) and signing certificate as 4.5
(keystore password was rotated in 4.5), installs over 4.5
preserving data. Output APK: `HamidVPN-Pro-v4.6.apk`.
JVM tests: 298, run inside `build.sh` before every build.

⚠ **Firefox feature is unofficial.** Hex Pro VPN is not
affiliated with Mozilla and this is not an official Firefox
feature. Sign in only with your own Mozilla account. Using a
Mozilla account in an unofficial app may conflict with Mozilla's
Terms of Service (ToS); the risk of your account being
restricted or closed is yours. (Owner asked to remove this
warning from inside the app in 4.6; it stays here in the README.)

⚠ **Licensing decision pending (owner).** This project's own
source is MIT, but the APK bundles the Aether core (AGPL-3.0)
and Psiphon tunnel core (GPL-3.0). Distributing that combination
normally requires AGPL/GPL compliance for the whole
distribution. Relicensing or restructuring is an open owner
decision; nothing was relicensed in 4.6. Full index:
`assets/licenses/THIRD-PARTY-NOTICES.txt`.

Changes in 4.6:
- Light theme: Settings → App theme (Dark/Light), persisted,
  dark default, fa/en. Home hero stays dark in both themes;
  sheets/cards/nav/tabs/countries go light with checked contrast.
- Firefox ToS/unofficial warning removed from inside the app
  (kept above in this README); functional info stays.
- Standalone Aether engine removed from UI/selection and the
  auto ladder; legacy stored engine "aether" maps to MASQUE.
  WARP MASQUE/WireGuard unchanged (still powered by the Aether
  core internally; credits/licenses untouched).
- WARP faster connect (per owner-supplied research, flags
  verified against bundled Aether cli.rs; invented flags from
  the research — wg-endpoint-cooldown/half-close/tcp-connect/
  h2-keepalive/h2-timeout — do NOT exist in the bundled core
  and were not used; --masque-sni none also does not exist):
  peer-first short stages before scanning (registered
  assigned_endpoint from aether-masque.toml first, then
  162.159.198.2/.3, 162.159.199.2, port fallbacks
  4443/8095/8443, IPv6), 6-8 s caps; per-stage
  --startup-secs/--validate-secs 10/6 peer, 20/10 scan
  (global 45/12 removed); --reconnect-secs 2; registration
  always --api-address 162.159.137.105 (retry .138.105) +
  --api-sni/--api-host from attempt 1, in parallel with stage
  prep; warm cache peer+SNI+transport per network, 30 min
  TTL, saved only on verified win, ranked by
  time-to-verified; H2 backoff memory 1s→10s→30s→5m→10m;
  transport order by network history; TTFE logged per engine.
  Deferred: parallel H3/H2 race (needs per-process state
  refactor; staged peer-first instead) and app-foreground
  pre-registration/canary.
- Unproven on a real phone: peer-first gateways carrying
  CONNECT-IP data on Irancell/MCI, H3-first on Wi-Fi, warm
  reconnect speed, direct-API registration on filtered DNS,
  light-theme layout on device. Test: install over 4.5,
  toggle Light in Settings, connect Smart on mobile + Wi-Fi,
  reconnect (warm), send diagnostics log (TTFE lines).

## 4.5 notes

Changes (UI/repo workstream):
- Encrypted profile backup export/import in the Profiles tab via
  the system file picker (SAF create/open document).
  AES-256-GCM with an AndroidKeyStore key: a backup only
  restores on the same phone and same install — not another
  device or after uninstalling. Import merges by link, existing
  profiles win; Store storage errors are now shown in the tab
  instead of failing silently.
- Ping-all and lowest-ping run in parallel (pool of 6) with a
  cancel button; cancelling drops queued probes and discards
  late results.
- Accessibility basics: content descriptions on the power
  button (per state), bottom nav (with selected state), icon
  buttons and profile rows; decorative icons/art hidden from
  screen readers.
- Cheaper status refresh: idle home ticks every 2s instead of
  500ms (500ms while connecting/running/on the log tab), and
  unchanged texts are not re-set.
- Backup hardening: `allowBackup=false` kept, plus
  `fullBackupContent` and `dataExtractionRules` XML excluding
  prefs/files/DBs from cloud backup and device transfer.
- Adaptive launcher icon (API 26+) + round icon.
- Repo: `scripts/fetch-deps.sh` (SHA-256-pinned downloads for
  ZXing, AndroidX WebKit, org.json, Aether/Psiphon, Xray; never
  touches signing material), `docs/BUILD.md`, GitHub CI
  (JDK 17, compile sources + resources + JVM tests, no signing),
  `.gitignore`, complete third-party notices index.

Deferred / not yet proven:
- targetSdk 35 (no android-35 jar in toolchain yet).
- Portable (passphrase) backup across devices/reinstalls.
- Full TalkBack pass on a real phone; backup export/import,
  parallel ping cancel, and adaptive icon not yet tested on a
  real phone.
- AGPL/GPL vs MIT licensing decision (see above).

## نسخه ۴.۵ — پشتیبان، پینگ موازی، دسترس‌پذیری، مرتب‌سازی مخزن

⚠ **قابلیت فایرفاکس غیررسمی است.** هکس پرو وابسته به موزیلا
نیست؛ فقط با حساب موزیلای خودت وارد شو. استفاده از حساب
موزیلا در اپ غیررسمی ممکن است با شرایط استفاده‌ی موزیلا
(ToS) ناسازگار باشد و ریسک محدود یا بسته شدن حسابت با
خودت است. همین هشدار بالای تب فایرفاکس هم نمایش داده می‌شود.

- خروجی/بازیابی پشتیبان رمزگذاری‌شده‌ی پروفایل‌ها در تب
  پروفایل‌ها با انتخاب‌گر فایل سیستم؛ فقط روی همین گوشی و
  همین نصب قابل بازیابی است. خطای ذخیره‌سازی دیگر بی‌صدا
  گم نمی‌شود و در همان تب دیده می‌شود.
- تست پینگ همه و انتخاب کم‌پینگ‌ترین به‌صورت موازی (۶تایی)
  با دکمه‌ی لغو.
- توضیح دسترس‌پذیری برای دکمه‌ی اتصال، ناوبری پایین و
  دکمه‌های آیکنی؛ رفرش وضعیت در حالت بیکار سبک‌تر شد.
- بکاپ ابری/انتقال دستگاه برای داده‌های اپ کاملاً بسته شد؛
  آیکن adaptive اضافه شد.
- مخزن: اسکریپت دریافت وابستگی‌ها با بررسی SHA-256،
  راهنمای ساخت، CI گیت‌هاب و فهرست کامل مجوزهای شخص ثالث.
- هنوز انجام نشده: targetSdk 35، پشتیبان قابل انتقال بین
  گوشی‌ها، تست روی گوشی واقعی، و تصمیم نهایی مجوز
  AGPL/GPL در برابر MIT (با صاحب پروژه است).

# Hex Pro VPN 4.4 — Mozilla account creation past the region gate (2026-12-30)

VersionCode 23, versionName 4.4, minSdk 24. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 4.3
preserving data. Output APK: `HamidVPN-Pro-v4.4.apk`.
Tests: 245/245 JVM.

Root cause: Mozilla restricts Firefox VPN / account creation for
Iranian IPs (Iran is not a supported region), and this app is
excluded from its own TUN so the cores' sockets do not loop — so
the Mozilla sign-in WebView always presented the phone's real IP,
even while an engine was connected, and account creation said a
VPN must be active. Arman VPN avoids this by carrying sign-in
over its upstream leg (idea only, GPL-3.0, credited; no code
copied).

Changes:
- Sign-in routing (`FirefoxLoginRoute`, JVM-tested): when an
  engine is connected, the Mozilla sign-in WebView is pointed at
  a new loopback HTTP inbound (127.0.0.1:10809) of the running
  Xray chain via AndroidX WebKit ProxyController, so Mozilla
  sees the engine's exit country. The proxy override is cleared
  when the sign-in screen closes. The HTTP inbound is
  loopback-only, like the SOCKS inbound.
- One-tap path: tapping Mozilla sign-in with no engine up now
  explains the region gate (fa/en) and offers "connect smart and
  continue sign-in" — smart connect runs, then sign-in opens
  automatically through that engine. Continuing without a
  connection stays possible, with the honest warning.
- If the phone's WebView provider cannot take a proxy override,
  sign-in loads directly and the app says Mozilla may still
  block account creation (logged as [firefox:login]).
- AndroidX WebKit 1.11.0 (Apache-2.0) bundled for ProxyController;
  license/credit in assets/licenses.

Not yet tested on a real phone: whether Mozilla accepts account
creation through the engine exit on the tester's network, and
ProxyController support on his WebView provider. Tester script:
sign out of Mozilla, tap sign-in with nothing connected, choose
smart connect, then create the account; send the diagnostics log
([firefox:login] lines) either way.

# Hex Pro VPN 4.3 — Firefox Google sign-in + faster repeat connect (2026-12-30)

VersionCode 22, versionName 4.3, minSdk 24. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 4.2
preserving data. Output APK: `HamidVPN-Pro-v4.3.apk`.
Tests: 237/237 JVM.

Changes:
- Firefox Google sign-in: Mozilla's "Continue with Google" button
  did nothing because v3.4 confined sign-in WebView navigation to
  Mozilla domains. v4.3 allows exactly `accounts.google.com`
  (HTTPS only, no subdomains/look-alikes) for the OAuth leg, via a
  pure-Java, JVM-tested policy (`FirefoxLoginPolicy`). The
  WebChannel JS bridge is still injected/accepted only on the exact
  `https://accounts.firefox.com` origin, and the bridge object is
  removed from the WebView entirely while a Google page is shown.
- Google may still refuse OAuth inside an embedded WebView
  (Error 403 `disallowed_useragent`, its secure-browser policy).
  That page is now detected and an honest fallback panel offers:
  open Mozilla sign-in in the phone browser, return to email
  sign-in in-app, or close and paste a session token in the
  Firefox tab (advanced). The Firefox tab also warns about this
  before sign-in. Whether Google lets the in-app flow through on a
  real phone is unproven; email/password sign-in always works.
- Faster repeat connect (LML VPN idea, ideas only, credited; no
  SNI scanner added): a per-network SNI that already handshook is
  trusted immediately instead of re-probing on every connect,
  saving the probe delay; fragment/plain stages still follow if it
  went stale.
- Home first-run guidance (LML "three steps" idea, ideas only):
  a short three-step hint for new users that disappears for good
  after the first verified connection.

Not yet tested on a real phone.

# Hex Pro VPN 4.2 — all Firefox countries + live protocol on home (2026-12-29)

VersionCode 21, versionName 4.2, minSdk 24. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 4.1
preserving data. Output APK: `HamidVPN-Pro-v4.2.apk`.
Tests: 220/220 JVM.

Changes:
- Firefox countries: the picker was limited because `locked`
  countries were filtered out at parse time. Mozilla's list has
  35 records / 33 countries; only ~6 are free (US, DE, JP, AU,
  AR, ZA, plus recommended/catch-all) and the rest are premium /
  default-browser gated ("locked"). v4.2 keeps every country:
  locked ones show 🔒 and can be selected and tried explicitly
  (honest error if Mozilla refuses), auto mode tries free
  servers first and locked only as fallback, quarantined
  servers are never candidates (their country still lists), and
  the REC recommended pseudo-country merges into Automatic.
  All countries are ping-probed in parallel (pool of 10),
  sorted fastest-first with no-response at the end.
- Home protocol: when connected (especially via انتخاب هوشمند /
  Smart choice) the hero subtitle and the engine summary card
  now name the protocol/engine actually in use (e.g.
  انتخاب هوشمند · WARP · MASQUE, Psiphon over WARP), updating
  live every refresh as auto fallback switches engines; while
  connecting it shows تلاش با <protocol>. Persian and English.

Not yet tested on a real phone; whether Mozilla accepts locked
countries for a free account is unproven.

# Hex Pro VPN 4.1 — preview home + Firefox tab (2026-12-29)

VersionCode 20, versionName 4.1, minSdk 24. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 4.0
preserving data. Output APK: `HamidVPN-Pro-v4.1.apk`.
Tests: 215/215 JVM.

Changes (owner design spec, `preview.html`):
- Home rebuilt exactly as the preview: brand hex logo +
  "Hex Pro VPN" (lilac VPN), radial purple hero
  (#302054 → #15132a → #0b0c16), the three layered mountain
  paths, glass hex power button 148×158dp with violet glow,
  status title/subtitle, and the radius-29 sheet with handle.
- Connection engine editor in the sheet: موتور اتصال heading,
  انتخاب هوشمند (پیشنهادی badge, bolt icon, radio-check) /
  انتخاب دستی (sliders icon); manual groups Psiphon (۳ روش:
  Psiphon, Psiphon over WARP, WARP over Psiphon), WARP
  (۲ روش: MASQUE, WireGuard), Firefox, Aether, Xray — letter
  symbols, counts, arrows, purple chosen subrows.
- Gradient apply button: تأیید انتخاب, or تأیید <engine> in
  manual mode (disabled until an engine is picked). After
  saving, the sheet collapses to the summary card
  (موتور اتصال + current engine + تغییر موتور ‹); tapping it
  reopens the editor with the saved choice. The choice is the
  real saved engine preference; tapping power with the editor
  open confirms the draft first, then connects that engine.
- Hero adapts to real state: connecting (stage subtitle,
  blue-tinted glass, progress arc, stage bar + cancel in the
  sheet), connected/verified (clock, exit country, ping, IP),
  tunnel-up-unverified, and error (message + retry/log in the
  sheet). Idle subtitle shows the saved selection.
- Dedicated Firefox tab in the bottom nav (Home, Profiles,
  Firefox, Tools, Settings): connect/disconnect, select as
  engine, Mozilla sign-in/out, country + ping picker, quota
  and last error — no longer buried in the engines page.
- Persian (default, RTL) and English (LTR) throughout,
  including all new home/Firefox strings. Other tabs and
  features unchanged.

Not yet tested on a real phone.

## نسخه ۴.۱ — خانه‌ی پیش‌نمایش و تب فایرفاکس

نسخه ۴.۱ (versionCode 20)، حداقل اندروید ۲۴، همان پکیج و
کلید امضا؛ روی ۴.۰ نصب می‌شود و اطلاعات حفظ می‌شود.
تست‌ها: ۲۱۵/۲۱۵.

- خانه دقیقاً مثل فایل پیش‌نمایش: لوگوی شش‌ضلعی و Hex Pro VPN
  با VPN یاسی، پس‌زمینه‌ی شعاعی بنفش، کوه‌های لایه‌ای،
  دکمه‌ی شش‌ضلعی شیشه‌ای با هاله‌ی بنفش، عنوان و زیرعنوان
  وضعیت و پنل پایین با گوشه‌های گرد و دستگیره.
- ویرایشگر موتور اتصال داخل پنل: انتخاب هوشمند (برچسب
  پیشنهادی) و انتخاب دستی با گروه‌های Psiphon (۳ روش)،
  WARP (۲ روش)، Firefox، Aether و Xray؛ ردیف انتخاب‌شده
  بنفش می‌شود.
- دکمه‌ی تأیید گرادیانی؛ بعد از ذخیره، کارت خلاصه با موتور
  فعلی و «تغییر موتور» نمایش داده می‌شود و با لمس آن
  ویرایشگر دوباره باز می‌شود. انتخاب ذخیره‌شده همان موتور
  واقعی اتصال است.
- وضعیت واقعی روی خانه دیده می‌شود: در حال اتصال با مرحله،
  اتصال امن با زمان و کشور و پینگ، و خطا با تلاش مجدد.
- تب اختصاصی فایرفاکس در نوار پایین: اتصال/قطع، ورود و خروج
  حساب موزیلا، انتخاب کشور و پینگ، سهمیه و آخرین خطا.
- فارسی پیش‌فرض و انگلیسی مثل قبل در همه‌ی بخش‌ها.

هنوز روی گوشی واقعی تست نشده است.

# Hex Pro VPN 4.0 — UI redesign (2026-12-29)

VersionCode 19, versionName 4.0, minSdk 24. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 3.4
preserving data. Output APK: `HamidVPN-Pro-v4.0.apk`.
Tests: 210/210 JVM.

Changes (owner design spec):
- Decluttered home: logo + settings gear header, dark mountain
  gradient, glass hex connect button (176dp, soft glow), short
  status, one server card (flag/country/engine/ping), combined
  download/upload card with subtle spark chart, collapsible tech
  info (Pro). Empty chart, zero speed, empty IP/ping hidden while
  disconnected.
- Fixed palette: bg #080A14, cards #141625, brand #9061FF,
  lilac #B99AFF, success #35E9BB, connecting #55B8FF,
  error #FF647C, text #F5F5FA, muted #989DB5.
- Bottom nav reduced to 4: Home, Profiles, Tools (speed test,
  diagnostics/log, guide), Settings. Engines moved to a bottom
  sheet from the home server card: Smart choice (default,
  recommended) + Manual with expandable Psiphon / WARP / other
  families (one group open), info (i) explanations, engine
  settings only after selection; scan/new-key stay in Settings.
- Animations 200-350ms: logo/header fade, button press scale,
  connecting orbit (existing), success haptic + pulse, page
  fade/slide.
- Standards: 20dp page margins, 12dp card gaps, 20dp card
  radius, 24dp icons, 1dp borders. System fonts kept
  (Vazirmatn/Inter not bundled).
- Firefox countries screen (new activity): fa/en search,
  automatic first (recommended), flag + name + ping rows sorted
  fastest first, ping bands green <150 / yellow 150-299 /
  red >=300 / gray no-response at the end, retest button,
  purple selected highlight, confirm button. Ping is the best
  TCP connect of up to 2 sampled servers per country.
- Simple / Pro user mode toggle in Settings; Simple is default
  (one-tap, clean), Pro shows banner, speed row and tech info.

Deferred: AMOLED theme, accent picker, IP hide eye, home
widget, Quick Settings tile, connection history, bundled fonts.

## نسخه ۴.۰ — بازطراحی رابط کاربری

نسخه ۴.۰ (versionCode 19)، حداقل اندروید ۲۴، همان پکیج و
کلید امضا؛ روی ۳.۴ نصب می‌شود. تست‌ها: ۲۱۰/۲۱۰.

- خانه‌ی خلوت: هدر با لوگو و چرخ‌دنده‌ی تنظیمات، پس‌زمینه‌ی
  کوهستان تیره، دکمه‌ی شش‌ضلعی شیشه‌ای، وضعیت کوتاه، کارت
  سرور (پرچم، کشور، موتور، پینگ)، کارت مشترک دانلود/آپلود
  با نمودار ظریف و اطلاعات فنی بازشونده. وقتی قطع است نمودار
  خالی، سرعت صفر و IP/پینگ خالی نمایش داده نمی‌شود.
- پالت رنگ ثابت بنفش تیره طبق مشخصات مالک.
- نوار پایین چهار گزینه: خانه، پروفایل‌ها، ابزارها، تنظیمات.
  موتورها در پنل کشویی از کارت سرور خانه: انتخاب هوشمند
  (پیش‌فرض و پیشنهادی) و انتخاب دستی با خانواده‌های
  بازشونده‌ی سایفون/وارپ/سایر، توضیح با آیکون اطلاعات و
  تنظیمات هر موتور فقط بعد از انتخاب آن.
- انیمیشن‌های ۲۰۰ تا ۳۵۰ میلی‌ثانیه و حالت ساده/حرفه‌ای
  (پیش‌فرض ساده).
- صفحه‌ی کشورهای فایرفاکس: جست‌وجوی فارسی/انگلیسی، انتخاب
  خودکار اول، پرچم و نام و پینگ مرتب از کمترین، رنگ‌بندی
  پینگ، تست مجدد، هایلایت بنفش و دکمه‌ی تأیید.

موارد به‌تعویق‌افتاده: تم AMOLED، انتخاب رنگ، مخفی‌کردن IP،
ویجت، دکمه‌ی Quick Settings، تاریخچه‌ی اتصال و فونت داخلی.

# Hex Pro VPN 3.4 — bug-list round (2026-12-29, rebuilt same version)

VersionCode 18 / versionName 3.4 unchanged. Owner bug list fixed:
TLS hostname verification (NetUtil + FirefoxProxy), TUN fd close
(getFd), Firefox TCP DNS, Psiphon failure message, auto MASQUE
stage timeouts 60/60/75s, watchdog generate_204 fallback, cancel
kills WARP registration, H2 flow-control/backpressure + queue cap,
passToken lock, link parsing (/?, + in password, names with spaces,
allowInsecure removed), HTTPS-only subscriptions + dedupe,
QR camera onResume, notification permission (Android 13+),
pingMedian ignores failures, one-shot full-scan retry, speed-test
consistency, English strings, stopAetherOnly off-lock wait,
SOCKS bound to 127.0.0.1 (auth deferred: all local clients are
no-auth), Firefox login navigation/bridge confined to Mozilla.
Tests: 199/199 JVM.

## نسخه ۳.۴ — دور اصلاح باگ‌ها

همان نسخه‌ی ۳.۴ با اصلاح فهرست باگ‌های مالک: بررسی نام میزبان
TLS، بسته‌شدن رابط VPN، DNS روی TCP برای فایرفاکس، پیام خطای
سایفون، مهلت بیشتر مراحل MASQUE، لغو ثبت وارپ، حافظه‌ی H2،
قفل توکن، اصلاح پارس لینک‌ها، اشتراک فقط HTTPS و بدون تکراری،
دوربین QR، مجوز اعلان، پینگ درست و رشته‌های انگلیسی.

# Hex Pro VPN 3.4 — Firefox TLS trust fix (2026-12-29)

VersionCode 18, versionName 3.4, minSdk 24 kept. Same package
(`ir.hamid.xrayvpn`) and signing keystore, installs over 3.3
preserving data. Output APK: `HamidVPN-Pro-v3.4.apk`.

Changes:
- Firefox data-plane TLS: composite trust manager (system roots OR
  bundled GlobalSign roots E46 + R46). Field
  diag on Android 10 showed login/token/Guardian OK and probe 8/8,
  then H2+H1 CONNECT failing with "Trust anchor not found" on
  *.m1.fastly-masque.net:2499 — that leaf chains to the new
  GlobalSign Root E46, absent from older Android stores (present
  in Mozilla NSS, which is why Firefox itself connects). Bundled
  certs are GlobalSign's public CA certs (AIA issuer of the leaf,
  CT-verified). Not trust-all: chain/expiry validation plus HTTPS
  endpoint identification (hostname verification) now explicitly
  enabled in FirefoxProxy.

Unproven until device retest: Firefox CONNECT completing on the
tester's mobile data with the bundled trust anchor.

## نسخه ۳.۴ — فارسی

نسخه ۳.۴ (versionCode 18)، حداقل اندروید همچنان ۲۴. پکیج و
کلید امضا همان قبلی است و روی ۳.۳ نصب می‌شود. فایل خروجی:
`HamidVPN-Pro-v3.4.apk`.

- اصلاح اعتماد TLS فایرفاکس: گواهی سرورهای Fastly به ریشه‌ی
  جدید GlobalSign Root E46 وصل است که در اندرویدهای قدیمی
  نیست و باعث خطای «Trust anchor not found» می‌شد. حالا این
  ریشه داخل اپ هست و کنار ریشه‌های سیستم استفاده می‌شود؛
  بررسی نام میزبان هم فعال است (trust-all نیست).

تا تست دوباره روی گوشی، وصل‌شدن کامل فایرفاکس روی اینترنت
موبایل هنوز اثبات نشده است.

# Hex Pro VPN 3.3 — issue fixes + Firefox/race hardening (2026-12-29)

VersionCode 17, versionName 3.3, minSdk 24 kept. Same package
(`ir.hamid.xrayvpn`) and signing keystore, so it installs over 3.2
preserving data. Output APK: `HamidVPN-Pro-v3.3.apk`.

Changes:
- 15 issue fixes from the v3.2 review round.
- Firefox: CONNECT attempt logging (each attempt recorded for the
  diagnostics report) and H2-first ordering for CONNECT attempts.
- API 24 compatibility fixes, so the declared minSdk 24 is honoured
  on older Android versions instead of only on newer ones.
- Unified Firefox preferences: Firefox settings now live in one
  consistent prefs store instead of being split across stores.
- Strict exit verification: a tunnel is only accepted once the exit
  check strictly verifies, rather than trusting a weaker signal.
- Race generation ids: connect/disconnect work is tagged with a
  generation id so stale workers from a superseded attempt cannot
  overwrite the state of the current attempt.
- Watchdog checking state: the watchdog now also covers the
  checking/verifying state, not only the fully connected state.
- Build hardening (no app behaviour change): `build.sh` no longer
  traces commands (`set -e`, no shell tracing anywhere, including around
  signing), the keystore password is read only from the
  `KEYSTORE_PASS` environment variable (`apksigner --ks-pass
  env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS`; the build fails
  with a clear message if it is unset, and the password is never
  hardcoded or printed), and toolchain paths are configurable via
  environment variables with the previous locations as defaults.
  `--min-api 24` / `--min-sdk-version 24` kept.

Unproven until the next device test / diagnostics report: Firefox
connect on mobile data with the H2-first CONNECT order, strict exit
verification timing on slow networks, and behaviour on a real
API 24 device.

## نسخه ۳.۳ — فارسی

نسخه ۳.۳ (versionCode 17)، حداقل اندروید همچنان ۲۴ (API 24).
پکیج و کلید امضا همان قبلی است، پس روی نسخه ۳.۲ نصب می‌شود و
داده‌ها حفظ می‌شوند. فایل خروجی: `HamidVPN-Pro-v3.3.apk`.

تغییرات:
- رفع ۱۵ ایراد از بررسی نسخه ۳.۲.
- فایرفاکس: ثبت لاگ هر تلاش CONNECT برای گزارش عیب‌یابی و
  اولویت H2 در ترتیب تلاش‌های CONNECT.
- سازگاری با API 24 برای گوشی‌های قدیمی‌تر.
- یکپارچه‌سازی تنظیمات فایرفاکس در یک محل واحد.
- بررسی سخت‌گیرانه‌ی خروجی: اتصال فقط وقتی قبول می‌شود که
  بررسی خروجی به‌طور کامل تأیید شود.
- شناسه‌ی نسل (generation id) برای جلوگیری از تداخل تلاش‌های
  اتصال/قطع هم‌زمان و قدیمی.
- نگهبان (watchdog) حالا حالت «در حال بررسی» را هم پوشش می‌دهد.
- امن‌سازی اسکریپت ساخت: رمز کی‌استور فقط از متغیر محیطی
  `KEYSTORE_PASS` خوانده می‌شود و هیچ‌جا در اسکریپت نوشته یا
  چاپ نمی‌شود؛ مسیرهای ابزار ساخت هم با متغیر محیطی قابل
  تغییرند و مقادیر قبلی پیش‌فرض‌اند.

تا تست روی گوشی واقعی و گزارش عیب‌یابی بعدی، اتصال فایرفاکس
روی اینترنت موبایل و رفتار روی گوشی API 24 هنوز اثبات نشده است.

# Hex Pro VPN 3.2 — Firefox debug + tidy options (2026-12-29)

Tester Hamid: Firefox did not connect on mobile data (3.1), options
UI messy. Firefox: stage-tagged errors [firefox:login|token|guardian|
servers|probe|connect|exit] with HTTP code, shown in panel, persisted
as last error, logged per stage; diagnostics report now includes
Firefox login/control-plane/server-probe/token/guardian stages.
Control-plane retries transient failures (IO/408/5xx, not 406/451/429)
and falls back through a running engine's local SOCKS on block.
CONNECT tries server port then 443, records status line; attempts
capped at 6 probed-reachable servers (0 reachable fails fast at probe
stage). Login WebView injects WebChannel bridge on start/finish/
history + delayed re-inject, logs page errors/session capture.
Options tidy: engines grouped (Psiphon/WARP/other) with section
labels, Firefox countries as chips, advanced grouped
(connection/exit country/app); violet-glass identity kept, fa/en.
Tests 176/176 JVM. Same package/keystore, installs over 3.1.
Unproven: which stage failed for Hamid (next diag report will say),
Firefox connect on mobile data, login capture.

# Hex Pro VPN 3.1 — Firefox engine + WARP speed (2026-12-29)

Firefox engine (manual mode, not in auto ladder): native Java
reimplementation of Firefox IP Protection per foxhole-vpn (MIT,
Dier Cohen) protocol docs — WebView Mozilla sign-in (WebChannel
bridge, 2FA) + paste-session-token fallback, Keystore-wrapped
token storage, HKDF/Hawk FxA OAuth mint, Guardian ProxyPass +
quota (50 GB/month, unofficial disclosure in UI), Remote Settings
server list with locked/quarantined filtered, parallel probe
ranking + per-network remembered server, local SOCKS5 -> Fastly
HTTP CONNECT over TLS (ALPN http/1.1, Bearer pass, one retry on
401 pass refusal), chained via buildSocksChainConfig. Country
picker + quota display fa/en. No multi-account rotation.

WARP speed (armanlife/arman-vpn-client GPL-3.0, ideas only):
SNI-first MASQUE ladder (android.chat.openai.com first, then
openai/ws.chatgpt/www.chess/grok/nodejs/hubspot + Iran names
snapp.ir/digikala.com/aparat.com/varzesh3.com as comma list to
--masque-sni), parallel SNI probe before MASQUE/PoW stages
(4 s cap, 1.5 s preference, empty-SNI last, winner remembered
per network), fragment retune 100-200B/1-3ms, MTU 1280,
cut-short detection recorded per network/engine.
Psiphon v3.0 kept: signature-key overlay, fronted-meek-first,
CDN sets psiphon-akamai,cloudflare,fastly,curated-fronting;
Iran SNI list documented in PsiphonConfig (CDN_SNI_IRAN) and
wired into MASQUE SNI stages (--psiphon-cdn-sni needs own IPs).
Tests 171/171 JVM. Same package/keystore, installs over 3.0.
Unproven on device: Mozilla WebView login (406 risk), Guardian
pass/quota, Fastly CONNECT, SNI probe winner, cut-short timing.

# Hex Pro VPN 3.0 — Psiphon speed (2026-12-28)

Owner: Psiphon connects slowly; more SNI options. Ideas only from
MLM VPN (mlmvpn/mlmvpn_android, GPL-3.0) — per-network method
ranking; no code/engines/design taken, Hex Pro identity unchanged.
Research: psiphon-speed-research.md.

Changes (versionCode 14):
- Psiphon config overlay (--psiphon-config, flag verified in Aether
  v2.5.0 cli.rs; overlay replaces generated keys in psiphon.rs):
  ServerEntrySignaturePublicKey (Psiphon public half, byte-identical
  in WhiteAestherMobile 58fe4ca + MSN-GUARD ee49556) so discovered
  servers persist instead of being discarded; InitialLimitTunnel-
  Protocols fronted-meek-first (CDN-OSSH, FRONTED-MEEK-OSSH,
  UNFRONTED-MEEK-HTTPS-OSSH) for first 15 candidates.
- --psiphon-cdn-sets psiphon-akamai,cloudflare,fastly,curated-
  fronting on Psiphon stages (Iran-prioritised; Akamai fronting best
  in-country per Lantern/Psiphon data, often empty SNI).
- Stage tuning: auto Psiphon 45 s auto-shape + 45 s CDN-only (was
  single 60 s); manual 90 s + 120 s CDN (was 150/210).
- MASQUE SNI stages: ws.chatgpt.com + www.chess.com (field intel
  2026-12-28 MCI: H2 chess.com SNI, all IPv6 gateways answered).
- Known-good MASQUE gateways dialled directly on mobile data when
  no remembered endpoint: 162.159.198.2:443, [2606:4700:103::1]:443,
  162.159.199.1:443 (MCI H3-opener intel; short caps).
Deferred: embedded server entries (no safe fresh source bundled),
own CDN IP+SNI stage (--psiphon-cdn-sni only pairs with own IPs; no
verified edge IP list), tactics re-enable in chained/cdn shapes,
ExchangeObfuscationKey (single-source verification only).
Tests 157/157 JVM. Same package/keystore, installs over 2.9.2.
Unproven on device: real Psiphon connect time, chess SNI on MCI,
known-good peer H2 dials, overlay acceptance by bundled core.

# Hex Pro VPN 2.9.2 — MASQUE stall fix (Maman log 2026-12-28)

Evidence: Samsung SM-A346E, Wi-Fi, UDP blocked, no IPv6 route.
Only WireGuard connected. MASQUE cached gateways (6) all dead and
re-verified ~5 s each on EVERY stage; fresh turbo/balanced/ironclad
scans (2100 candidates, Cloudflare SNIs) found no gateway.
Psiphon-over-WARP failed only because its MASQUE leg failed.

Changes (versionCode 13):
- Only the first MASQUE/PoW stage uses --quick-reconnect (cached
  ring); later stages use --no-quick-reconnect so dead gateways are
  not re-verified repeatedly.
- New MASQUE stage with --masque-sni ws.chatgpt.com (UAC evidence;
  flag verified in Aether v2.5.0 cli.rs) in manual and auto plans.
- Auto Wi-Fi order: masque -> warp -> psiphon (WG proven where
  MASQUE finds nothing); auto Psiphon single 60 s stage.
- Auto MASQUE caps shortened (30/45/45 s) for fast fallthrough.
Tests 149/149 JVM. Same package/keystore, installs over 2.9.1.

# Hex Pro VPN 2.9.1 — launch crash fix

2.9 crashed on launch in Persian (the default): MainActivity.dir()
and chevFwd() called themselves in the Persian branch
(`I18n.EN ? ... : dir()`), infinite recursion / StackOverflowError
before the first frame. Fixed to return LAYOUT_DIRECTION_RTL /
CHEV_L directly; chevBack() likewise made explicit. No other
changes. versionCode 12, same package/keystore, installs over
2.9/2.8 preserving data. Tests 148/148 JVM.

# Hex Pro VPN 2.9

2.9 adds in-app links, an English language option and a bottom-nav
label centering fix. Package `ir.hamid.xrayvpn`, signing key and
label unchanged, installs over 2.8 preserving identity/key/profiles.
Small «© Hamid Qashqaei» line kept.

- **Links:** Telegram channel https://t.me/hexprovpn and GitHub
  https://github.com/qashqaeihamid6-ai/Hex-Pro-VPN as tappable pills
  on the home footer (above the copyright line), advanced settings
  and guide footer; they open in Telegram/browser via ACTION_VIEW.
- **English language:** switcher (فارسی / English) in advanced
  settings, persisted in the `lang` preference; Persian remains the
  default. English mode is full LTR (layout/text direction, forward
  and back chevrons flip, Latin digits, English country names).
  Implementation: Persian literals stay the source strings; the new
  `I18n` table (349 entries) maps them to English and `tv()`/`toast()`
  plus dynamic status/stage/engine strings translate through
  `I18n.t()`, with Persian fallback for anything unmapped. Engine
  logic untouched. Changing language recreates the activity.
- **Bottom-nav labels centered:** labels were wrap-content with
  start-aligned RTL text and rendered slightly right-shifted under
  their icons. Labels now span the full item width with centered
  gravity/text-alignment, no side padding and no font padding;
  icons get explicit CENTER_HORIZONTAL gravity. Centered in both
  RTL and LTR by construction.
- Tests: 148/148 JVM (13 new i18n checks: fa passthrough, EN nav/
  engine labels, fallback, table size). APK contents and signature
  v2+v3 verified; signer cert identical to 2.8.
- Honestly unproven on device: English LTR layout on a real phone
  (some physical side paddings were tuned for RTL), link opening
  into Telegram, nav label centering visually, language switch
  while connected.

# Hex Pro VPN 2.8

2.8 is a connection-speed release; the 2.7 violet-glass UI is
unchanged. Package `ir.hamid.xrayvpn`, signing key and label
unchanged, installs over 2.7 preserving identity/key/profiles.
Small «© Hamid Qashqaei» line kept.

Evidence: contact's Irancell test — our app connected but slower
than UAC. UAC PoW log: MASQUE H2 ready ~5.9 s after request
(IPv6 gateway, no fragmentation), Psiphon connected ~3.1 s later,
~9.1 s total; reconnect reusing the saved clean gateway ~5.7 s.
All flags below verified against Aether v2.5.0 CLI source
(`research/aether/aether/src/cli.rs`): `--dual`, `--peer`,
`--noize firewall` (core MASQUE default), `--fragment` off by
default, `--startup-secs`, `--validate-secs`, `--quick-reconnect`.

- **Fast first stage (masque + psiphon-warp, auto and manual):**
  plain MASQUE H2, `--dual` (IPv4+IPv6 from the start, not only
  ironclad last), turbo early-stop scan, `--noize firewall`, NO
  fragmentation. The old fragment+gfw stage stays as fallback.
  Auto caps: masque 30 s fast / 60 s fragment; psiphon-warp 45/75 s.
- **Remembered gateway dialled directly:** per-network last
  endpoint (now captured only from the core's "using cloudflare
  edge"/forced-peer/cached-gateway lines, IPv6 included) is tried
  first via `--peer` (skips scanning) with a short cap
  (15 s masque / 30 s psiphon-warp / 20 s warp). This also avoids
  the core quick-reconnect ring verifying up to 8 cached gateways
  sequentially at 5 s each.
- **Mobile auto order:** with no remembered engine, mobile data
  starts with psiphon-warp (PoW), then psiphon, warp-psiphon,
  masque, warp, gool — direct scans found zero candidates on
  Irancell. Wi-Fi/fixed still lead with MASQUE. Remembered engine
  still first everywhere.
- **Psiphon country window:** chosen-country first pass capped at
  15 s (psiphon) / 30 s (chained) in auto, 45/75 s manual, then
  auto-region retry (was 75/110 s; UAC tries ~10 s then any).
- **Core timeouts:** `--startup-secs 45 --validate-secs 12`
  (was 120/25; core defaults 30/10) so dead gateways are dropped
  sooner.
- **Exit verification no longer blocks TUN:** probing starts only
  once the core validated the tunnel or opened SOCKS, one 4 s
  trace probe, no generate_204 fallbacks after core validation,
  6 s grace then core validation is trusted (was: sequential
  probes up to ~18 s/loop + 20 s grace). warp=off still rejected.
  Exit IP/country refreshes immediately in background after TUN
  up, then every 30 s.
- **Shorter auto caps:** psiphon 90 s / CDN 150 s (was 150/210),
  warp-psiphon 150 s without fragment (H2 leg is inside Psiphon),
  gool 75 s with `--dual`; warp auto adds `--dual`.
- Not adopted: UAC's `ws.chatgpt.com` SNI (core `--masque-sni`
  exists, but default SNI already worked on Wi-Fi/Irancell via
  Psiphon paths; changing SNI is a separate experiment), parallel
  engine racing (single core/TUN ownership; sequential fast-first
  order instead).
- Tests: 135/135 JVM (20 new/updated speed checks). APK contents
  and signature v2+v3 verified; signer cert identical to 2.7.
- Honestly unproven on device: actual Irancell connect time,
  plain-H2-without-fragment success rate there, IPv6 gateway
  availability, --peer stage hit rate, region-window timing.

# Hex Pro VPN 2.7

2.7 is a complete UI redesign to the owner's violet-glass reference
design (13 reference images supplied 2026-12-28). Presentation only:
all 2.6 engines/flows unchanged (auto ladder + per-network memory,
Psiphon country fallback, QR scanner, log/diagnostics, profiles,
speed test). Package `ir.hamid.xrayvpn` and signing key unchanged,
installs over 2.6 preserving identity/key/profiles.

- **Theme:** deep violet/indigo (`#0B0714` bg), glassy dark cards with
  hairline violet borders, ~26-28dp corners, soft glow. State accents:
  violet disconnected, blue connecting, teal connected.
- **Home:** code-drawn mountain/valley hero (gradient sky, stars,
  orbit ring, layered ridges, valley road glow; violet/blue/teal by
  state, no bitmap assets) with a large glossy hexagonal power button
  (gradient body, sheen, gradient edge, glow, power glyph, connecting
  progress ring + rotating arc). Top bar hex-power logo + «Hex Pro»
  white / «VPN» accent, status pill. Big status title + subtitle/
  timer. Server card (flag circle drawn in code for NL/DE/FR/IR/SE/
  CH/CA/US/GB + globe fallback, ping + signal bars, engine, IP),
  «کمترین پینگ» card (connecting: stage card with progress bar +
  cancel), combined download (teal) / upload (violet) card with
  rates, sparklines, totals, quiet speed-test row.
- **Bottom nav:** floating rounded bar, 6 items RTL (VPN shield,
  موتورها chip, تست سرعت gauge, راهنما book, پروفایل person, لاگ doc),
  selected pill + glow indicator; accent follows home state on the
  home tab, violet elsewhere.
- **Engines:** chip illustration, highlighted «انتخاب خودکار» card,
  «انتخاب دستی» grouped radio list with icon tiles, «تنظیمات پیشرفته»
  row. New **advanced sub-page**: scan-mode list (سریع Turbo / متعادل
  Balanced / کامل Thorough / تأییدشده Verified / اتصال آزمایشی
  Ironclad) with highlighted selection, «کشور خروجی سایفون» expandable
  selector with flag rows, violet gradient «اسکن دوباره و اتصال»,
  لاگ و عیب‌یابی + ساخت کلید جدید WARP rows, on-device key note.
- **Speed:** log-scale gauge (0-1000 Mbps, teal→blue→violet) drawn in
  code, stats card, route card, gradient start/again button.
- **Guide:** quick-start gradient card with numbered steps, FAQ
  accordion (5 questions, real answers incl. credits), about/licenses
  expandable row with dynamic version.
- **Profiles:** empty state with folder illustration, gradient QR
  scan + outline add buttons, ping-all row, info card; profile list
  radio rows, long-press delete.
- **Scanner:** violet restyle, back + flashlight (torch toggle via
  CaptureRequest FLASH_MODE_TORCH) circles, corner-bracket frame with
  sweeping scan line, instructions, outline cancel. Camera2/ZXing
  decode logic unchanged.
- **Diagnostics:** shield-pulse illustration, gradient diagnostics
  card with 4 tiles (هسته/DNS/API/Endpoint), copy report, events log
  card with refresh, copy/share footer, masked-keys note.
- **Dialogs:** add-config and new-key are now bottom sheets (handle,
  close, illustration, gradient confirm + outline cancel); delete
  confirm same sheet style.
- **Copyright:** small subtle «© Hamid Qashqaei» line under home
  content, advanced page, and guide/about.
- **Launcher icon:** regenerated violet glossy hex-power on dark
  violet (192x192 xxxhdpi).
- New code: `UiViews.java` (hero, hex button, flags, signal, radio,
  gauge, illustrations, scan frame — all hand-drawn, zero raster
  assets); MainActivity rewritten presentation layer; IconView
  extended (icons 25-45). Persian RTL forced as in 2.4 fix.
- Tests: JVM 115/115 (107 from 2.6 + 8 new advanced-page data-source
  checks: scanFa labels, region list/labels, diagnostics header).
  APK contents verified (libgojni/libaether/libpsiphon arm64+armv7,
  licenses incl. ZXing, extractNativeLibs=true, label "Hex Pro VPN",
  CAMERA permission), apksigner v2+v3 verified.
- Package `ir.hamid.xrayvpn`, versionCode 9 / 2.7, same signing key.
  Final APK: `~/workspace/your_files/HamidVPN-Pro-v2.7.apk`
  (59,549,425 bytes, SHA-256
  31a89a89261ac37b598650131f96a2571fe28c4a3714a199b33031c8a9a22f7b).
- Preview renders (from implementation values, NOT device
  screenshots): `~/workspace/your_files/hex-pro-vpn-screens-v27/`
  (home disconnected/connected, engines, advanced).
- Not yet proven on a real phone: the whole redesign (hero/button
  rendering, advanced sub-page navigation, bottom sheets, torch
  toggle, gauge) needs his real-phone test (no device here).
  Connection logic untouched, so 2.5/2.6 connection behaviour should
  carry over, but that is unproven for 2.7 specifically.

## 2.6 (previous)

2.6 is driven by real-phone results on v2.5 (2026-12-27, Redmi Note 7 /
Android 10): Wi-Fi all engines connect; Irancell mobile data only
Psiphon paths connect, direct MASQUE scans find zero candidates (DPI),
and auto burned ~5 minutes rescanning before falling back to Psiphon.

- **Fast auto fallback:** in auto mode each direct-scan engine gets one
  short stage (MASQUE: single turbo H2, 60 s cap; psiphon-warp/gool:
  single turbo; warp: thorough/ironclad capped to balanced). A
  zero-candidate scan log line ends the stage immediately
  (ScanPlan.isZeroCandidateScan) instead of waiting out the budget
  while the core rescans. Manual engine choice keeps the full
  thorough/ironclad ladder.
- **Per-network memory:** last successful engine (+endpoint) is stored
  separately for Wi-Fi / mobile data / fixed (ConnectivityManager
  transport, looking past VPN). Auto starts with that engine on that
  network type, normal ladder as fallback; log/status show
  «آخرین اتصال موفق روی این شبکه: …». Diagnostics report shows the
  current network type and remembered engine.
- **WireGuard thorough fix:** Aether v2.5.0 has no scan-budget/early-
  exit CLI flag; thorough has target_successes=0 and a 250 s (WG) /
  300 s (MASQUE) core deadline, and several v2.5 app stage budgets
  were shorter than the core deadline, so thorough stages were killed
  before selecting a candidate. Stage budgets now derive from the
  core deadline table (ScanPlan.scanDeadlineMs) + validation margin;
  manual WG leads with verified (target 6, 60 s) and keeps thorough
  as a wide fallback that can actually finish.
- **Diagnostics header** now shows the real dynamic versionName
  (was hardcoded "Hamid VPN Pro 2.3").
- **Rename to Hex Pro VPN:** launcher label, app bar, diagnostics
  header, guide/about (dynamic version), notification and VPN session
  name. Package `ir.hamid.xrayvpn` and signing key unchanged, so it
  installs over 2.5 preserving identity/key/profiles.
- **Icons:** new launcher icon (emerald hexagon ring + power core on
  charcoal-navy, clean/minimal); in-app HEX brand glyph in app bar and
  nav, distinct engine glyphs (auto bolt, Psiphon spiral, PoW chain
  links, routed-through-Psiphon path, MASQUE orbit, WireGuard key,
  gool tunnel, Xray chip), slightly finer consistent stroke. v2.4
  layout/design system otherwise unchanged.
- **Psiphon country selection:** codes verified correct — app passes
  DE/GB/NL/US/CA/FR/SE/CH as --psiphon-region, core uppercases/
  validates and sets EgressRegion; all are in the core's logged
  egress list. The problem was no fallback: US/CA/FR/SE/CH have fewer
  servers and a chosen region could hang (core ready timeout 180 s)
  then fail. Now a chosen region gets a bounded first pass
  (75 s psiphon-only, 110 s chained modes), then one retry with auto
  region and a Persian log/UI notice. Region is only passed to
  Psiphon modes. Region list lives in ScanPlan.psiphonRegions()
  (single source, mapping tested for all countries).
- **QR scan for Xray configs:** «اسکن QR کانفیگ» button in profiles;
  Camera2 preview screen in the Hex design language (Persian RTL,
  emerald scan frame, cancel), runtime CAMERA permission with Persian
  explanation/denied message, ZXing core 3.5.3 decoder bundled
  (Apache-2.0, Maven Central sha1-verified, license in
  assets/licenses; no Play Services). Decoded content goes through
  QrContent + LinkParser: vless/vmess/trojan/ss/socks links (multiple
  imported, first selected), subscription URLs fetched/imported,
  invalid QR shows a Persian error and scanning continues.
- Fatal-config-error fast stop from 2.5 kept.
- Tests: JVM 107/107 (45 new: auto caps, zero-candidate detection,
  per-network auto order, scan deadlines, diagnostics header, region
  mapping for all 8 countries, QR content single/multi/subscription/
  invalid, ZXing encode-decode roundtrip). Test compile needs
  libs/zxing-core-3.5.3.jar on the classpath.
- Package `ir.hamid.xrayvpn`, versionCode 8 / 2.6, same signing key.
  Final APK: `~/workspace/your_files/HamidVPN-Pro-v2.6.apk`
  (59,524,849 bytes, SHA-256
  04c845d1d6b4e81f0f5853278ecbc2887e70e7511b5bf1147852550b80bee4c6),
  apksigner v2+v3 verified, contents verified (libgojni/libaether/
  libpsiphon arm64+armv7, licenses incl. ZXing, extractNativeLibs=true,
  label "Hex Pro VPN", CAMERA permission).
- Not yet proven: Irancell auto timing/memory and region fallback,
  and the camera QR flow, need his real-phone test (no device here).

## 2.5 (previous)


2.5 fixes the real "doesn't connect" root cause found in the contact's
diagnostics log (2026-12-27, Redmi Note 7 / Android 10 / Wi-Fi): every
chained engine's tunnel validated (Psiphon-over-WARP and gool both
verified NL/AMS exit), then Xray rejected the generated chain config —
`SOCKS outbound "settings.servers" has been removed and migrated to
flat "settings"`. `ConfigBuilder.buildSocksChainConfig` (the single
shared path for all Aether/Psiphon engines) still emitted the old
`settings.servers[...]` nesting; LinkParser profiles were already flat.
Fix: flat `settings: {address, port}`. Audit against the real Xray
26.12.22 linux binary (`xray run -test`) also found the HTTP/h2
transport removed, so h2/http links now emit XHTTP stream-one; all
generated configs (chain, vless reality/ws/grpc/xhttp/httpupgrade/h2,
vmess, trojan, ss, socks; VPN + delay variants) pass `Configuration OK`,
and an end-to-end linux chain test (app chain config -> local SOCKS
server -> HTTP target) returned 200. The auto ladder now aborts on a
shared generated-config error instead of retrying every engine.
UI unchanged from 2.4. Tests: JVM 62/62 (9 new regression checks).
Package `ir.hamid.xrayvpn`, versionCode 7 / 2.5, same signing key,
installs over 2.4 preserving data. Final APK:
`~/workspace/your_files/HamidVPN-Pro-v2.5.apk` (59,242,065 bytes,
SHA-256 c222b909a1912854b65129f5ccd4583d12a91f0c7315c7a35aadf4dca697645a),
apksigner v2+v3 verified. Not yet tested on a real phone.

## 2.4 (previous)

Android VPN with real engines, Persian RTL UI. 2.4 is a complete visual
redesign (owner called the 2.3 look amateur): minimal charcoal-navy base,
flat surfaces with hairline borders, one emerald accent, large circular
connect control with a thin status/progress ring, status pill in the app
bar, one tidy server card (selected config + exit country/IP/ping), quiet
lowest-ping row, thin traffic sparklines, engine list rows with icon
tiles, floating rounded bottom navigation, new launcher icon. All
engines, flows, stored identity/key/profiles and controls are unchanged
from 2.3; only the presentation layer (MainActivity + launcher icon)
was rebuilt, plus the two fixes below.

- Package `ir.hamid.xrayvpn`, versionCode 6 / 2.4, minSdk 24, targetSdk 34.
  Same signing key as v1, so it upgrades over 2.3 preserving data.
- Final APK: `~/workspace/your_files/HamidVPN-Pro-v2.4.apk` (~57 MB; both
  arm64-v8a and armeabi-v7a cores inside), apksigner verify v2+v3.

## 2.4 bug fixes (reported by the Telegram contact on 2.3)

- "All icons moved to the left": root cause was RTL handling — only
  horizontal rows set layoutDirection=RTL, while vertical containers
  (cards, page column) had none, so on an LTR-locale phone wrap-content
  icon rows/titles stuck to the left edge of their cards. Fix: the app
  forces the fa locale at startup (START = right everywhere), every
  container explicitly sets layoutDirection=RTL, text views use
  TEXT_ALIGNMENT_VIEW_START, and physical padding sides next to icon
  tiles were corrected. supportsRtl=true was already in the manifest.
- "Doesn't connect" (no diagnostics report yet): connection path
  re-audited (engine start, free-port binding, exit verification, error
  surfacing). Concrete fixes: a second START while a connect is in
  flight is now ignored instead of racing two workers over the core/TUN,
  `running` is cleared when a reconnect starts, and the home error card
  gained a direct «مشاهده‌ی لاگ و تشخیص خودکار» button so the failure
  report is one tap away. Engine logic otherwise untouched; whether it
  connects on his network remains unproven without his diagnostics
  report / a real-phone test.
- Tests: JVM unit 53/53. APK contents verified (libgojni/libaether/
  libpsiphon for arm64+armv7, licenses, extractNativeLibs=true).
  Not tested on a real device.

## 2.3 (previous)

## Engines (all real, no placeholder modes)

- **auto**: MASQUE (HTTP/2 first) -> Psiphon (no WARP key/scan
  needed) -> WARP WireGuard -> WARP over Psiphon -> Psiphon over WARP
  -> Aether gool -> Xray profile; first mode whose tunnel verifiably
  carries traffic wins.
- **psiphon**: Psiphon alone (`--psiphon-only`), no WARP key and no
  endpoint scan; CDN-fronted meek fallback stage. Exit region selectable.
- **psiphon-warp**: Psiphon over WARP (PoW, like UAC SNI Spoofer's PoW
  engine): MASQUE HTTP/2 base, Psiphon carried inside, exit is Psiphon.
- **warp-psiphon**: WARP over Psiphon (`--psiphon-reverse`): key
  registration and endpoint scan dial out through Psiphon, bypassing a
  filtered registration API / scan on the local network.
- **masque**: Aether core, WARP over MASQUE (HTTP/3, HTTP/2 fallback in
  core). Key generation, device registration, endpoint scan and config
  are fully automatic; identity persisted in app files (`aether/` dir).
- **warp**: Aether core, WARP over WireGuard, same automation.
- **aether**: Aether gool mode (WireGuard inside MASQUE via NAT64).
- **xray**: user profiles vless/vmess/trojan/ss + subscription, ping test,
  lowest-ping selection.

Aether modes run the core as a local SOCKS5 (127.0.0.1:18191); Xray's TUN
inbound forwards device traffic into it. The app is excluded from the TUN
so core sockets do not loop. Exit IP/country/ping come from
`cloudflare.com/cdn-cgi/trace` through the tunnel and refresh every 30 s.
Speed test (ping/download/upload) uses speed.cloudflare.com through the
tunnel when connected. Rescan (`--no-quick-reconnect`) and new-key
(identity wipe + re-register) buttons are in the engines tab. Scan modes:
turbo / balanced / thorough / verified / ironclad.

## 2.3 LML-VPN order + probe fix + green theme

User still could not connect on 2.2 and pointed at LML-VPN
(https://github.com/nukesamp-crypto/LML-VPN, GPL-3.0). Its Android
source tree is not in the repo (docs/BUILD.md); the desktop Aether
engine (AetherST fork) was read as text. No code taken; idea credit in
assets/licenses/LML-IDEA-CREDIT.txt and the guide tab. Techniques
adopted / bugs fixed:
- MASQUE order H2 -> H3 -> WG (LML auto), turbo scan + gfw noize +
  fragment on stage 1, ironclad+dual-stack last; auto ladder starts
  with MASQUE, Psiphon second.
- Exit probe rewritten like LML's: raw HTTP CONNECT to the core's
  --http-proxy (or raw SOCKS5 with domain-name addressing, so DNS
  resolves inside the tunnel — v2.2's HttpURLConnection SOCKS probe
  resolved names locally and could reject a healthy tunnel on
  poisoned DNS), Cloudflare trace with warp=on/plus required for
  WARP modes (warp=off = leak, rejected; Psiphon/Xray accept
  warp=off), generate_204 fallbacks (cp.cloudflare.com, gstatic),
  and acceptance of the core's own "tunnel validated (end-to-end)"
  / "psiphon is ready" marker after a grace period when probe
  destinations are blocked (gool requires the inner marker).
- Free local ports per run for core SOCKS/HTTP/Psiphon (fixed
  18191/18192 could be held by another VPN app -> core bind death).
- No forced -4 (dual-stack stage added); --startup-secs 120 /
  --validate-secs 25 instead of the core's tight 30/10 defaults.
- Identity file names fixed to the core's identity_path(): WG =
  aether.toml (v2.2 looked for aether-wg.toml, never existed, so WG
  re-registered every connect), gool = aether-masque-gool.toml.
- Early core death now reports exit code + last log line and is
  classified in Persian (exec/bind/registration/endpoint).
- New "تشخیص خودکار" in the log tab: executes both cores, checks
  identity files, DNS, registration API by name and direct IP, TCP
  to known MASQUE edges, UDP/DNS, local SOCKS bind; copy/share
  report with no credentials.
- Deep green background/cards/map, organized 2-column engine grid
  with equal cells and centered 30dp icons, uniform 24dp icon rows
  and nav icons.

Tests: JVM unit 53/53 (13 new: trace parse/acceptance per mode,
identity files, exec/bind failure classification, H2-first order).
APK contents + extractNativeLibs=true verified, apksigner v2+v3.
Not tested on a real device; user test order: diagnostics first,
then Psiphon, then auto, send the diagnostics report if it fails.


## 2.2 Psiphon + deeper scan/key fix

User still could not find endpoint/key on 2.1 and asked for the Psiphon
tunnel like UAC SNI Spoofer. Root findings/fixes:
- The Aether v2.5.0 Android binary has the Psiphon flags but needs the
  separate psiphon-tunnel-core binary; the official release tarballs ship
  it under `pt/` and 2.1 did not bundle it. 2.2 bundles it unmodified as
  `libpsiphon.so` (arm64+armv7, same checksum-verified tarballs) and
  passes `--native-lib-dir` + `--psiphon-dir` on every core run.
- TUN loop ruled out and kept safe: TUN is only established after the
  tunnel verifiably carries traffic, and the app package is excluded via
  addDisallowedApplication, so registration/scan sockets never enter it.
- Registration now has a DNS-poisoning fallback attempt: dials a known
  Cloudflare API address directly (`--api-address 162.159.137.105`) with
  the real SNI/Host kept. warp-psiphon registers through Psiphon instead.
- New in-app diagnostics page (لاگ tab): timestamped live log of key
  registration, endpoint scan and Psiphon/WARP stages, copy/share, with
  private keys/tokens/UUIDs masked (ScanPlan.maskLog).
- No code taken from UAC (AGPL-3.0); PoW behaviour is implemented with
  the Aether core's own --psiphon chain mode. Credit in guide + assets.

## 2.1 scan/key fix

v2.0 gave registration+scan one fixed 120 s budget and never enabled the
core's filtered-network countermeasures, so on Iranian networks the scan
was killed before finishing ("endpoint/key not found"). 2.1:
- provisions the WARP identity as its own step (`--register` +
  `--fragment`, one retry), skipped when a saved identity exists;
- runs a staged fallback ladder per engine (cached endpoint/user scan ->
  MASQUE over HTTP/2 TCP with fragmentation + gfw noize -> thorough/
  ironclad), each stage with its own 90-240 s budget; auto mode caps at
  two stages per engine;
- always passes `--fragment` so the cloudflareclient.com SNI ClientHello
  is fragmented (the core documents this for Iran);
- shows live scan progress (stage, elapsed, core log line) and a precise
  Persian failure explanation with a one-tap thorough rescan;
- hand-drawn vector icon set, glass gradient cards, pulsing dotted map,
  power-button stage-progress ring, smooth live sparkline charts.
Staged fallback + live path idea inspired by UAC SNI Spoofer for Android
(Floxu1, AGPL-3.0, https://github.com/Floxu1/UAC-SNI-Spoofer-Android);
no code was taken from it. Credit ships in assets/licenses/ and the
guide tab.

## Cores and licenses

- Aether v2.5.0, CluvexStudio, AGPL-3.0:
  https://github.com/CluvexStudio/Aether — official Android release
  binaries (`aether-android-arm64/armv7.tar.gz`), SHA-256 verified against
  the release `.sha256` files, bundled unmodified as `libaether.so`.
  Full AGPL text + third-party notices ship in the APK under
  `assets/licenses/`; attribution and source link are in the guide tab.
  This app's own source lives beside this README.
- Xray core via AndroidLibXrayLite v26.12.22 (MPL-2.0):
  https://github.com/2dust/AndroidLibXrayLite
- Not affiliated with Cloudflare.

## Build

`KEYSTORE_PASS='...' ./build.sh` — the keystore password must be
supplied via the `KEYSTORE_PASS` environment variable (never
hardcoded in the script; the build stops with a clear error if it is
unset). Defaults: JDK/SDK from `../vpn-app/toolchain`, build-tools 35
from `../vpn-app-xray/android-sdk`, Xray classes/native libs from
`../vpn-app-xray/xray`, Aether binaries from `./cores`. Toolchain
paths can be overridden via `TOOLCHAIN`, `JAVA_HOME`, `BUILD_TOOLS`,
`ANDROID_JAR`, `XRAY_DIR`, `KEYSTORE` and `OUTPUT_APK` environment
variables. Output: `~/workspace/your_files/HamidVPN-Pro-v3.4.apk`.

## Tests done

- JVM unit tests 40/40 (25 prior + auto ladder starts with no-key
  Psiphon, Psiphon stage plans, log masking): link parsing, VPN config generation, SOCKS-chain
  config, flag/country, plus the 2.1 ScanPlan ladder (fragment/h2/
  ironclad stages, growing budgets, auto cap, register targets, identity
  file name, Persian progress/failure classification).
- Every new core flag (--register/--fragment/--h2/--noize/ironclad scan)
  verified against the Aether v2.5.0 CLI source in research/aether.
- Sandbox end-to-end with the official Aether v2.5.0 linux binary:
  automatic MASQUE identity provisioning succeeded (key generation,
  device registration, MASQUE key enrollment, WARP enabled, identity
  saved). Endpoint scan could not complete in the sandbox because its
  egress proxy blocks direct UDP; on a real network the same core scans
  and connects (that is its normal mode of operation).
- APK signature verified (v2+v3); contents inspected; no user credential
  or config bundled.
- Sandbox Psiphon-only run with the official Aether v2.5.0 linux binary:
  core found and launched psiphon-tunnel-core and began connecting, but
  the sandbox egress proxy breaks Psiphon's server-list TLS download, so
  no tunnel could complete here (environment limit, not app code).
- Not tested: real Android device/emulator (none available), so TUN
  establishment, Aether process exec from nativeLibraryDir, and the UI
  were not exercised on-device. First connect on the user's phone is the
  final confirmation.
