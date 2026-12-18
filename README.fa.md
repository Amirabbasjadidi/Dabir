<div align="center" dir="rtl">

<img src="design/logo.svg" width="96" alt="لوگوی دبیر">

# دبیر

**منشی هوشمند فارسی برای اندروید: کارها، یادآوری‌ها و پیگیری‌ها با صدا یا متن.**

فارسی · [English](README.md)

[![CI](https://github.com/Amirabbasjadidi/Dabir/actions/workflows/ci.yml/badge.svg)](https://github.com/Amirabbasjadidi/Dabir/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Amirabbasjadidi/Dabir?sort=semver)](https://github.com/Amirabbasjadidi/Dabir/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)

</div>

<div dir="rtl">

دبیر فهرست کارهای شما را روی گوشی نگه می‌دارد و می‌گذارد همان‌طور که با یک آدم حرف می‌زنید آن را مدیریت کنید:
«فردا ساعت ۳ یادم بنداز به مهندس صدری زنگ بزنم»، «همهٔ کارهای امروز رو ببر شنبه»، «این هفته چی مونده؟».
اول برای فارسی و تقویم شمسی ساخته شده و کامل به انگلیسی هم کار می‌کند.

سرور و حساب کاربری ندارد. دبیر مستقیم به هر سرویس سازگار با OpenAI که بخواهید (مثلاً AvalAI) با کلید خودتان وصل
می‌شود. بدون کلید هم فهرست کارها، یادآوری‌ها و گزارش‌ها آفلاین کار می‌کنند.

## تصاویر

| روشن | تیره |
|:---:|:---:|
| <img src="docs/screenshots/home-fa-light.png" width="260" alt="کارهای امروز، پوستهٔ روشن"> | <img src="docs/screenshots/home-fa-dark.png" width="260" alt="کارهای امروز، پوستهٔ تیره"> |
| <img src="docs/screenshots/report-fa-light.png" width="260" alt="گزارش هفته، پوستهٔ روشن"> | <img src="docs/screenshots/home-en-dark.png" width="260" alt="رابط انگلیسی، پوستهٔ تیره"> |

## امکانات

- **دستور با صدا یا متن.** میکروفون را نگه دارید و حرف بزنید، یا بنویسید. دبیر کار اضافه می‌کند، جابه‌جا می‌کند،
  انجام‌شده می‌زند و حذف می‌کند و هر تغییر با یک لمس برمی‌گردد.
- **اول نقشه، بعد اجرا.** تغییرهایی که چند کار را عوض می‌کنند اول به‌صورت فهرست نشان داده می‌شوند تا تأیید کنید.
- **یادآوری سر وقت**، با کارهای تکرارشونده و یادآوری‌های پیگیر که تا انجام نشوند دست برنمی‌دارند.
- **پیگیری‌ها**: «چهارشنبه از آقای رستمی پیش‌فاکتور رو پیگیری کن» یک پیگیری با یادآوری می‌شود.
- **برنامهٔ صبح و مرور عصر**، و **گزارش هفته** با کارهای انجام‌شده به تفکیک روز و دسته.
- **با من فکر کن**: گفت‌وگویی جدا برای برنامه‌ریزی بلند، با مدلی قوی‌تر.
- **عکس دفترچه**: از فهرست دست‌نویس عکس بگیرید تا دبیر آن را به کار تبدیل کند.
- **صدای فارسی روی گوشی**: پاسخ‌ها با صدای آفلاین Piper خوانده می‌شوند (دانلود اختیاری ۶۷ مگابایت که در پس‌زمینه ادامه می‌یابد؛ می‌شود آن را به‌صورت فایل ذخیره کرد و روی گوشی دیگر نصب کرد).
- **تقویم شمسی یا میلادی**، رابط فارسی یا انگلیسی، پوستهٔ روشن و تیره.
- **حریم خصوصی**: کارها روی گوشی می‌مانند؛ کلید API با Android Keystore رمزگذاری می‌شود و در پشتیبان‌گیری نمی‌رود.
  هر درخواست به هوش مصنوعی روی گوشی ثبت می‌شود تا مصرفتان را ببینید.

## نصب

۱. فایل `dabir-<version>.apk` را از [آخرین نسخه](https://github.com/Amirabbasjadidi/Dabir/releases/latest) بگیرید و
روی گوشی باز کنید (اگر پرسید، نصب از مرورگر یا مدیر فایل را اجازه دهید).

۲. در **تنظیمات ← تنظیمات هوش مصنوعی** نشانی پایه (پیش‌فرض `https://api.avalai.ir/v1`)، کلید API و نام مدل‌ها را
وارد کنید و **آزمایش اتصال** را بزنید.

۳. اختیاری: در **تنظیمات** صدای فارسی را دریافت کنید.

۴. یک بار **راهنمای باتری** را انجام دهید تا گوشی یادآوری‌ها را عقب نیندازد.

هر نسخه SHA-256 فایل APK و اثر انگشت گواهی امضا را دارد:

</div>

```
92:13:71:02:F2:9F:3E:10:FB:71:81:12:96:C8:65:DA:6C:E9:A5:F0:CC:34:A5:BB:12:68:3E:43:B3:28:37:B0
```

<div dir="rtl">

## ساخت از کد

پیش‌نیاز: JDK 17 یا بالاتر و Android SDK (پلتفرم ۳۷).

</div>

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
```

<div dir="rtl">

فایل APK در `android/app/build/outputs/apk/debug/` ساخته می‌شود. آزمون‌های شبیه‌ساز: `./gradlew connectedDebugAndroidTest`.
جزئیات در [docs/TESTING.md](docs/TESTING.md)، [docs/AGENT.md](docs/AGENT.md) و [docs/VOICE.md](docs/VOICE.md).

## مجوز

Copyright (c) 2026 Amirabbasjadidi. منتشرشده با مجوز [GNU GPL v3.0](LICENSE).
اجزای دیگران در [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) آمده‌اند.

</div>
