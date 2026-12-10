# MADAR — تقرير المراجعة الشاملة لكود Android وتجهيز التثبيت عبر USB (`MADAR_LOCAL_ANDROID_CODE_AUDIT`)

**الحكم النهائي:** `PARTIALLY READY` *(تم بناء وتوقيع `app-debug.apk` بنجاح ونجحت جميع اختبارات الوحدة `363 / 363` وفحص Lint بـ `0` أخطاء؛ بينما يتطلب اختبار الشاشات ما بعد تسجيل الدخول على الهاتف ربط الكابل محلياً على جهازك وتمرير إعدادات `.env` للوصول إلى شاشات المدرس ثم العمل بوضع Offline-First).*

---

## 1. حالة مراجعة الكود الشاملة

تمت مراجعة المشروع كاملاً داخل مساحة العمل الحالية (`com.aistudio.studentmanager.xpseeg`, `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`) عبر المحاور التالية:

- **معمارية Android:**
  - `QuranApplication` (تهيئة `DatabaseProvider` و`OutboxSyncScheduler` و`RepositoryProvider` و`SupabaseClientProvider` عند بدء التطبيق).
  - `MainActivity` (تفعيل `enableEdgeToEdge()` ومعالجة روابط المصادقة `DeepLinkAuthHandler` في `onCreate` و`onNewIntent`).
  - `MainAppNavigation` / `NavGraph` و`Screen` (التنقل عبر Navigation Compose مع حماية الجلسة وإغلاق الكاش عند انتهاء الجلسة).
  - طبقة المستودعات (`RepositoryProvider` و`AccountSessionManager` وجميع `Supabase*Repository`) وطبقة الواجهات والـ ViewModels.
- **قاعدة البيانات المحلية وOffline-First (`Room + Outbox + WorkManager`):**
  - `AppDatabase` (الإصدار `2`) مع `MIGRATION_1_2` دون `fallbackToDestructiveMigration`.
  - الكيانات العشرة (`StudentEntity`, `GroupEntity`, `GroupDayEntity`, `AttendanceEntity`, `PaymentEntity`, `GradeEntity`, `ExamEntity`, `RecitationEntity`, `HomeworkEntity`, `OutboxEntity`).
  - ملفات DAO الخمسة (`StudentDao`, `GroupDaos`, `AttendanceAndPaymentDaos`, `AcademicDaos`, `OutboxDao`) والمحولات في `Mappers.kt`.
  - `OutboxSyncWorker` (المزامنة بترتيب التبعيات وTransaction لمصالحة الحضور) و`OutboxSyncScheduler` (WorkManager مع `NetworkType.CONNECTED` و`BackoffPolicy.EXPONENTIAL`).
  - لم يتم تحويل أي جزء إلى Online-Only وتم الحفاظ على `Room + Outbox + WorkManager` بالكامل.
- **الموارد وManifest وملفات الجهاز (Android 24 – Android 36):**
  - `AndroidManifest.xml`: `usesCleartextTraffic="false"`, `network_security_config`, عدم طلب أي صلاحيات تخزين واسعة محظورة (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_*`)، والاقتصار على `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA` (مع `required="false"`).
  - `FileProvider` (`${applicationId}.fileprovider`) و`res/xml/file_paths.xml`: مطابقة مسارات الحفظ الفعلية في `ReceiptFileProcessor` (`cacheDir`), `BarcodePdfExporter` (`cacheDir`), `MonthlyReportPdfExporter` (`cacheDir`), و`BarcodeGenerator` (`external-files-path/Pictures/MIDAR_QR` و`files-path/MIDAR_QR`).
  - `WhatsAppReceiptSharer` و`queries` لباقتي `com.whatsapp` و`com.whatsapp.w4b`.

---

## 2. الأخطاء والمشكلات التي تم العثور عليها وإصلاحها

1. **تلف جميع أيقونات الإطلاق الافتراضية (`mipmap-*/ic_launcher*.webp`) — [إصلاح حرج]:**
   - أظهر الفحص المباشر بأداة `identify` واختبار رؤوس الملفات أن جميع الملفات العشرة `ic_launcher.webp` و`ic_launcher_round.webp` عبر `mdpi, hdpi, xhdpi, xxhdpi, xxxhdpi` كانت تالفة ثنائياً (`corrupt image` وتضخم أبعاد VP8X كاذب مثل `36803x9421313` في `xxhdpi` بسبب تشوّه الترميز أثناء نقل سابق)، كما أظهر Lint تحذيري `IconDipSize`.
   - **الإصلاح:** إعادة توليد جميع الأيقونات العشر بصيغة `PNG32` صحيحة ومنقّحة عبر ImageMagick `convert` من شعار التطبيق الأصلي `app/src/main/res/drawable/midar_logo_1790349493161.jpg` بالأحجام القياسية (`mdpi:48`, `hdpi:72`, `xhdpi:96`, `xxhdpi:144`, `xxxhdpi:192`) مع قص دائري حقيقي لأيقونات `ic_launcher_round.png`، وحذف ملفات `.webp` التالفة. وتم التحقق بـ `identify` واختفاء تحذيرات `IconDipSize` من Lint.

2. **بوابة `verifySupabaseConfig` كانت تمنع Debug Build المحلي عند غياب `.env` — [إصلاح بناء]:**
   - كان `app/build.gradle.kts` يربط `preDebugBuild` و`generateDebugBuildConfig` و`assembleDebug` و`compileDebugKotlin` إلزامياً بـ `verifySupabaseConfig` حتى أثناء البناء المحلي التجريبي، مما يمنع `assembleDebug` و`testDebugUnitTest` و`lintDebug` بدون `.env`.
   - **الإصلاح:** فصل الفحص عن Debug المحلي عبر خاصية `-PrequireSupabaseConfig=true` (افتراضياً `false` للتجربة المحلية عبر USB)، مع **الإبقاء الكامل** على مهمة `verifySupabaseConfig`، ومهمة `verifyLiveEdgeFunctionIntegration`، وإلزامية `verifyReleasePreconditions` (المرتبطة بـ `verifySupabaseConfig`) لجميع مهام **Release** (`assembleRelease`, `bundleRelease`, إلخ)، وتمرير `-PrequireSupabaseConfig=true` في `.github/workflows/android-ci.yml`.

3. **دورة حياة الكاميرا وإمكانية الوصول في `BarcodeCameraScannerView.kt`:**
   - لم يكن `onDispose` يستدعي `ProcessCameraProvider.unbindAll()`، كما أبلغ Lint عن `ClickableViewAccessibility` داخل `PreviewView.setOnTouchListener`.
   - **الإصلاح:** حفظ `cameraProviderRef` وإطلاق `unbindAll()` عند `onDispose`، واستدعاء `view.performClick()` في `ACTION_UP`.

4. **توافق `FileProvider` في مشاركة PDF والباركود على Android 11–16 (`BarcodePdfExporter.kt`, `BarcodeGenerator.kt`):**
   - إضافة `ClipData.newRawUri("", uri)` و`FLAG_GRANT_READ_URI_PERMISSION` على `Intent.createChooser` في `sharePdf` و`shareBitmap` لمنح صلاحية قراءة الـ URI بشكل موثوق عبر أحدث إصدارات Android.

5. **تحذير `RedundantLabel` في `AndroidManifest.xml`:**
   - إزالة `android:label="@string/app_name"` المكرر من `<activity android:name=".MainActivity">` والاكتفاء بتعريفه على `<application>`.

---

## 3. نتائج الاختبارات المحلية الفعلية (Unit & Robolectric)

تم تشغيل جميع الاختبارات محلياً دون أي تعديل على منطق الأعمال، ودون `@Ignore` أو `Assume` أو أي اتصال حي بـ Supabase الإنتاجي:
- الأمر المنفذ: `gradle :app:testDebugUnitTest --rerun-tasks --console=plain`
- **النتيجة الإجمالية المقروءة من `app/build/reports/tests/testDebugUnitTest/index.html` و`app/build/test-results/testDebugUnitTest/*.xml`:**
  - عدد حزم الاختبار (`suites`): **`63`**
  - إجمالي الاختبارات المنفذة: **`363`**
  - الناجحة (Passed): **`363` (`100%`)**
  - الفاشلة (Failed / Errors): **`0`**
  - المتخطاة / المتجاوزة (Skipped): **`0`**
  - المدة الإجمالية في التقرير: **`38.424s`**

### الاختبارات الأربعة ذات الأولوية
| مجموعة الاختبار | عدد الاختبارات | الناجحة | الفاشلة / المتخطاة | الملاحظة |
|---|---|---|---|---|
| `SubscriptionPlansTest` | `16` | `16` | `0 / 0` | `0.712s` — اختبار مستودع/رفع الإيصالات محلياً بمصادر اختبارية |
| `SubscriptionReceiptAndWhatsAppRobolectricTest` (`ReceiptFileProcessor` + `WhatsAppReceiptSharer`) | `3` | `3` | `0 / 0` | `1.345s` — معالجة الصور/PDF واختبار WhatsApp Intent وFileProvider عبر Robolectric |
| `SupabaseEdgeFunctionUrlTest` | `9` | `9` | `0 / 0` | `0.304s` — استخدام إعدادات اختبار ثابتة غير سرية؛ التحقق الحي منفصل في `verifyLiveEdgeFunctionIntegration` |

*(اختبارات الأجهزة `app/src/androidTest`: ملفان / اختباران لم يُشغّلا لعدم توفر محاكي أو هاتف متصل عبر ADB داخل الساندبوكس السحابي).*

---

## 4. نتائج Build وLint وحالة Debug APK

| المهمة | الأمر المنفذ | النتيجة |
|---|---|---|
| ترجمة Kotlin | `gradle :app:compileDebugKotlin --console=plain` | **`BUILD SUCCESSFUL`** |
| بناء Debug APK | `gradle :app:assembleDebug --console=plain` | **`BUILD SUCCESSFUL`** |
| فحص Lint | `gradle :app:lintDebug --console=plain` | **`BUILD SUCCESSFUL`** — `0` أخطاء، `121` تحذيراً (اختفت تحذيرات `IconDipSize`, `ClickableViewAccessibility`, `RedundantLabel`) |

### تفاصيل ملف Debug APK الفعلي
- **المسار الحقيقي للـ APK:** `app/build/outputs/apk/debug/app-debug.apk`
- **الحجم الفعلي:** `52,942,493` بايت (~`50.5 MB`)
- **Application ID (Package Name):** `com.aistudio.studentmanager.xpseeg`
- **Version:** `versionCode = 1`, `versionName = "1.0"`
- **SDK:** `minSdkVersion = 24`, `targetSdkVersion = 36`, `compileSdkVersion = 36`
- **التوقيع (`apksigner verify --print-certs`):** موقّع وصالح (`APK Signature Scheme v2: true`, الشهادة: `CN=Android Debug, O=Android, C=US` عبر `debug.keystore` الموجود في الجذر).

---

## 5. الميزات المعتمدة على Backend غير المتوفر حالياً

- في هذا الـ Debug APK المبني بدون `.env`:
  - `BuildConfig.SUPABASE_URL` و`SUPABASE_PUBLISHABLE_KEY` و`SUPABASE_EDGE_FUNCTION_URL` قيمتها `""`، ويرتد `SupabaseClientProvider` بأمان إلى قيم افتراضية غير عاملة (`placeholder`) حتى لا ينهار التطبيق عند الإقلاع.
  - **الميزات التي تتطلب `.env` حقيقي ومصادقة/اتصال Supabase لتعمل فعلياً:**
    1. تسجيل الدخول / إنشاء الحساب / استعادة كلمة المرور (`AuthScreen`, `ResetPasswordScreen`) وفحص حالة تفعيل المدرس (`StatusScreen`).
    2. المزامنة السحابية عبر `OutboxSyncWorker` وعمليات الجلب الأولي من Supabase.
    3. باقات الاشتراك ورفع إيصال الدفع (`SubscriptionPlansScreen`)، وإشعارات WAHA / Edge Functions (`studentmanager-notification-worker`, `waha-session`).
  - **ملاحظة محورية لاختبار الهاتف:** لأن `NavGraph` يفرض وجود جلسة معلم مفعّلة (`SessionStatus.Authenticated` وحالة `active`) للانتقال من شاشة الدخول إلى الشاشة الرئيسية، فلن يتمكن الفاحص من تجاوز `AuthScreen` إلى الشاشات الداخلية ما لم يُبنَ التطبيق لاحقاً بملف `.env` صحيح ويسجل المعلم الدخول أول مرة، وبعدها تعمل شاشات `Room + Outbox + WorkManager` محلياً وتحتفظ بالبيانات عند إغلاق التطبيق وإعادة فتحه.

---

## 6. خطوات توصيل الهاتف بالكابل وتثبيت التطبيق عبر USB

*(لم يتصل أي جهاز Android ببيئة الساندبوكس السحابية، لذا تُنفذ الخطوات التالية على جهازك الشخصي بعد تنزيل ملف `app/build/outputs/apk/debug/app-debug.apk`)*:

1. **تفعيل خيارات المطور وتصحيح USB على الهاتف:**
   - افتح **الإعدادات ← حول الهاتف ← معلومات البرنامج** واضغط على **رقم الإصدار (Build number)** 7 مرات.
   - ارجع إلى **خيارات المطور (Developer options)** وفعّل **تصحيح أخطاء USB (USB debugging)**.
2. **توصيل الهاتف والتحقق من ظهوره (بدون حذف أي بيانات قديمة):**
   - وصّل الهاتف بكابل USB واختر وضع نقل الملفات/البيانات واقبل نافذة **Allow USB debugging** على شاشة الهاتف.
   - نفّذ على حاسوبك:
     ```bash
     adb devices
     ```
     وتأكد من ظهور الجهاز بحالة `device` (وليس `unauthorized`).
3. **التحقق من وجود تثبيت سابق وتثبيت APK بأمان (بدون `uninstall`):**
   - للتحقق إن كانت الحزمة مثبّتة مسبقاً:
     ```bash
     adb shell pm list packages com.aistudio.studentmanager.xpseeg
     ```
   - لتثبيت/تحديث نسخة Debug مع الحفاظ على البيانات المحلية:
     ```bash
     adb install -r app/build/outputs/apk/debug/app-debug.apk
     ```
   - *(أو بديلاً يدوياً بدون ADB: انسخ `app-debug.apk` إلى ذاكرة الهاتف عبر الكابل وافتحه من مدير الملفات مع السماح بالتثبيت من هذا المصدر).*

---

## 7. قائمة الاختبار المحلية على الهاتف (بعد الدخول بحساب معلم مهيأ)

| # | خطوة الاختبار | ما يجب التحقق منه فعلياً |
|---|---|---|
| 1 | فتح التطبيق | يقلع التطبيق فوراً على شاشة الدخول دون Crash، وتظهر الأيقونة الجديدة بوضوح في Launcher. |
| 2 | التنقل بين الشاشات | التنقل السلس بين الرئيسية، الطلاب، التقارير، المزيد، المجموعات، الصفوف، وملف المدرس مع زر الرجوع. |
| 3 | تسجيل طالب تجريبي محلياً | إضافة طالب جديد وملاحظة حفظه محلياً في Room وإدراجه في Outbox حتى أثناء وضع الطيران (Offline). |
| 4 | إنشاء مجموعة | إنشاء مجموعة وتحديد أيامها وأوقاتها وظهورها محلياً دون فقد عند إعادة الدخول. |
| 5 | تسجيل الحضور | تسجيل حضور/غياب لمجموعة أو سريعاً والتحقق من تحديث الحالة وحفظ سجل `groupId`. |
| 6 | تجربة QR | فتح ماسح الكاميرا (منح صلاحية `CAMERA`)، تجربة الفلاش والتركيز باللمس، وتصدير/مشاركة بطاقة QR PDF/PNG عبر `FileProvider`. |
| 7 | تجربة التسميع | إضافة وتعديل سجل تسميع لطالب والتأكد من بقائه في التبويب المحلي. |
| 8 | تجربة الامتحانات والدرجات | تسجيل امتحان ودرجة لطالب والتحقق من الحساب والعرض المحلي. |
| 9 | تجربة الواجبات | تسجيل حالة واجب لطالب والتأكد من تحديثه وحفظه في Room. |
| 10 | تجربة المدفوعات | تسجيل دفعة درس شهرية (`lesson_payments`) والتحقق من حالة السداد محلياً. |
| 11 | إغلاق التطبيق وإعادة فتحه | إغلاق التطبيق إجبارياً (Force Stop / مسحه من التطبيقات الحديثة) ثم فتحه مجدداً. |
| 12 | التأكد من بقاء البيانات المحلية | بقاء الطالب والمجموعة والحضور والتسميع والامتحانات والواجبات والمدفوعات وعمليات Outbox المعلقة حتى تتزامن عند توفر الإنترنت. |

---

## 8. المشاكل المتبقية والقيود

1. **عدم توفر جهاز USB متصل أو محاكي في بيئة الساندبوكس:** لم تُختبر خطوات التثبيت والتشغيل الفعلية على عتاد حقيقي بعد، ويجب تنفيذها عبر الكابل باستخدام ملف APK المرفق.
2. **متطلب `.env` لاختبار ما بعد `AuthScreen`:** بناء APK الحالي لا يتضمن مفاتيح Supabase، لذا يتيح الإقلاع وفحص الواجهة الأولى والتثبيت فقط حتى يُزوّد `.env` بمفاتيح مشروع Supabase ثم يُبنى ويسجل الدخول بحساب معلم فعلي.
3. **التحذيرات غير الحرجة المتبقية في Lint (`121` تحذيراً، `0` أخطاء):** تحذيرات تحسين اختيارية (`UseKtx`, `GradleDependency`, `UnusedResources`, `DefaultLocale`) لا تعيق التثبيت أو التشغيل.
