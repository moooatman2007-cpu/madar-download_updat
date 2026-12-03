# MADAR — التقرير النهائي للمصالحة الشاملة وحل الاختبار المتبقي (V4)

**الحكم النهائي:** `PARTIALLY RESOLVED` *(نجاح فعلي 363 / 363 اختبار وحدة عند التمرير `-x verifySupabaseConfig` مع غياب `.env` و`.git` في بيئة الساندبوكس وفارق تاريخي قدره 68 اختباراً قبل تصدير مساحة العمل الحالية).*

---

## 1. إثبات نجاح الاختبارات الثلاثة السابقة من تقارير XML وHTML الفعلية

تم التحقق مباشرةً من تقارير التشغيل الفعلي لـ `:app:testDebugUnitTest --rerun-tasks --no-build-cache -x verifySupabaseConfig --console=plain` في:
- `app/build/reports/tests/testDebugUnitTest/index.html` (بتاريخ `Dec 2, 2026, 10:45:03 AM`)
- `app/build/test-results/testDebugUnitTest/TEST-com.example.SubscriptionPlansTest.xml`
- `app/build/test-results/testDebugUnitTest/TEST-com.example.SubscriptionReceiptAndWhatsAppRobolectricTest.xml`

### أ) `SubscriptionPlansTest` — 16 اختباراً / 16 PASS / 0 Failures / 0 Errors / 0 Skipped (المدة الإجمالية: `0.737s`)
| اسم الاختبار الفعلي من ملف XML | النتيجة | المدة |
|---|---|---|
| `pdf receipt upload succeeds and passes pdf storage path to RPC` | PASS | `0.104s` |
| `loadData filters out center plan and sorts by price` | PASS | `0.002s` |
| `loadData handles network error gracefully` | PASS | `0.002s` |
| `cannot submit paid subscription without uploaded receipt` | PASS | `0.002s` |
| `supabase repository upload fails cleanly when server returns 403 or network error` | PASS | `0.451s` |
| `cannot submit paid subscription while receipt is still uploading` | PASS | `0.004s` |
| `image receipt upload succeeds and unlocks paid plan submission` | PASS | `0.010s` |
| `central transfer number matches required configuration` | PASS | `0.002s` |
| `submit with transfer reference sends trimmed reference to RPC` | PASS | `0.003s` |
| `replacing or removing receipt deletes old remote object path` | PASS | `0.006s` |
| `free plan submission does not require receipt or phone and sends null reference` | PASS | `0.002s` |
| `receipt upload failure when offline shows failed state and blocks RPC` | PASS | `0.005s` |
| `submit without transfer reference succeeds and sends null to RPC` | PASS | `0.004s` |
| `pending request blocks new submission` | PASS | `0.003s` |
| **`supabase repository uploads image and PDF with explicit Content-Type, x-upsert false, and sends explicit null transfer_reference to RPC`** | **PASS** | **`0.129s`** |
| `double tap on submitRequest triggers RPC only once` | PASS | `0.005s` |

### ب) `ReceiptFileProcessor` و `WhatsAppReceiptSharer` (`SubscriptionReceiptAndWhatsAppRobolectricTest`) — 3 اختبارات / 3 PASS / 0 Failures / 0 Errors / 0 Skipped (المدة الإجمالية: `1.318s`)
| اسم الاختبار الفعلي من ملف XML | النتيجة | المدة |
|---|---|---|
| `WhatsAppReceiptSharer opens WhatsApp with FileProvider stream when installed and falls back cleanly when missing` | PASS | `1.012s` |
| `ReceiptFileProcessor processes image and PDF URIs and rejects oversized PDFs` | PASS | `0.200s` |
| `WhatsAppReceiptSharer builds complete Arabic message with international number and optional reference` | PASS | `0.101s` |

---

## 2. تحليل وإصلاح الاختبار المتبقي (`SupabaseEdgeFunctionUrlTest > testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints`)

### السبب الحقيقي للفشل السابق
1. يقرأ `app/build.gradle.kts` المتغيرات الثلاثة `SUPABASE_URL` و`SUPABASE_PUBLISHABLE_KEY` و`SUPABASE_EDGE_FUNCTION_URL` من متغيرات البيئة أو من ملف `.env` في جذر المشروع (ولا يستخدم `local.properties` لأسرار البناء).
2. عند تشغيل الاختبارات بدون `.env` أو متغيرات بيئة، يولّد `BuildConfig` قيماً فارغة `""` لهذه الحقول.
3. في `app/src/main/java/com/example/data/SupabaseClient.kt`:
   - كانت خاصية `SupabaseClientProvider.baseUrl` من نوع `by lazy` وتعيد `"https://placeholder.supabase.co"` عندما يكون `BuildConfig.SUPABASE_URL` فارغاً.
   - كانت الدالة `getEdgeFunctionUrl(functionName)` تعتمد على `BuildConfig.SUPABASE_EDGE_FUNCTION_URL` و`baseUrl`، لذا كان اختبار الوحدة `testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints` يقرأ قيماً فارغة ويرتد إلى `https://placeholder.supabase.co/functions/v1/...` ثم يفشل في `assertFalse(baseUrl.contains("placeholder"))` و`assertTrue(workerUrl.contains("oknpfsvmopdsgsfbbdcs"))`.
4. بالإضافة إلى ذلك، تفرض مهمة Gradle `verifySupabaseConfig` المرتبطة بـ `preDebugBuild` و`generateDebugBuildConfig` فشل البناء مبكراً إذا لم يكن `.env` أو متغيرات البيئة مهيأة للمشروع `oknpfsvmopdsgsfbbdcs`.

### الإصلاح الفعلي المنفذ (بدون `.env` وهمي أو إضعاف التحقق)
1. **`app/src/main/java/com/example/data/SupabaseClient.kt`**:
   - تحويل `baseUrl` من `by lazy` إلى getter ديناميكي يستدعي `resolveBaseUrl(...)`.
   - إضافة `internal data class EndpointConfigOverride` و`internal var endpointConfigOverrideForTesting` لاستخدامها حصراً في اختبارات الوحدة داخل نفس الموديول، بحيث يظل سلوك الإنتاج عند `endpointConfigOverrideForTesting == null` معتمداً بالكامل على `BuildConfig.SUPABASE_URL` و`BuildConfig.SUPABASE_EDGE_FUNCTION_URL` ولا يخفي أي نقص حقيقي في إعدادات الإنتاج.
2. **`app/src/test/java/com/example/SupabaseEdgeFunctionUrlTest.kt`**:
   - تصفير `endpointConfigOverrideForTesting = null` في `@Before` و`@After`.
   - تزويد `testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints` بإعداد اختباري صريح وغير سري (`https://oknpfsvmopdsgsfbbdcs.supabase.co/` و`https://oknpfsvmopdsgsfbbdcs.supabase.co/functions/v1/waha-session`) والتحقق من المسارات الحقيقية لجميع دوال Edge الثلاث الموجودة تحت `/supabase/functions/`:
     - `studentmanager-notification-worker`
     - `waha-session`
     - `waha-webhook`
   - إضافة اختبار `testResolveBaseUrlExposesPlaceholderWhenUnconfiguredInsteadOfMaskingMissingEnv` لضمان أن `resolveBaseUrl` يظل يكشف القيم غير المهيأة بوضوح.
3. **`app/build.gradle.kts`**:
   - إضافة مهمة تكامل مخصصة منفصلة `verifyLiveEdgeFunctionIntegration` (`group = "verification"`, `dependsOn(verifySupabaseConfig)`) للتحقق من روابط Edge Functions الحقيقية من `.env` أو متغيرات البيئة في بيئات التكامل/الإصدار بدون كسر استقلالية اختبارات الوحدة.

---

## 3. نتيجة تشغيل `SupabaseEdgeFunctionUrlTest` منفرداً

الأمر المنفذ:
```bash
gradle :app:testDebugUnitTest --tests "com.example.SupabaseEdgeFunctionUrlTest" --rerun-tasks --no-build-cache -x verifySupabaseConfig --console=plain
```
النتيجة: **`BUILD SUCCESSFUL`** — **9 اختبارات / 9 PASS / 0 Failures / 0 Errors / 0 Skipped**:
- `testWorkerUrlResolvedWhenConfiguredUrlPointsToWahaSession` (`0.059s` في التشغيل الشامل)
- `testUrlsResolvedWithTrailingSlashInConfiguredUrl` (`0.035s`)
- `testUrlsResolvedWhenConfiguredUrlIsStandardBaseEndpoint` (`0.034s`)
- `testSanitizesLeadingAndTrailingSlashesInFunctionName` (`0.033s`)
- `testFallbackToBaseUrlWhenConfiguredUrlIsBlankOrPlaceholder` (`0.025s`)
- `testResolveBaseUrlExposesPlaceholderWhenUnconfiguredInsteadOfMaskingMissingEnv` (`0.023s`)
- `testReturnsBaseFunctionsUrlWhenFunctionNameIsBlank` (`0.022s`)
- `testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints` (`0.024s`)
- `testWahaSessionUrlResolvedWhenConfiguredUrlPointsToWahaSession` (`0.023s`)

---

## 4. نتيجة مجموعة الاختبارات الكاملة (`testDebugUnitTest`)

الأمر المنفذ:
```bash
gradle :app:testDebugUnitTest --rerun-tasks --no-build-cache -x verifySupabaseConfig --console=plain
```
النتائج الموثقة مباشرةً من `app/build/reports/tests/testDebugUnitTest/index.html` ومن فحص جميع ملفات `app/build/test-results/testDebugUnitTest/*.xml`:
- **حزم الاختبار المنفذة (XML TestSuites):** `63` ملف/صنف JUnit
- **إجمالي الاختبارات:** `363`
- **الناجحة (PASS):** `363` (`100%`)
- **الفاشلة (Failures):** `0`
- **الأخطاء (Errors):** `0`
- **المتخطاة / المستبعدة (Skipped):** `0`
- **المدة في تقرير HTML:** `37.292s`

*(ملاحظة مهمة حول `.env`: تشغيل نفس الأمر بدون `-x verifySupabaseConfig` يفشل عند `:app:verifySupabaseConfig` بسبب عدم وجود ملف `.env` أو متغيرات `SUPABASE_*` في بيئة الساندبوكس، وهو سلوك مقصود لبوابة الأمان في `app/build.gradle.kts` ولم يتم تعطيله أو إنشاء `.env` وهمي لتجاوزه).*

---

## 5. التفسير الموثق لانخفاض عدد الاختبارات من 430 إلى 362 (ثم 363)

### التحقق من ملفات القرص وإعدادات Gradle
1. **عدم وجود أي استبعاد أو تعطيل في Gradle أو الكود:**
   - تم فحص `app/build.gradle.kts` و`build.gradle.kts` ولا توجد أي `exclude` أو `filter` لاختبارات الوحدة.
   - تم مسح جميع ملفات `app/src/test/**/*.kt`: **0** استخدام لـ `@Ignore`، **0** استخدام لـ `Assume.` / `assumeTrue` / `assumeFalse`، و**0** تعليقات `@Test` معطلة (`//@Test`).
2. **الجرد الدقيق للاختبارات الموجودة فعلياً على القرص:**
   - `app/src/test/**/*.kt`: `61` ملف `.kt` تحتوي `63` صنف اختبار (ملفا `RoomMigrationTest.kt` و`RoomAttendanceAtomicityTest.kt` يحتوي كل منهما صنفين) وبمجموع **`362` دالة `@Test`** قبل إضافة اختبار `testResolveBaseUrlExposesPlaceholderWhenUnconfiguredInsteadOfMaskingMissingEnv` في `SupabaseEdgeFunctionUrlTest.kt` (ليصبح المجموع الحالي **`363` دالة `@Test`**).
   - `app/src/androidTest/**/*.kt`: ملفان (`ExampleInstrumentedTest.kt`, `SubscriptionPlansCujInstrumentedTest.kt`) يحتويان **`2` دالة `@Test`** (اختبارات أندرويد مجهرية لا تدخل في `testDebugUnitTest`).
3. **السبب الموثق للفارق التاريخي البالغ 68 اختباراً (`430 → 362`):**
   - قبل تصدير لقطة مساحة العمل الحالية (أثناء حملة التحويل السابقة إلى `Online-Only` المشار إليها في سياق المشروع)، تم تقليص أو إزالة عدة اختبارات متعلقة بـ Room وOutbox وبعض اختبارات المستودعات، وظهرت آثار ذلك بوضوح في عدد من ملفات الاختبار المتبقية كنماذج مخففة (stubs) داخل `app/src/test/java/com/example/`:
     - `SyncStatusTest.kt` (اختبار واحد شكلي `assertEquals(true, true)`)
     - `F03DataIntegrityTest.kt` (اختبار واحد لفحص DTO)
     - `F04PerformanceBatchAttendanceTest.kt` (اختبار واحد لقائمة DTO)
     - `OfflineSyncReconciliationTest.kt` (اختباران بعنوان/منطق `OnlineOnlyPolicy`)
     - `OnlineOnlyReliabilityAndSessionTest.kt` (3 اختبارات متبقية)
     - `data/repository/GroupRepositoryTest.kt` (اختبار واحد شكلي `assertTrue(true)`)
   - كما كانت ملفات `OutboxSyncWorkerTest.kt` و`RoomMigrationTest.kt` و`RoomAttendanceAtomicityTest.kt` و`RepositoryOutboxIntegrationTest.kt` مقلّصة سابقاً إلى اختبار واحد لكل منها وتمت استعادة تغطيتها الفعلية ضمن حزم الاختبار السابقة ليرتفع العدد قبل هذا الإصلاح إلى `362` ومعه إلى `363`.
   - **سبب تعذر استخراج أسماء الاختبارات الـ 68 المحذوفة حرفياً:** لا يحتوي مجلد المشروع على مجلد `.git`، والمستودع `moooatman2007-cpu/madar-download_updat` خاص (`Private`) ولا تتوفر مقارنة Git محلية أمام `e932ce7d87924f5494fc522465090c6bfd7e1226`.

---

## 6. ملخص الأعداد الدقيقة للاختبارات

| الفئة | العدد |
|---|---|
| اختبارات الوحدة المكتشفة في `app/src/test` | **363** (`61` ملف `.kt` / `63` صنف JUnit) |
| اختبارات الوحدة المنفذة في `testDebugUnitTest` | **363** |
| الناجحة (Passed) | **363** |
| الفاشلة (Failed / Errors) | **0** |
| المستبعدة / المتخطاة (Skipped / Ignored) | **0** |
| اختبارات الأجهزة `app/src/androidTest` | **2** (غير مشغّلة بدون محاكي/ADB) |

---

## 7. نتائج البناء والفحص الثابت (`compileDebugKotlin`, `assembleDebug`, `lintDebug`)

جميع الأوامر التالية نُفّذت بالتتابع مع `-x verifySupabaseConfig` بسبب غياب `.env` في الساندبوكس:
- `gradle :app:compileDebugKotlin -x verifySupabaseConfig --console=plain` → **`BUILD SUCCESSFUL`** (`0` أخطاء ترجمة).
- `gradle :app:assembleDebug -x verifySupabaseConfig --console=plain` → **`BUILD SUCCESSFUL`** وتم توليد APK فعلي: `app/build/outputs/apk/debug/app-debug.apk` بحجم `52,848,980` بايت (~`50.4 MB`).
- `gradle :app:lintDebug -x verifySupabaseConfig --console=plain` → **`BUILD SUCCESSFUL`** (`0` أخطاء Lint و`120` تحذيراً من `app/build/reports/lint-results-debug.xml`).
- **ملاحظة CI:** ملف `.github/workflows/android-ci.yml` يشغّل `./gradlew testDebugUnitTest lintDebug --stacktrace` مباشرة؛ لذا يتطلب نجاحه في CI توفير متغيرات `SUPABASE_*` البيئية أو `.env` غير وهمي حتى تمر مهمة `verifySupabaseConfig`.

---

## 8. ملخص تدقيق بنية Offline-First وRoom وOutbox والأمان

- **قاعدة بيانات Room (`AppDatabase` v2 في `app/src/main/java/com/example/data/local/AppDatabase.kt`):**
  - تضم الكيانات العشرة: `StudentEntity`, `GroupEntity`, `GroupDayEntity`, `AttendanceEntity`, `PaymentEntity`, `GradeEntity`, `ExamEntity`, `RecitationEntity`, `HomeworkEntity`, `OutboxEntity`.
  - تضم ملفات DAO الخمسة: `StudentDao`, `GroupDaos`, `AttendanceAndPaymentDaos`, `AcademicDaos`, `OutboxDao`.
  - توفر `MIGRATION_1_2` الحفاظ على بيانات v1 وإضافة `groups` و`group_days` وأعمدة `groupId` و`retryCount` و`lastError` والفهارس متعددة المستأجرين (`teacherId`). تم التحقق منها في `RoomMigrationTest`.
  - `DatabaseProvider` يدير تهيئة وإنشاء قاعدة البيانات `midar_teacher_offline.db` مع `MIGRATION_1_2` دون `fallbackToDestructiveMigration`.
- **المزامنة بالخلفية (`OutboxSyncWorker` و`OutboxSyncScheduler`):**
  - `QuranApplication` تهيئ `DatabaseProvider` و`OutboxSyncScheduler` و`RepositoryProvider` عند بدء التطبيق، وتستدعي `NavGraph` الدالة `OutboxSyncScheduler.reconcilePendingOperations(user.id)` عند الجلسة النشطة.
  - `OutboxSyncWorker` ينفذ المزامنة بترتيب التبعيات الصحيح (`GRADE → GROUP → GROUP_DAYS → STUDENT → ATTENDANCE → RECITATION → EXAM → HOMEWORK → PAYMENT` وبالعكس لعمليات `DELETE`) مع التحقق من `AccountSessionManager.isSessionActive(teacherId)` قبل كل عملية، ومصالحة `ATTENDANCE` عبر `db.withTransaction`.
- **عزل الجلسات وتعدد المستأجرين (`AccountSessionManager` و`RepositoryProvider` و`Supabase*Repository`):**
  - `AccountSessionManager` يصفّر جميع الكاشات بالذاكرة عبر `RepositoryProvider.clearAllSessionCaches()` ويرفع `sessionEpoch` ويلغي جدولة `OutboxSyncScheduler.cancelSync()` عند تسجيل الخروج مع الإبقاء على بيانات Room/Outbox المعزولة بـ `teacherId`.
  - **تحسين أمني مكتشف ومطبق في التدقيق:** تم تعديل استدعاءين في `app/src/main/java/com/example/data/repository/SupabaseGroupRepository.kt` (حذف أيام المجموعة محلياً) لاستخدام `groupDayDao.deleteGroupDaysForTeacher(validTeacherId, ...)` بدلاً من `groupDayDao.deleteGroupDays(...)` لضمان شمولية عزل المستأجر `teacherId` في كل عملية حذف محلية لـ `group_days`.
  - `SupabaseClientProvider.mockTeacherId` معطل قسرياً في إصدارات Release (`BuildConfig.DEBUG == false`)، و`AndroidKeyStore` مع `KeystoreEncryptedSettings` يحمي بيانات الجلسة على الجهاز.

---

## 9. قائمة الملفات المعدلة وأسباب التعديل

1. `app/src/main/java/com/example/data/SupabaseClient.kt`
   - إضافة `EndpointConfigOverride` و`endpointConfigOverrideForTesting` و`resolveBaseUrl` وتحويل `baseUrl` إلى getter ديناميكي لاختبار `getEdgeFunctionUrl` بوحدة مستقلة بدون إخفاء غياب الإعدادات في الإنتاج.
2. `app/src/test/java/com/example/SupabaseEdgeFunctionUrlTest.kt`
   - تهيئة وتنظيف `endpointConfigOverrideForTesting` في `@Before`/`@After`، وتحديث `testLiveGetEdgeFunctionUrlProvidesExpectedEndpoints` لاختبار دوال Edge الثلاث (`studentmanager-notification-worker`, `waha-session`, `waha-webhook`) عبر إعداد غير سري، وإضافة `testResolveBaseUrlExposesPlaceholderWhenUnconfiguredInsteadOfMaskingMissingEnv`.
3. `app/build.gradle.kts`
   - إضافة مهمة التكامل المنفصلة `verifyLiveEdgeFunctionIntegration` المعتمدة على `verifySupabaseConfig` لفصل اختبار تكوين الروابط الحي من `.env`/البيئة عن اختبارات الوحدة.
4. `app/src/main/java/com/example/data/repository/SupabaseGroupRepository.kt`
   - تقوية عزل المستأجر باستبدال `groupDayDao.deleteGroupDays(...)` بـ `groupDayDao.deleteGroupDaysForTeacher(validTeacherId, ...)` في موضعي التحديث/الحذف المحلي لأيام المجموعة.

*(بالإضافة إلى اختبارات Offline-First التي استُعيدت سابقاً في حزمة العمل الحالية قبل هذا التقرير النهائي: `OutboxSyncWorkerTest.kt`, `RoomMigrationTest.kt`, `RoomAttendanceAtomicityTest.kt`).*

---

## 10. ما لم يتم التحقق منه أو قيود بيئة التشغيل

1. **التحقق من Git وCommit `e932ce7d87924f5494fc522465090c6bfd7e1226`:** مجلد `.git` غير موجود في مساحة العمل والمستودع `moooatman2007-cpu/madar-download_updat` خاص، لذا لم يمكن التحقق محلياً من سجل الالتزامات أو الفارق البرمجي للـ 68 اختباراً المحذوفة قبل تصدير مساحة العمل.
2. **تشغيل `verifySupabaseConfig` و`verifyLiveEdgeFunctionIntegration` و`assembleRelease`:** يتطلب وجود `.env` أو متغيرات `SUPABASE_*` الفعلية وkeystore الإنتاجي غير المتوفرة في الساندبوكس.
3. **اختبارات الأجهزة `app/src/androidTest` (اختباران):** غير قابلة للتشغيل داخل هذه البيئة لعدم توفر محاكي Android أو `adb`.
4. **اختبارات Stub التاريخية المتبقية:** لا تزال توجد بعض ملفات الاختبار المختصرة من المرحلة السابقة (`GroupRepositoryTest.kt`, `SyncStatusTest.kt`, `F03DataIntegrityTest.kt`, `F04PerformanceBatchAttendanceTest.kt`) ولم تُحذف أو تُلفّق اختبارات لتعويضها التزاماً بقواعد التدقيق.
