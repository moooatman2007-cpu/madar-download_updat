# تقرير إصلاح تنبيه «عمليات متوقفة عن المزامنة» (Outbox Sync Alert Fix Report)

## 1. ملاحظة حول حالة Git
- مساحة العمل الحالية (`/app/applet`) لا تحتوي على مجلد `.git`، لذلك لم يتوفر سجل Git أو `git status` محليًا. لم يتم تنفيذ أي Commit أو Push أو Merge أو بناء APK/AAB أو أي تعديل على Supabase Production أو Room Schema.

## 2. السبب الجذري للمشكلة (Root Cause)
1. **تسريب عمليات حسابات أخرى عبر استعلامات غير مقيدة بالمدرس:**
   - كانت دوال `OutboxDao.observePendingCount()` و`OutboxDao.observeFailedCount()` تحسب إجمالي العمليات على مستوى الجهاز كله دون شرط `WHERE teacherId = :teacherId`.
   - كان كل من `HomeViewModel` و`DefaultSyncManager` يشتركان في هذه العدادات العامة، مما قد يعرض تنبيهًا أحمر «عمليات متوقفة عن المزامنة» لمدرس بسبب عمليات فاشلة تخص مدرسًا آخر على نفس الجهاز.
2. **غياب إعادة المحاولة الآمنة لعملية واحدة:**
   - لم تكن هناك دالة DAO لإعادة جدولة عملية `FAILED` محددة (خاصة بعد بلوغ `MAX_RETRIES = 10`) مع الاحتفاظ بمعرّفها الأصلي وبياناتها وتقييدها بالمدرس الحالي.
3. **غياب واجهة «تفاصيل المزامنة» وتصنيف الأخطاء الآمن:**
   - كان الضغط على التنبيه الأحمر يعيد المزامنة بشكل عام فقط دون توضيح نوع العملية أو حالتها أو سبب الفشل الآمن بالعربية أو منع إعادة الإرسال غير المجدية عند أخطاء الصلاحيات/التحقق.

## 3. الملفات المعدّلة والمضافة

### ملفات الإنتاج
- `app/src/main/java/com/example/data/local/dao/OutboxDao.kt`
  - تقييد `observePendingCount(teacherId: String)` و`observeFailedCount(teacherId: String)` بالمدرس الحالي.
  - إضافة `observeUnsyncedOperationsForTeacher(teacherId: String)` و`observeFailedOperationsForTeacher(teacherId: String)`.
  - إضافة `retryFailedOperationForTeacher(id: String, teacherId: String): Int` لتحويل العملية المحددة من `FAILED` إلى `PENDING` وتصفير `retryCount` فقط مع الحفاظ الكامل على `id` و`entityId` و`payload` و`createdAt` وعدم وسمها أبدًا كـ `SYNCED`.
- `app/src/main/java/com/example/data/sync/OutboxSyncDetails.kt` *(جديد)*
  - تصنيف الأخطاء (`OutboxSyncErrorClassifier`) إلى: `PERMISSION`, `VALIDATION`, `NETWORK`, `CONFLICT`, `MAX_RETRIES`, `UNKNOWN` برسائل عربية آمنة دون تسريب `payload` أو SQL أو بيانات طالب أو مبالغ مالية.
  - منع إعادة المحاولة اليدوية (`isManualRetryBlocked = true`) لأخطاء الصلاحيات والتحقق من البيانات.
  - تحويل `OutboxEntity` إلى نموذج عرض آمن `OutboxOperationUiItem`.
- `app/src/main/java/com/example/data/sync/SyncManager.kt`
  - ربط `DefaultSyncManager` بـ `teacherIdFlow` عبر `flatMapLatest` لتبديل العدادات فورًا عند تغيير الحساب أو تسجيل الخروج.
- `app/src/main/java/com/example/data/sync/OutboxSyncWorker.kt`
  - مشاركة `MAX_RETRIES = OutboxSyncErrorClassifier.DEFAULT_MAX_RETRIES` وإعادة استخدام `OutboxSyncErrorClassifier` في `isNonRetryableError`.
  - إضافة `sanitizeErrorMessage` لتنظيف نصوص الأخطاء قبل حفظها في `lastError` أو طباعتها في السجلات (إخفاء كائنات JSON، البريد الإلكتروني، الأرقام الطويلة، والمبالغ العشرية).
- `app/src/main/java/com/example/ui/home/HomeViewModel.kt`
  - إضافة `outboxOperations` و`syncActionMessage` إلى `HomeUiState`.
  - ربط تدفق عدادات وقائمة Outbox بحساب المدرس النشط عبر `flatMapLatest`، وتصفير الحالة المؤقتة عند تبديل الحساب أو تسجيل الخروج فقط (دون مسح نتائج `loadData()` عند التحميل الأول).
  - إضافة `retryOutboxOperation(operationId: String)` و`clearSyncActionMessage()` للتحقق من ملكية العملية وحالتها ومنع إعادة المحاولة المحظورة.
- `app/src/main/java/com/example/ui/home/SyncDetailsSheet.kt` *(جديد)*
  - نافذة سفلية Material 3 بعنوان «تفاصيل المزامنة» تعرض لكل عملية: النوع والعملية بالعربية، الحالة، وقت الإنشاء، عدد المحاولات، رسالة الخطأ الآمنة بالعربية، وزر إعادة محاولة للعملية نفسها فقط (أو تنبيه إيقاف عند أخطاء الصلاحيات/البيانات).
- `app/src/main/java/com/example/ui/home/HomeSystemAlerts.kt`
  - جعل البطاقة قابلة للضغط لفتح «تفاصيل المزامنة» عبر `onOpenDetails` وعرض زر «التفاصيل» عندما تكون المشكلة مرتبطة فقط بعمليات Outbox المتوقفة.
- `app/src/main/java/com/example/ui/home/HomeScreen.kt`
  - فتح `SyncDetailsSheet` عند الضغط على التنبيه الأحمر أو مهمة `RetrySyncAndAlerts` أو شريط الاتصال عند وجود عمليات متوقفة.

### الاختبارات
- `app/src/test/java/com/example/OutboxSyncWorkerTest.kt`
  - تحديث استدعاء `observePendingCount("teacher_A")`.
- `app/src/test/java/com/example/OutboxSyncAlertFixTest.kt` *(جديد — 8 اختبارات)*:
  1. `failedOpForTeacherBDoesNotShowAlertForTeacherA`
  2. `failedOpForTeacherAShowsRightAlertAndDetails`
  3. `manualRetryAfterMaxRetriesResetsCounterPreservesIdentityAndSyncsToClearAlert`
  4. `operationFailingAgainUpdatesWithNewSanitizedError`
  5. `pendingAndSyncingAreNotCountedAsFailed`
  6. `retryingPaymentAndAttendanceDoesNotDuplicateOperationsOrRecords`
  7. `accountSwitchingIsolatesSyncManagerAndInterruptedSyncRecovery`
  8. `permissionAndValidationErrorsBlockManualRetryWithSafeArabicMessage`

## 4. نتائج التحقق الفعلية
- **تجميع وبناء الاختبارات (`./gradlew :app:testDebugUnitTest --console=plain`):** `BUILD SUCCESSFUL` (تم تنفيذ `clean` قبل الإصلاح الأخير ثم تشغيل الاختبارات المستهدفة والمجموعة كاملة بعد إصلاح `HomeViewModel`).
  - إجمالي الحزم: **115**
  - إجمالي الاختبارات: **805**
  - الناجحة: **805**
  - الفاشلة / الأخطاء / المتخطاة: **0 / 0 / 0**
  - نتائج الحزم المرتبطة:
    - `OutboxSyncAlertFixTest`: 8/8
    - `OutboxSyncWorkerTest`: 10/10
    - `SafeLogoutOutboxProtectionTest`: 4/4
    - `HomeDailyCommandCenterTest`: 6/6
    - `CountOptimizationAuditTest`: 4/4
    - `AttendanceNoGroupAndOutboxTest`: 3/3
    - `RepositoryOutboxIntegrationTest`: 3/3
- **فحص Lint (`./gradlew :app:lintDebug --console=plain`):** `BUILD SUCCESSFUL`
  - الأخطاء (`Error`): **0**
  - التحذيرات (`Warning`): **140** (0 ملاحظات داخل أي ملف تم تعديله أو إضافته).

## 5. ما يحتاج تحققًا على جهاز حقيقي
- تجربة فتح نافذة «تفاصيل المزامنة» فعليًا على شاشة صغيرة ومع خط كبير في وضع RTL.
- محاكاة انقطاع الإنترنت ثم عودته مع تشغيل `WorkManager` في الخلفية للتأكد من عمل إعادة الجدولة اليدوية للعملية المتوقفة وتصفية التنبيه تلقائيًا بعد نجاح الرفع إلى Supabase.
- اختبار تسجيل الخروج وتبديل الحساب على جهاز يحتوي على عمليات `FAILED` و`PENDING` و`SYNCING` لحسابين مختلفين.
- التحقق من عدم وجود أي مشاكل مع أخطاء RLS أو قيود قاعدة البيانات الفعلية عند تجربة عملية مرفوضة من الخادم.
