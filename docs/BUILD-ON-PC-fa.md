# ساخت APK روی کامپیوتر خودت (با build_apk.cmd)

این راهنما فقط برای **بیلد محلی** است، با ابزارهایی که الان در `D:\Android Tools` داری.
بیلد ابری با GitHub یک راه جداست (در `README-fa.md` توضیح داده شده) و با این یکی کاری ندارد.

## ابزارهای تو

```
D:\Android Tools\
  jdk\          جاوا (باید نسخه‌ی 17 باشد)
  gradle\       خود Gradle
  sdk\          Android SDK
  gradle-home\  کش Gradle (کتابخانه‌های دانلودشده اینجا می‌مانند)
  android-home\ تنظیمات Android
  output\       APK نهایی اینجا کپی می‌شود
  build_apk.cmd (جایی که گذاشته‌ای)
```

اسکریپت `build_apk.cmd` همه‌ی مسیرها را خودش تنظیم می‌کند (JAVA_HOME، ANDROID_HOME، …)، پس به متغیرهای سیستم دست نمی‌زنی.

## یک بار: چک کردن ابزارها

این پروژه (Online Radios) به این‌ها نیاز دارد:

| چیز | حداقل | چطور چک کنم |
|---|---|---|
| JDK | 17 | `"D:\Android Tools\jdk\bin\java" -version` |
| Gradle | 8.7 یا بالاتر (پیشنهاد: 8.9) | `"D:\Android Tools\gradle\bin\gradle" -version` |
| SDK platform | `platforms\android-34` | اسکریپت خودش چک می‌کند |
| Build-tools | `build-tools\34.0.0` | اسکریپت خودش چک می‌کند |

اگر Gradle قدیمی‌تر از 8.7 بود، خطایی درباره‌ی «Android Gradle plugin requires Gradle 8.x» می‌بینی.
راه حل: Gradle 8.9 را از gradle.org دانلود کن و جای پوشه‌ی `gradle` بگذار.

اگر خطای license دیدی («Failed to install … licenses have not been accepted»)، یک بار این را بزن:

```
"D:\Android Tools\sdk\cmdline-tools\latest\bin\sdkmanager.bat" --licenses
```

و برای همه y بزن. (برای این، JAVA_HOME باید روی jdk باشد؛ داخل cmd معمولی اول بزن:
`set JAVA_HOME=D:\Android Tools\jdk`)

## ساخت APK

1. zip پروژه را باز کن، مثلاً در `D:\Projects\OnlineRadiosApp`.
   پوشه‌ای که `settings.gradle.kts` داخلش است همان پوشه‌ی پروژه است.
2. `build_apk.cmd` را اجرا کن و آدرس کامل پوشه را بده.
   یا سریع‌تر: در cmd بنویس
   ```
   build_apk.cmd "D:\Projects\OnlineRadiosApp"
   ```
3. صبر کن. **بار اول** چند دقیقه طول می‌کشد و **اینترنت لازم است**، چون Gradle کتابخانه‌ها را دانلود می‌کند
   (در `gradle-home` می‌ماند). بیلدهای بعدی خیلی سریع‌ترند.
4. در پایان می‌نویسد BUILD SUCCESSFUL و APK اینجاست:
   ```
   D:\Android Tools\output\OnlineRadiosApp-debug.apk
   ```
   نام فایل از نام پوشه‌ی پروژه ساخته می‌شود.

اسکریپت خودش فایل `local.properties` را داخل پروژه می‌سازد. لازم نیست دستی بسازی.

## APK کوچک و امضای ثابت (release)

`build_apk.cmd` شما نسخه‌ی debug می‌سازد (بزرگ‌تر، با کلید موقت خود کامپیوتر). برای APK کوچک و امضاشده با کلید ثابت،
از `tools\build_apk_release.cmd` در پروژه استفاده کن (کپی همان اسکریپت شما با `assembleRelease`) و `keystore.properties` را کنار پروژه بگذار.
توضیح کامل: `docs/OWNER-GUIDE-fa.md`.

## نصب روی گوشی

- ساده‌ترین راه: APK را با کابل، بلوتوث یا Telegram به گوشی بفرست و بازش کن.
  اگر گوشی خواست، اجازه‌ی «نصب از این منبع» را بده.
- با adb (اختیاری): `adb install -r "D:\Android Tools\output\OnlineRadiosApp-debug.apk"`

نسخه‌ی جدید روی قبلی نصب می‌شود و تنظیمات و علاقه‌مندی‌ها می‌مانند، به شرط اینکه هر دو با همین روش (debug) ساخته شده باشند.
**مهم:** اگر دو بیلد با دو کلید متفاوت ساخته شده باشند، گوشی نصب را رد می‌کند («App not installed»). با کلید ثابت (راهنمای صاحب برنامه) این مشکل نمی‌ماند.
در آن حالت باید برنامه را پاک کنی و دوباره نصب کنی (قبلش از Settings > Export settings نسخه‌ی پشتیبان بگیر).
پس بهتر است برای هر برنامه یک روش را نگه داری.

## خطاهای رایج

| پیام | دلیل | راه حل |
|---|---|---|
| `Android tools are incomplete` | JDK، Gradle یا SDK کامل نیست | پوشه‌ها و `android-34` و `build-tools\34.0.0` را چک کن |
| `settings.gradle.kts not found` | پوشه‌ی اشتباه دادی | پوشه‌ای را بده که `settings.gradle.kts` داخلش است |
| `Could not resolve …` / `Could not GET …` | اینترنت قطع است یا فیلتر | VPN یا اینترنت را چک کن و دوباره بزن |
| `licenses have not been accepted` | license ها قبول نشده | دستور sdkmanager بالا |
| `requires Gradle 8.x` | Gradle قدیمی | Gradle 8.9 بگذار |
| `Unsupported class file major version` | JDK خیلی قدیمی یا جدید | JDK 17 بگذار |

اگر بیلد قرمز شد، **همه‌ی متن خطا** (از اولین `FAILURE` یا `error:` تا آخر) را بفرست.

## برای برنامه‌های بعدی

همین اسکریپت و همین پوشه‌ها برای هر پروژه‌ی اندرویدی بعدی کار می‌کند، به این شرط که:

- در ریشه `settings.gradle.kts` و در `app` فایل `build.gradle.kts` داشته باشد (همان ساختاری که من می‌سازم)،
- `compileSdk` برابر 34 باشد (چون SDK تو الان 34 دارد). اگر برنامه‌ی بعدی نسخه‌ی دیگری خواست، من می‌گویم کدام
  بسته را باید با sdkmanager نصب کنی:
  ```
  "D:\Android Tools\sdk\cmdline-tools\latest\bin\sdkmanager.bat" "platforms;android-35" "build-tools;35.0.0"
  ```
  و در این صورت خط‌های `android-34` و `34.0.0` داخل `build_apk.cmd` را هم باید عوض کنی.

هر پروژه در پوشه‌ی خودش است و APK در `output` با نام همان پوشه ذخیره می‌شود، پس چند برنامه با هم قاطی نمی‌شوند.

## چیزهایی که نباید آپلود کنی

اگر پروژه را در GitHub هم می‌گذاری، این‌ها فقط مال بیلد محلی‌اند: `local.properties`، پوشه‌های `.gradle` و `build` و `app\build`.
فایل `.gitignore` پروژه این‌ها را کنار می‌گذارد.
