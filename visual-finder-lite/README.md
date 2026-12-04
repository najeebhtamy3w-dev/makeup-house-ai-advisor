## V2.1 Debug Fix1 — targeted image acquisition (V3.2)

The new-image button opens Photo Picker. Google image selection prefers original URLs and can receive user-shared images/links through Android sharing; manual approval remains mandatory. Yandex and workbook/session/report/export engines are unchanged. Live Google validation is blocked by reCAPTCHA in this environment; see [Arabic Fix1 report](docs/V3.2-ACQUISITION-REPORT-AR.md) for actual test evidence and side-by-side installation details.

## V2.1 targeted refinement

Excel-first home, unified Google/Yandex search, original-right/candidate-left image tools, local approval with explicit export, and reviewable status reports. Provider adapters and the surgical XLSX engine remain the FIX5 implementations.

See [V2.1 Arabic delivery report](docs/V2.1-REPORT-AR.md), [Arabic usage guide](docs/V2.1-USER-GUIDE-AR.md) and [continuation record](docs/V2.1-RESUME.md). V2.1 field Debug installs separately as `com.makeuphouse.visualfinderlite.v21debug`; do not uninstall FIX5 or assume its private sessions migrate.

# MAKEUP HOUSE — Visual Finder Lite 1.2.0

تطبيق Android خفيف (عربي، RTL): **صوّر المنتج ← ابحث ← صور Yandex المشابهة ← نزّل الصورة**، ثم **ابحث في Google Lens** (يشمل منشورات إنستغرام) بنفس الصورة.

```
تصوير/اختيار ──► تجهيز (≤1600px، إزالة EXIF) ──► رفع إلى Yandex ──► cbir_id
                                                          │
         تنزيل إلى الصور/MakeupHouse ◄── WebView: Similar Images (صفحة Yandex الأصلية)
```

## الهيكل

| الملف | المسؤولية |
|---|---|
| `MainActivity.kt` | الشاشة الرئيسية، كاميرا النظام (TakePicture)، Photo Picker، المعاينة، الأخطاء |
| `MainViewModel.kt` | الحالة (تصمد مع التدوير وموت العملية)، التجهيز، الرفع، منع إعادة استخدام صورة قديمة |
| `image/ImagePreparer.kt` | فك الترميز بالحجم المستهدف، اتجاه EXIF، إعادة ترميز JPEG 92 (يزيل البيانات الوصفية) |
| `image/ImageStore.kt` | مجلد مؤقت خاص محدود + FileProvider + التنظيف |
| `yandex/YandexContract.kt` | الروابط، تحليل الاستجابات، رابط Similar (قابل للاختبار على JVM) |
| `yandex/YandexUploader.kt` | الرفع (نقطتا رفع + cookies مشتركة مع WebView) |
| `SearchActivity.kt` | WebView محصّن: رجوع/تحديث/متصفح/رئيسية، التقاط زر التنزيل، ضغط مطوّل، File Chooser، CAPTCHA |
| `web/ImageDownloader.kt` | تنزيل إلى MediaStore مع فحص magic bytes |
| `web/ImageSniffer.kt` | كشف صيغة الصورة الحقيقية وتوليد الأسماء |
| `util/Network.kt` | فحص الاتصال |
| `lens/GoogleLens.kt` | تسليم الصورة إلى Google Lens (مشاركة لتطبيق Google، أو Google Images مع إرفاق تلقائي) |

**الأذونات:** `INTERNET`، `ACCESS_NETWORK_STATE` فقط.
**المكتبات:** activity-ktx، core-ktx، coroutines فقط.

## البناء

المتطلبات: JDK 17+ (مُختبر على 21)، Android SDK 36 (`platforms;android-36`، `build-tools;36.0.0`).

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleDebug        # → app/build/outputs/apk/debug/MAKEUP-HOUSE-VISUAL-FINDER-LITE-1.2.0-debug.apk
./gradlew testDebugUnitTest lintDebug
```

### التوقيع الهندسي الثابت (لتحديثات Debug دون إلغاء التثبيت)
المفتاح `vfl-engineering-debug.jks` **ليس في المستودع**، لأن المستودع عام. ضع ملف `keystore.properties` (المُسلَّم بشكل خاص) في جذر `visual-finder-lite/` ليشير إلى مسار المفتاح، أو استخدم متغيرات البيئة:
`VFL_KEYSTORE`، `VFL_KEYSTORE_PASSWORD`، `VFL_KEY_ALIAS`، `VFL_KEY_PASSWORD`.
بدون المفتاح سيُبنى التطبيق بمفتاح debug الافتراضي، ولن يُحدِّث النسخة المثبتة (يلزم حذفها أولًا).
بصمة الشهادة SHA-256: `e7935845b61a4c05396990e5f4818df93445c62697ad4b872438b7069b5add1c`

### التحديث المستقبلي
ارفع `versionCode` و`versionName` في `app/build.gradle.kts`، ثم ابنِ بنفس المفتاح، ثم ثبّت فوق النسخة القديمة.
إذا غيّرت Yandex نقطة الرفع، فالتعديل محصور في `yandex/YandexContract.kt`. شغّل الاختبارات الحية للتحقق.

## التقارير
`ENGINEERING_SELF_REVIEW.md` · `YANDEX_INTEGRATION_BENCHMARK.md` · `TEST_REPORT.md` · `DEVICE_ACCEPTANCE_CHECKLIST.md` · `FINAL_RELEASE_REPORT.md` · `evidence/` (لقطات، ونتائج JSON حية).

> ظهور الصورة في نتائج Yandex لا يعني إذنًا باستخدامها تجاريًا. تحقّق من حقوق كل صورة قبل نشرها.

## V2 development — Excel workflow

The V1.2 standalone camera/Lens/Yandex workflow above remains. V2 adds optional, offline-first Excel
sessions using SQLite and a surgical OOXML editor; no workbook is uploaded to a provider.
See [architecture](V2_ARCHITECTURE.md), [Arabic guide](V2_USER_GUIDE_AR.md),
[changelog](CHANGELOG_V2.md), [resume state](RESUME_V2.md), and `evidence/v2/`.

`python tools/v2/verify_xlsx.py` runs production Java package code plus an independent openpyxl
cell/image oracle (JDK required). The development workflow uses the original Gradle/AGP/Kotlin/SDK
versions. V2.4 field delivery uses the isolated fieldDebug variant (.v2debug) with Android Debug signing; the original signing key is not required for that side-by-side test package.

V2.4 delivery: [Arabic report](V2_DELIVERY_REPORT_AR.md), [T01–T60](V2_ACCEPTANCE_MATRIX.md).
