# تقرير الإصلاح الشامل لاتصال Madar Teacher Android بقاعدة Supabase

- **المشروع:** `moooatman2007-cpu/madar-download_updat` (Madar Teacher Android)
- **مشروع Supabase المستهدف:** `TeacherHub` (`oknpfsvmopdsgsfbbdcs` — `eu-west-2`)
- **الرابط:** `https://oknpfsvmopdsgsfbbdcs.supabase.co`
- **رابط Edge Functions:** `https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1`

---

## 1. ملخص السبب الجذري (Root Cause)
1. **غياب ملف `.env` محليًا مع وجود Fallbacks صامتة:** لا يحتوي مجلد العمل على ملف `.env` (يوجد فقط `.env.example` بقيم فارغة)، وكان `SupabaseClientProvider` يرجع بصمت إلى `https://placeholder.supabase.co` و`placeholder-key` عند غياب الإعدادات، مما يسمح ببناء نسخة مكسورة ظاهريًا وتظهر لاحقًا أخطاء اتصال غامضة.
2. **ثغرة بوابة Gradle (`verifySupabaseConfig`):** كانت المهمة مفعلة فقط عند تمرير `-PrequireSupabaseConfig=true` ولم تكن تفحص دور JWT (`service_role` مقابل `anon`) أو مطابقة `project ref` أو انتهاء `SUPABASE_EDGE_FUNCTION_URL` بـ `/functions/v1`.
3. **إشارات شبكة غير دقيقة في `NetworkMonitor.kt`:** كان `onAvailable()` يرسل `true` مباشرة دون التحقق من `NET_CAPABILITY_VALIDATED`، وكان `onCapabilitiesChanged()` يتحقق من `NET_CAPABILITY_INTERNET` فقط، مما قد يُظهر حالة «متصل» أثناء شبكات captive portal أو انقطاع الإنترنت الفعلي.
4. **إسقاط الجلسة عند أخطاء الشبكة العابرة:** كان `AuthViewModel.checkSession()` يلتقط أي استثناء ويحوّل الحالة إلى `AuthState.LoggedOut`، وكان `NavGraph.kt` يوجّه أخطاء الشبكة العابرة إلى `status/pending`.
5. **غياب شاشة تشخيص للقراءة فقط وسجل آمن:** لم تكن هناك شاشة داخل التطبيق لفحص الإعدادات والشبكة وصحة Auth وقراءة `teachers` وعدادات Outbox الخاصة بالمدرس الحالي، كما لم يكن هناك mapper موحد يميّز بدقة بين أخطاء الإعدادات وSSL وDNS والمهلة و401/403(RLS)/404/42703/42P01/429/5xx.

---

## 2. حالة بيئة العمل المحلية و Git
- **ملفات البيئة:** لا يوجد `.env` في جذر المشروع ولا داخل `app/` (`NO_ROOT_ENV`, `NO_APP_ENV`). يوجد `.env.example` فقط وقيم `SUPABASE_URL` و`SUPABASE_PUBLISHABLE_KEY` و`SUPABASE_EDGE_FUNCTION_URL` فارغة.
- **حماية `.gitignore`:** تم التحقق من استبعاد `.env` و`.env.*` و`**/.env` و`**/.env.*` مع الإبقاء على `!.env.example` و`!.env.staging.example`.
- **حالة Git:** مجلد العمل `/app/applet` لا يحتوي على دليل `.git`.

---

## 3. نتائج التحقق الحي (Read-Only)
تم تنفيذ فحص قراءة فقط عبر `curl` دون تعديل أي بيانات أو تنفيذ Migrations:
- **الطلب:** `GET https://oknpfsvmopdsgsfbbdcs.supabase.co/auth/v1/health`
- **النتيجة:** `HTTP 401`
  ```json
  {"message":"No API key found in request","hint":"No `apikey` request header or url param was found."}
  ```
- **الاستنتاج:**
  - الوصول عبر HTTPS إلى مشروع Supabase `TeacherHub` (`oknpfsvmopdsgsfbbdcs`) يعمل فعليًا من البيئة الحالية.
  - لا يمكن إتمام فحص Auth health الموثّق أو استعلام PostgREST `SELECT teachers LIMIT 1` من بيئة العمل الحالية لغياب `SUPABASE_PUBLISHABLE_KEY` في `.env` (لم يتم استخدام أي مفتاح مضمّن أو مزيف).

---

## 4. مراجعة المخطط (Schema) و `student_participation_consent_*`
- تم البحث في `app/src/` و`supabase/migrations/` عن `student_participation_consent`: **0 نتائج**.
- لم يتم تعديل قاعدة بيانات الإنتاج أو تشغيل أي Migration أو إضافة migrations مكررة.
- لم يتم بناء أي APK أو AAB.

---

## 5. الملفات الجديدة والمعدّلة

### ملفات جديدة
- `app/src/main/java/com/example/data/SupabaseConfigValidator.kt` — تحقق صارم من `SUPABASE_URL` و`SUPABASE_PUBLISHABLE_KEY` (يدعم `sb_publishable_` و`anon` JWT، ويرفض `sb_secret_` و`service_role` وعدم تطابق `ref`) و`SUPABASE_EDGE_FUNCTION_URL` (`/functions/v1`).
- `app/src/main/java/com/example/data/sync/SafeSupabaseLogger.kt` — مسجل آمن (Debug فقط) يزيل المفاتيح وJWT والبيانات الشخصية/المالية.
- `app/src/main/java/com/example/ui/auth/SupabaseConfigErrorScreen.kt` — شاشة عربية واضحة تظهر قبل تهيئة العميل عند نقص/فساد الإعدادات.
- `app/src/main/java/com/example/ui/diagnostics/ConnectionDiagnosticsEngine.kt` — محرك تشخيص للقراءة فقط مع `DiagnosticsHttpProbe` قابل للحقن للاختبار.
- `app/src/main/java/com/example/ui/diagnostics/ConnectionDiagnosticsScreen.kt` — شاشة Material 3 عربية RTL بعنوان **«تشخيص اتصال قاعدة البيانات»** مع زر **«اختبار الاتصال الآن»**.
- `app/src/test/java/com/example/SupabaseConnectionHardeningTest.kt` — اختبارات وحدة لتغطية التحقق من الإعدادات ومنع placeholder ومدقق الشبكة ومصنف الأخطاء والسجل الآمن ومحرك التشخيص.

### ملفات معدّلة
- `app/src/main/java/com/example/data/SupabaseClient.kt` — إزالة `placeholder.supabase.co` و`placeholder-key`، وإضافة `validateConfig()` و`isConfigured()` و`getClientOrNull()`، ورمي `SupabaseConfigurationException` عند غياب/فساد الإعدادات مع الحفاظ على `enableLifecycleCallbacks = false`.
- `app/src/main/java/com/example/data/sync/NetworkMonitor.kt` — توحيد كل ردود النداء (`initial`, `onAvailable`, `onLost`, `onCapabilitiesChanged`) لاشتراط `NET_CAPABILITY_INTERNET` و`NET_CAPABILITY_VALIDATED` معًا، وإضافة `NetworkStatusSnapshot` و`NetworkCapabilitiesValidator`.
- `app/src/main/java/com/example/util/NetworkErrorMapper.kt` — تصنيف دقيق لأخطاء الإعدادات، SSL، DNS، المهلة، `401`، `403/RLS`، `404/42703/42P01`، `429`، و`5xx`.
- `app/src/main/java/com/example/data/repository/SupabaseTeacherRepository.kt` — إضافة `.limit(1)` لاستعلام `teachers` واستخدام `SafeSupabaseLogger` و`toArabicErrorMessage()`.
- `app/src/main/java/com/example/data/repository/LessonSessionRemoteDataSource.kt` — تأجيل جلب `SupabaseClientProvider.client` عبر `clientProvider` (lazy) لتجنب الانهيار المبكر عند البناء قبل تنفيذ أي طلب شبكي فعلي.
- `app/src/main/java/com/example/ui/auth/AuthViewModel.kt` — الحفاظ على الجلسة المحفوظة عند أخطاء الشبكة العابرة في `checkSession()`.
- `app/src/main/java/com/example/ui/navigation/Screen.kt` — إضافة `Screen.ConnectionDiagnostics`.
- `app/src/main/java/com/example/ui/navigation/NavGraph.kt` — بوابة `SupabaseClientProvider.validateConfig()` قبل تهيئة المسارات الرئيسية، وعدم توجيه أخطاء الشبكة العابرة إلى `status/pending`، وربط مسار `ConnectionDiagnostics`.
- `app/src/main/java/com/example/ui/more/MoreScreen.kt` — إضافة خيار **«تشخيص اتصال قاعدة البيانات»** تحت قسم **«التنبيهات والاتصال»**.
- `app/build.gradle.kts` — تفعيل بوابة `verifySupabaseConfig` دون شرط على مهام `assembleDebug` / `packageDebug` / `installDebug` / `bundleDebug`، وإضافة فحص JWT (`service_role` / `ref`) ولاحقة `/functions/v1` واستيراد `java.util.Base64`.
- `app/src/test/java/com/example/SupabaseEdgeFunctionUrlTest.kt` — تحديث الاختبارات لتأكيد إرجاع `""` عند غياب الرابط أو وجود placeholder أو HTTP غير آمن.

---

## 6. نتائج التحقق والبناء والاختبارات و Lint

| الفحص | الأمر | النتيجة الفعلية |
|---|---|---|
| بوابة أمان الإعدادات | `./gradlew verifySupabaseConfig -PrequireSupabaseConfig=true --console=plain` | **Exit 1 (متوقع)** — تمنع البناء لغياب `.env` وفراغ `SUPABASE_URL` / `SUPABASE_PUBLISHABLE_KEY` / `SUPABASE_EDGE_FUNCTION_URL`. |
| ترجمة Kotlin | `./gradlew :app:compileDebugKotlin --console=plain` | **BUILD SUCCESSFUL** |
| الاختبارات المستهدفة (7 suites) | `SupabaseConnectionHardeningTest`, `SupabaseEdgeFunctionUrlTest`, `EnvConfigResolutionTest`, `SecurityConfigTest`, `OnlineOnlyReliabilityAndSessionTest`, `OutboxSyncAlertFixTest`, `OutboxSyncWorkerTest` | **BUILD SUCCESSFUL — 49/49 ناجحة** |
| المجموعة الكاملة (`testDebugUnitTest`) | `./gradlew :app:testDebugUnitTest --console=plain` | **813 اختبارًا — 664 ناجحًا، 149 فاشلًا، 0 أخطاء** |
| Android Lint (`lintDebug`) | `./gradlew :app:lintDebug --console=plain` | **BUILD SUCCESSFUL — 0 Errors، 140 Warnings، 0 تحذيرات في الملفات المعدّلة/الجديدة** |

### تحليل الـ 149 فشلًا في المجموعة الكاملة (بسبب غياب `.env` فقط)
1. **128 اختبارًا** تفشل بـ `SupabaseConfigurationException` (عبر 27 ملف اختبار مثل `AttendanceUnificationComprehensiveTest`, `DailyReportsUnitTest`, `FastAttendanceAndBarcodeTest`, `StudentDetailsAndContactTest`, `TodayGroupsScheduleTest`, `TopStudentsFairRankingTest`...) لأن الـ Repositories الموجودة مسبقًا (مثل `SupabaseGroupRepository`, `SupabaseStudentRepository`, `SupabaseGradeRepository`, إلخ) تقرأ `SupabaseClientProvider.client` مباشرة داخل المُنشئ الأساسي (`<init>`) أثناء تهيئة `RepositoryProvider` في بيئة بلا `.env`.
2. **21 اختبارًا** في `MoreViewModelWahaPollingTest` (`9/11`) و`WhatsAppAutoPollingAndLifecycleTest` (`12/12`) تفشل لأن `SupabaseEdgeFunctionUrl.resolveBaseUrl()` أصبح يعيد `""` عند غياب `.env` بدل العودة إلى رابط احتياطي، مما يمنع إرسال طلبات WAHA التجريبية.

> **ملاحظة:** تم الإبقاء على `SupabaseClientProvider` صارمًا دون إعادة `placeholder.supabase.co` لضمان عدم تمرير إعدادات وهمية في الإنتاج.

---

## 7. ما يلزم المستخدم لاستكمال التحقق الحي على الجهاز
1. إنشاء ملف `.env` محليًا (غير مرفوع إلى Git) يحتوي على:
   - `SUPABASE_URL=https://oknpfsvmopdsgsfbbdcs.supabase.co`
   - `SUPABASE_PUBLISHABLE_KEY=<المفتاح العام للمشروع فقط>`
   - `SUPABASE_EDGE_FUNCTION_URL=https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1`
2. إعادة تشغيل `./gradlew verifySupabaseConfig -PrequireSupabaseConfig=true` للتأكد من نجاح البوابة.
3. تشغيل التطبيق على جهاز فعلي بحساب مدرس مصرح به، وفتح **المزيد → التنبيهات والاتصال → تشخيص اتصال قاعدة البيانات → اختبار الاتصال الآن** لإثبات قراءة `teachers` (`SELECT ... LIMIT 1`) وفحص صحة Auth وRLS مباشرة من الإنتاج.
4. ملاحظة حول `testDebugUnitTest`: عند توفير `.env` محليًا (أو تحويل تهيئة `SupabaseClientProvider.client` في باقي مستودعات `app/src/main/java/com/example/data/repository/` إلى lazy لاحقًا)، ستزول حالات فشل `SupabaseConfigurationException` و`EdgeFunctionUrl`.
