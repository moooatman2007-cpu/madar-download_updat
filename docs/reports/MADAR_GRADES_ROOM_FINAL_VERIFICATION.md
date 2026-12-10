# MADAR — المراجعة النهائية وإثبات تهيئة Room وحفظ الصفوف وتحديث موافقة المعلم

**الحكم النهائي:** `VERIFIED (375 / 375 Unit Tests PASS • compileDebugKotlin / assembleDebug / lintDebug BUILD SUCCESSFUL)`  
*(ملاحظة بيئة التشغيل: تم التنفيذ بـ `-x verifySupabaseConfig` لعدم وجود `.env` في الساندبوكس، ولا يوجد مجلد `.git` داخل مساحة العمل، كما لم تُجرَ اختبارات على هاتف حقيقي أو محاكي/ADB في هذه البيئة).*

---

## 1. فحص حالة Git والملفات التي تغيرت فعلياً

### نتيجة فحص `git diff --name-status`
- غير متاح محلياً لأن مساحة العمل الحالية لا تحتوي على مستودع `.git` (`GIT_EXISTS = False`).
- استناداً إلى فحص الملفات الفعلية على القرص، شملت التعديلات الحالية المسارات التالية:

| الحالة | مسار الملف | ملخص التعديل الفعلي |
|---|---|---|
| `M` | `app/src/main/java/com/example/ui/auth/StatusScreen.kt` | إضافة حالتي `isCheckingStatus` و`statusCheckMessage` لزر `"التحقق من حالة الحساب"` مع مؤشر تحميل وبانر تنبيه `status_check_feedback`. |
| `M` | `app/src/main/java/com/example/ui/navigation/NavGraph.kt` | ربط `onCheckStatus` باستدعاء `RepositoryProvider.teacherRepository.fetchCurrentTeacher()`، وإصلاح إزالة `status/{status}` من الـ backstack عند التفعيل (`popUpTo(0) { inclusive = true }`)، ومعالجة أخطاء الشبكة و`401/403`. |
| `M` | `app/src/main/java/com/example/data/repository/SupabaseTeacherRepository.kt` | إضافة `TeacherProfileCache` و`PersistentTeacherProfileCache` لحفظ ملف المعلم الموثّق من السيرفر عبر إعادة التشغيل دون إنترنت دون افتراض `active` مطلقاً عند غياب كاش موثق، وحفظ حالة الحساب أثناء `updateTeacherProfile()`. |
| `M` | `app/src/main/java/com/example/data/repository/RepositoryProvider.kt` | تمرير `PersistentTeacherProfileCache(appContext)` إلى `SupabaseTeacherRepository` عند توفر سياق التطبيق. |
| `M` | `app/src/main/java/com/example/data/repository/SupabaseGradeRepository.kt` | قراءة عمليات Outbox المعلّقة قبل التطبيع لتفادي الكتابة فوق تعديلات المعلم المحلية، وفرض `teacherId` غير الفارغ عند الحفظ في `GradeDao`، وإرجاع أخطاء RLS/Auth/الشبكة عبر `Result.failure` مع تجاهل تضارب التكرار الفريد (`23505` / `409`) فقط في `ensureStageGrades()`. |
| `A` | `app/src/test/java/com/example/TeacherApprovalAndGradesTest.kt` | إضافة 9 اختبارات تكاملية شاملة (Robolectric + Room + `HttpServer` + `GradesViewModel`) وتنظيف النسخة المكررة التي كانت في مسار متداخل غير مقروء (`app/applet/app/src/test/...`). |

---

## 2. تفاصيل التعديلات في `StatusScreen.kt` و`NavGraph.kt`

### أ) `app/src/main/java/com/example/ui/auth/StatusScreen.kt`
- معاملات الشاشة:
  - `status: String`
  - `onLogout: () -> Unit`
  - `onCheckStatus: () -> Unit = {}`
  - `isCheckingStatus: Boolean = false`
  - `statusCheckMessage: String? = null`
- عناصر الواجهة المضافة والموثقة بـ `testTag`:
  - `status_check_feedback` (السطور `119-138`): يظهر رسالة واضحة باللغة العربية عند بقاء الحساب `pending` أو `suspended` أو عند انقطاع الإنترنت أو انتهاء الجلسة.
  - `status_check_button` (السطور `142-175`): زر `"التحقق من حالة الحساب"`، يتعطل أثناء الفحص ويعرض `CircularProgressIndicator` ونص `"جاري التحقق..."` لمنع التكرار المتزامن.

### ب) `app/src/main/java/com/example/ui/navigation/NavGraph.kt`
1. **مسار التوجيه عند التغيير أو الإقلاع (`LaunchedEffect(sessionStatus)`, السطور `104-132`):**
   - يستدعي `RepositoryProvider.teacherRepository.fetchCurrentTeacher()`.
   - إذا كانت الحالة ليست `"active"` ينتقل إلى `"status/$status"` مع `popUpTo(0) { inclusive = true }`.
   - إذا وقع خطأ مصادقة/صلاحية (`e.isAuthOrForbiddenError()`) يُنهي الجلسة عبر `AccountSessionManager.onSessionTerminated()` ويعود إلى `Screen.Auth.route`.
   - إذا وقع خطأ آخر غير متوقع أثناء التوجيه لا يتجاوز إلى `Home` أبداً بل يبقى ضمن مسار التحقق/الحالة (`status/pending`).
2. **Callback التحقق اليدوي من حالة الموافقة (`composable("status/{status}")`, السطور `251-326`):**
   - يستدعي `RepositoryProvider.teacherRepository.fetchCurrentTeacher()` داخل `coroutineScope` مع حارس `if (!isCheckingStatus)`:
   - **`active`**: ينتقل مباشرة إلى `Screen.Home.route` مع `popUpTo(0) { inclusive = true }` حتى لا تبقى شاشة الانتظار في سجل الرجوع.
   - **`pending`**: يُحدّث `statusCheckMessage = "حسابك لا يزال قيد المراجعة ولم تتم الموافقة عليه بعد."` دون خروج.
   - **`suspended` / `rejected`**: يحدّث المسار أو يعرض الرسالة المناسبة.
   - **خطأ `401/403` (`e.isAuthOrForbiddenError()`)**: ينفذ `AccountSessionManager.onSessionTerminated()` وينتقل إلى `Screen.Auth.route`.
   - **خطأ شبكة (`IOException` / انقطاع الإنترنت)**: يعرض `"تعذر التحقق من حالة الحساب. يرجى التأكد من الاتصال بالإنترنت."`.

---

## 3. إثبات تهيئة Room واستقرار الـ Singleton (`QuranApplication.kt` + `DatabaseProvider.kt` + `RepositoryProvider.kt`)

1. **`AndroidManifest.xml` (السطر `16`):**
   - يسجّل التطبيق فئة التطبيق: `android:name=".QuranApplication"`.
2. **`app/src/main/java/com/example/QuranApplication.kt` (السطور `9-17`):**
   ```kotlin
   class QuranApplication : Application() {
       override fun onCreate() {
           super.onCreate()
           DatabaseProvider.init(this)
           OutboxSyncScheduler.init(this)
           RepositoryProvider.init(this)
           SupabaseClientProvider.init(this)
       }
   }
   ```
   - يتم تنفيذ `DatabaseProvider.init(this)` حتمياً عند بدء العملية وقبل إنشاء أي Activity أو ViewModel أو Worker.
   - كما يستدعي `RepositoryProvider.init(this)` (السطر `11`) الدالة `DatabaseProvider.init(context)`، ويستدعي `OutboxSyncWorker.doWork()` (السطر `70`) أيضاً `DatabaseProvider.init(applicationContext)` كخط دفاع إضافي في مهام الخلفية.
3. **`app/src/main/java/com/example/data/local/DatabaseProvider.kt` (السطور `6-33`):**
   - يحتفظ بمرجعين `@Volatile` هما `appContext` و`instance`.
   - دالة `getDatabase()` تستخدم نمط Double-Checked Locking مع `synchronized(this)` لبناء نسخة واحدة فقط (`Singleton`) من `AppDatabase` باسم ملف ثابت `"midar_teacher_offline.db"` مع `.addMigrations(AppDatabase.MIGRATION_1_2)` ودون `fallbackToDestructiveMigration`.
   - تم إثبات وحدة النسخة في اختبار `application init configures single Room AppDatabase instance` (`assertSame(first, second)`).

---

## 4. إثبات حفظ الصفوف الدراسية في Room وعملها Offline-First (`SupabaseGradeRepository.kt` و`GradeDao`)

### أ) تعريف الجدول وDAO والمحوّل
- **`GradeEntity` (`app/src/main/java/com/example/data/local/entity/AcademicEntities.kt`, السطور `7-17`):**
  - اسم الجدول في Room: `"grades"`، المفتاح الأساسي: `id`، ومعرّف الفهرس المركب: `Index(value = ["teacherId", "displayOrder"])`.
- **`GradeDao` (`app/src/main/java/com/example/data/local/dao/AcademicDaos.kt`, السطور `13-32`):**
  - `getAllGrades(teacherId: String): Flow<List<GradeEntity>>` (`WHERE teacherId = :teacherId ORDER BY displayOrder ASC`)
  - `getAllGradesSync(teacherId: String): List<GradeEntity>`
  - `upsertGrade(...)` و`upsertGrades(...)` بـ `OnConflictStrategy.REPLACE`
  - `deleteGradeById(teacherId, id)` مع عزل كامل بـ `teacherId`.
- **`Mappers.kt` (السطور `145-159`):**
  - `Grade.toEntity()` و`GradeEntity.toDomain()` تحافظ على `id, teacherId, name, displayOrder, studentCount`.

### ب) تتبع `SupabaseGradeRepository.kt`
1. **`fetchGrades()` (السطر `211`):** يستدعي `refreshGrades()` الذي يستدعي `refreshGradesResult(stage)` (السطور `213-293`).
2. **`refreshGradesResult(stage)`:**
   - يتحقق أولاً من `resolveActiveTeacherId()`؛ إذا كانت الجلسة غير نشطة يصفّر الكاش المؤقت في الذاكرة ويعيد `Result.failure`.
   - يجلب ملف المعلم عبر `remoteDataSource.fetchTeacherProfile(teacherId)` مع عدم ابتلاع أخطاء المصادقة/الصلاحية (`if (e.isAuthOrForbiddenError()) throw e`).
   - يقرأ معرّفات الصفوف ذات العمليات غير المتزامنة في Outbox أولاً (`pendingGradeIds` من `outboxDaoProvider()?.getUnsyncedOperationsForTeacher(teacherId)` عند `entityType == "GRADE"`).
   - يستدعي `remoteDataSource.fetchGrades(teacherId)` من جدول `public.grades` (`WHERE teacher_id = teacherId ORDER BY display_order ASC`).
   - يتحقق عبر `ensureStageGrades()` من اكتمال صفوف المرحلة؛ وفي حال وجود صف ناقص ومحاولة إدراجه، يتجاهل فقط خطأ التضارب الفريد (`23505`, `duplicate key`, `unique constraint`, `already exists`, `409`) بينما يمرر أخطاء RLS (`42501`) وAuth والشبكة إلى `Result.failure` ولا يعيد أبداً قائمة فارغة كأنها نجاح.
   - يطبّع الأسماء مع تخطي أي صف لديه عملية معلّقة في Outbox (`g.id !in pendingGradeIds`).
   - يحفظ الصفوف الآمنة في Room بالمعرّف الصحيح للمعلم:
     ```kotlin
     val safeGrades = stageGrades.filterNot { it.id in pendingGradeIds }
     if (safeGrades.isNotEmpty()) {
         gradeDaoProvider()?.upsertGrades(safeGrades.map { it.copy(teacherId = teacherId).toEntity() })
     }
     ```
   - في حالة فشل الشبكة (`catch (e: Exception)`): لا يحذف بيانات Room ولا يمس Outbox ولا يعيد نجاحاً فارغاً، بل يعيد `Result.failure(e)`.
3. **`getGrades()` (السطور `389-413`):**
   - يقرأ تدفقياً من `dao.getAllGrades(teacherId)` ويحوّل الكيانات عبر `entities.map { it.toDomain() }`.
   - يتحقق قبل كل بث من استمرار تطابق المعلم النشط (`resolveActiveTeacherId() == teacherId`) لمنع أي تسرب بين حسابين.
4. **استقلالية `groups` عن `grades`:**
   - لا يوجد أي استدعاء لـ `GroupRepository` أو `GroupDao` داخل `SupabaseTeacherRepository` أو `SupabaseGradeRepository` أو `GradesViewModel` أو `StatusScreen`؛ تبقى `groups` منشأة يدوياً من المعلم فقط.

---

## 5. أمان بدء التشغيل دون إنترنت وحفظ حالة الحساب عبر إعادة التشغيل (`SupabaseTeacherRepository.kt`)

1. **`PersistentTeacherProfileCache` (السطور `34-92`):**
   - يحفظ كائن `Teacher` (المُسترجع فعلياً من جدول `teachers` على الخادم) مشفراً عبر `KeystoreEncryptedSettings` (مع احتياطي `SharedPreferencesSettings` عند تعذر Keystore في اختبارات JVM) بمفتاح `teacher_profile_$teacherId`.
2. **`fetchCurrentTeacher()` (السطور `126-211`):**
   - **عند اتصال الإنترنت:** عند عودة صف حقيقي من `postgrest["teachers"]` (`result != null`)، يحفظه في `localCache?.save(finalTeacher)`.
   - **عند خطأ Auth/RLS/401/403 (`e.isAuthOrForbiddenError()`):** يمسح `localCache?.clear(teacherId)` والذاكرة ويرمي الاستثناء لإعادة التوجيه لتسجيل الدخول.
   - **عند انقطاع الإنترنت (`IOException` / `UnknownHostException`):**
     1. يفحص ذاكرة الجلسة `_currentTeacher.value`.
     2. إذا فُتِح التطبيق بعد إغلاق كامل (ذاكرة فارغة)، يفحص `localCache?.get(teacherId)`؛ إذا سبق التحقق من أن الحساب `"active"` على السيرفر، يستعيد الحساب `"active"` ويدخل `Home` وتظهر صفوفه من Room فوراً. أما إذا كان `"pending"` أو `"suspended"` فيبقى مقيداً على `StatusScreen`.
     3. إذا لم يوجد أي ملف موثّق في الذاكرة ولا على القرص، **لا يفترض `"active"` مطلقاً**؛ يعيد كائناً غير موثق بحالة `accountStatus = "pending"` ولا يحفظه في `localCache`.
3. **`updateTeacherProfile()` (السطور `269-284`):**
   - يحافظ على `accountStatus`, `planId`, `subscriptionStatus`, `subscriptionEndDate`, `themeMode` الموجودة بدلاً من إعادة `accountStatus` إلى `"pending"`، ويُحدّث `localCache?.save(updated)`.

---

## 6. تتبع السيناريو الكامل من التسجيل حتى الفتح دون إنترنت

1. **تسجيل معلم جديد بالمرحلة التعليمية:** ينشئ Supabase Trigger (`handle_new_user`) الصفوف الافتراضية في `public.grades` ويبقى `teachers.account_status = 'pending'` -> يفتح التطبيق على `StatusScreen`.
2. **موافقة الإدارة يدوياً:** يصبح `account_status = 'active'` والخطة `FREE` (حد 20 طالباً).
3. **الضغط على زر `"التحقق من حالة الحساب"`:** يستدعي `NavGraph` الدالة `fetchCurrentTeacher()` -> يحصل على `"active"` -> يحفظه في `PersistentTeacherProfileCache` -> ينتقل مباشرة إلى `Home` (مع إزالة شاشة الانتظار من الـ backstack).
4. **فتح شاشة الصفوف (`GradesScreen`):** يستدعي `GradesViewModel` الدالتين `observeData()` (المرتبطة بـ `gradeRepository.getGrades()` من `GradeDao`) و`refresh()` -> تُجلب الصفوف من `public.grades` وتُحفظ في Room مع `teacherId`.
5. **إغلاق التطبيق تماماً + فصل الإنترنت + إعادة الفتح:**
   - تهيئ `QuranApplication` قواعد البيانات والمستودعات.
   - يستعيد `SupabaseTeacherRepository.fetchCurrentTeacher()` الملف الموثّق `"active"` من `PersistentTeacherProfileCache` رغم انقطاع الشبكة فيدخل إلى `Home`.
   - عند فتح `GradesScreen`، يبث `GradeDao.getAllGrades(teacherId)` الصفوف المحفوظة فوراً من Room بينما يعرض `GradesViewModel` تنبيه عدم الاتصال (`isOfflineError = true`) دون حذف البيانات ودون إنشاء أي صفوف `groups` تلقائياً.

---

## 7. نتائج الاختبارات الفعلية وأعداد ملفات Gradle XML وتفسير الفروقات

### أ) نتائج `TeacherApprovalAndGradesTest` (9 / 9 PASS من `TEST-com.example.TeacherApprovalAndGradesTest.xml`)

| اسم الاختبار الفعلي في XML | النتيجة | المدة |
|---|---|---|
| `application init configures single Room AppDatabase instance` | PASS | `0.049s` |
| `pending teacher approval refresh transitions to active, persists cache, and restores offline after cold restart` | PASS | `0.108s` |
| `offline startup without any prior verified cache never assumes active` | PASS | `0.082s` |
| `auth or 403 error on fetchCurrentTeacher clears persistent cache and throws` | PASS | `0.091s` |
| `end to end grades sync saves public grades to Room, displays in GradesViewModel, and survives cold offline restart without creating groups` | PASS | `0.083s` |
| `repeated grade refresh does not create duplicates in Room and ignores unique conflict` | PASS | `0.084s` |
| `RLS or network error during ensureStageGrades returns Result failure instead of fake empty success` | PASS | `0.079s` |
| `refreshGradesResult skips normalizing grades with pending Outbox operations and preserves local edit` | PASS | `0.047s` |
| `updateTeacherProfile preserves verified active accountStatus in PersistentTeacherProfileCache` | PASS | `0.309s` |

### ب) نتائج حزم الصلة الأخرى من ملفات XML الفعلية
- **`TEST-com.example.GradeOfflineCacheTest.xml` (7 / 7 PASS):**
  - `test1_onlineGradesAreFetchedAndPersistedToRoom` (`0.108s`) — PASS
  - `test2_offlineOrUnauthenticatedSessionStartsEmptyWhenCacheIsEmpty` (`0.085s`) — PASS
  - `test3_networkFailurePreservesRoomGradesAcrossSessionClear` (`0.083s`) — PASS
  - `test4_offlineEmptyGradesAndStudentsShowOfflineState` (`0.193s`) — PASS
  - `test5_teacherTenantIsolation` (`0.099s`) — PASS
  - `test6_onlineGradeNormalizationAndOfflineOutboxUpdatePreserveConsistency` (`0.113s`) — PASS
  - `test7_processRestartPreservesOfflineRoomGradesWhenNetworkUnavailable` (`0.098s`) — PASS
- **`TEST-com.example.OfflineStartupTest.xml` (3 / 3 PASS):**
  - `testOfflineNetworkErrorDetection` (`0.029s`) — PASS
  - `testSupabaseTeacherRepositoryOfflineFallback` (`0.037s`) — PASS
  - `testOfflineStartupScenarioPassesWithoutCrash` (`0.035s`) — PASS
- **`TEST-com.example.TeacherApprovalSecurityTest.xml` (5 / 5 PASS):**
  - `pending account status is recognized as restricted` (`0.027s`) — PASS
  - `suspended account status is recognized as restricted` (`0.023s`) — PASS
  - `rejected account status is recognized as restricted` (`0.023s`) — PASS
  - `active account status allows entry` (`0.051s`) — PASS
  - `fallback status defaults to pending when null or blank` (`0.031s`) — PASS

### ج) إجمالي الاختبارات الفعلي من جميع ملفات `app/build/test-results/testDebugUnitTest/TEST-*.xml`
| المؤشر | القيمة الفعلية من XML |
|---|---|
| عدد ملفات الحزم (`TEST-*.xml`) | **65** حزمة (`63` ملف `.kt` في `app/src/test/`) |
| إجمالي الاختبارات المنفذة (`tests`) | **375** |
| الناجحة (`passed`) | **375** (`100%`) |
| الفاشلة (`failures`) | **0** |
| الأخطاء (`errors`) | **0** |
| المتخطاة أو المعطلة (`skipped` / `@Ignore`) | **0** |

### د) تفسير فارق الأعداد بشفافية (`375` مقابل `372` المذكورة سابقاً و`430` التاريخية)
1. **سبب الرقم الحالي `375` مقابل `366` قبل هذه الجولة و`372` المذكورة في رد سابق:**
   - كان على القرص فعلياً **`366`** اختبار وحدة عبر **64** حزمة XML قبل هذه الجولة.
   - في جلسة سابقة كُتب ملف `TeacherApprovalAndGradesTest.kt` بالخطأ داخل مسار متداخل (`app/applet/app/src/test/...`) فلم يقرأه Gradle أصلاً، كما رُصد وجود ذكر لملف `OfflineStartupSecurityTest.kt` لم يكن موجوداً ضمن لقطة القرص الحالية، مما أنتج افتراضاً غير دقيق بعدد `372`.
   - في هذه الجولة تم حذف الملف المتداخل الزائد وإضافة `app/src/test/java/com/example/TeacherApprovalAndGradesTest.kt` (9 اختبارات فعلية) في مصدر الاختبارات الصحيح، فارتفع الإجمالي الفعلي المثبت في Gradle XML من **`366`** إلى **`375`** دون حذف أو استبعاد أي اختبار.
2. **سبب الفارق التاريخي (`430 → 362 → 363 → 366 → 375`):**
   - موثق في `MADAR_FINAL_VERIFICATION_V4.md`: قبل تصدير مساحة العمل الحالية (خلال مرحلة التحويل السابقة إلى `Online-Only`) حُذفت أو قُلّصت ~68 دالة اختبار تاريخية في مستودع GitHub قبل أخذ اللقطة (مع بقاء نماذج مختصرة مثل `SyncStatusTest.kt`, `F03DataIntegrityTest.kt`, `GroupRepositoryTest.kt`)، مع وجود `0` `@Ignore` و`0` `assume*` و`0` استبعادات في `build.gradle.kts`.

---

## 8. نتائج البناء والفحص الثابت وملف Debug APK

| المهمة / المخرج | الأمر المنفذ | النتيجة الفعلية |
|---|---|---|
| ترجمة Kotlin | `gradle :app:compileDebugKotlin -x verifySupabaseConfig --console=plain` | **`BUILD SUCCESSFUL`** (`0` أخطاء ترجمة) |
| اختبارات الوحدة | `gradle :app:testDebugUnitTest --rerun-tasks -x verifySupabaseConfig --console=plain` | **`BUILD SUCCESSFUL`** (`375 / 375 PASS`, `0` فشل, `0` خطأ, `0` تخطي) |
| حزم Debug APK | `gradle :app:assembleDebug -x verifySupabaseConfig --console=plain` | **`BUILD SUCCESSFUL`** |
| فحص Lint | `gradle :app:lintDebug -x verifySupabaseConfig --console=plain` | **`BUILD SUCCESSFUL`** (`0 Errors`, `0 Fatal`, `121 Warnings` في `app/build/reports/lint-results-debug.xml`) |

### تفاصيل Debug APK المُنتَج بعد آخر تعديل
- **المسار:** `app/build/outputs/apk/debug/app-debug.apk`
- **الحجم:** `52,949,076` بايت (~`50.5 MB`)
- **وقت الإنشاء (التعديل الأخير على النظام):** `2026-12-03 11:40:10` (UTC)
