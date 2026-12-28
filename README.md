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

# Hex Pro VPN | هکس پرو وی‌پی‌ان 🛡️

اپلیکیشن اندرویدی وی‌پی‌ان با رابط فارسی راست‌چین (و گزینه‌ی زبان انگلیسی) و چند موتور اتصال؛ بدون نیاز به سرور شخصی و بدون اشتراک.

📣 کانال تلگرام: https://t.me/hexprovpn

**© Hamid Qashqaei**

## موتورهای اتصال

| موتور | توضیح |
|---|---|
| **خودکار (Auto)** | بهترین موتور را بر اساس نوع شبکه (وای‌فای/داده موبایل) و سابقه‌ی اتصال موفق انتخاب می‌کند و در صورت شکست، سراغ گزینه‌ی بعدی می‌رود. |
| **سایفون (Psiphon)** | اتصال مستقیم با هسته‌ی سایفون؛ روی داده‌ی موبایل ایرانسل تست‌شده و پایدار. امکان انتخاب کشور خروجی. |
| **سایفون روی وارپ (Psiphon over WARP)** | اول تونل وارپ (MASQUE) برقرار می‌شود، بعد سایفون از داخل آن رد می‌شود؛ سرعت و پایداری بالا. |
| **وارپ روی سایفون (WARP over Psiphon)** | برعکس حالت قبل؛ برای شبکه‌هایی که وارپ مستقیم در آن‌ها بسته است. |
| **وارپ MASQUE** | پروتکل MASQUE کلادفلر (HTTP/2 و HTTP/3) با اسکن خودکار اندپوینت و کلید. |
| **وارپ WireGuard** | پروتکل WireGuard روی شبکه‌ی وارپ کلادفلر با اسکن خودکار اندپوینت. |
| **gool (Aether)** | موتور Aether با اسکن سریع اندپوینت، فرگمنت و نویز ضد فیلترینگ. |
| **Xray** | پشتیبانی از کانفیگ‌های شخصی VLESS / VMess / Trojan / Shadowsocks / SOCKS با وارد کردن لینک، اشتراک (Subscription) یا اسکن QR. |

## روش اتصال

1. اپ را نصب و باز کنید.
2. موتور را روی **خودکار** بگذارید (پیشنهاد ما) یا موتور دلخواه را از صفحه‌ی موتورها انتخاب کنید.
3. دکمه‌ی اتصال را بزنید و اجازه‌ی ساخت VPN اندروید را تأیید کنید.
4. اپ به‌صورت خودکار اندپوینت و کلید سالم پیدا می‌کند؛ آخرین اندپوینت و موتور موفق برای هر شبکه (وای‌فای/موبایل) ذخیره می‌شود تا اتصال بعدی سریع‌تر باشد.

### نکات مهم

- روی **داده‌ی موبایل** (مثل ایرانسل) حالت خودکار با سایفون روی وارپ شروع می‌شود؛ روی **وای‌فای** با MASQUE.
- اگر کشور خاصی برای سایفون انتخاب کنید و آن کشور در دسترس نباشد، اپ بعد از چند ثانیه خودکار کشور دیگری را امتحان می‌کند.
- هویت و کلیدهای وارپ روی خود گوشی ذخیره می‌شوند و با آپدیت اپ (نصب روی نسخه‌ی قبلی) حفظ می‌شوند.
- اگر اتصال برقرار نشد، از صفحه‌ی **تشخیص** گزارش «تشخیص خودکار» را بگیرید و برای پشتیبانی بفرستید.

## ساخت از سورس

```bash
./build.sh
```

هسته‌های بومی (Xray، Aether، Psiphon) و کلید امضا در این ریپو نیستند؛ برای بیلد کامل باید آن‌ها را جداگانه تهیه کنید. مجوز هسته‌های شخص ثالث در `assets/licenses/` آمده است.

## نسخه‌ها

- **v3.0** — سرعت سایفون: سرورهای کشف‌شده‌ی سایفون ذخیره می‌شوند (کلید عمومی امضای سایفون)، شروع با پروتکل‌های فرانت‌شده (meek/CDN)، اولویت CDNهای مناسب ایران (Akamai/Cloudflare/Fastly)، مرحله‌ی SNI جدید www.chess.com برای MASQUE و اتصال مستقیم به گیت‌وی‌های شناخته‌شده روی داده‌ی موبایل. ایده‌ی رتبه‌بندی روش‌ها بر اساس شبکه از MLM VPN (فقط ایده، بدون کد).

- **v2.9.1** — رفع کرش هنگام بازشدن اپ در حالت فارسی (پیش‌فرض) که در v2.9 بود.
- **v2.9** — لینک کانال تلگرام و گیت‌هاب داخل اپ، گزینه‌ی زبان انگلیسی (پیش‌فرض فارسی)، اصلاح وسط‌چین شدن نوشته‌های نوار پایین.
- **v2.9.2** — رفع گیرکردن MASQUE: گیت‌وی‌های مرده‌ی ذخیره‌شده دیگر در هر مرحله دوباره بررسی نمی‌شوند، مرحله‌ی SNI جایگزین اضافه شد و در حالت خودکار وای‌فای، WireGuard زودتر امتحان می‌شود.
- **v2.9.1** — رفع اشکال باز نشدن نسخه‌ی ۲.۹ در حالت فارسی؛ زبان انگلیسی و لینک کانال/گیت‌هاب داخل اپ.
- **v2.8** — بهینه‌سازی سرعت اتصال: شروع سریع MASQUE بدون فرگمنت، اسکن موازی با توقف زودهنگام، استفاده از اندپوینت سالم ذخیره‌شده، اولویت سایفون روی وارپ در داده‌ی موبایل.
- **v2.7** — بازطراحی کامل رابط کاربری (بنفش/نیلی شیشه‌ای)، صفحه‌ی پیشرفته، انتخاب کشور سایفون.
- **v2.6** — تغییر نام به Hex Pro VPN، اسکن QR کانفیگ، حافظه‌ی موتور موفق برای هر شبکه.
- **v2.5** — رفع اشکال اصلی اتصال زنجیره‌ای Xray؛ اولین نسخه‌ی تأییدشده روی گوشی واقعی.
- **v2.2 تا v2.4** — افزودن موتورهای سایفون، تشخیص خودکار و بازطراحی مینیمال.
- **v2.0 تا v2.1** — موتورهای وارپ MASQUE/WireGuard و gool با اسکن خودکار.

© Hamid Qashqaei
## نسخه‌ی ۳.۱

موتور فایرفاکس اضافه شد (ورود با حساب موزیلای خودت، ماهانه ۵۰ گیگ رایگان، غیررسمی) و سرعت اتصال WARP با SNI-first و پروب موازی SNI بیشتر شد. © Hamid Qashqaei
