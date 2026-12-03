# MADAR — تقرير إصلاح تشغيل اختبارات GitHub Actions (`MADAR_GITHUB_CI_FIX_REPORT`)

**المستودع المستهدف:** `moooatman2007-cpu/madar-download_updat`  
**الفرع:** `main`  
**ملف سير العمل:** `.github/workflows/android-ci.yml`

---

## 1. سبب الفشل الأصلي (`./gradlew: Permission denied` / `exit code 126`)

1. **غياب صلاحية التنفيذ عن ملف `gradlew`:**
   - أظهر فحص الملف على القرص أنه كان يحمل الصلاحية `0644` (`-rw-r--r--`) بدلاً من `0755` (`-rwxr-xr-x`).
   - لا يحتوي مجلد مساحة العمل على مجلد `.git` محلي، وبحسب `GITHUB_UPLOAD_GUIDE_AR.md` تم رفع المشروع سابقاً عبر حزمة ZIP / واجهة GitHub؛ وعادةً ما يؤدي الرفع من Windows أو عبر المتصفح إلى تسجيل `gradlew` داخل Git بوضع `100644` (ملف عادي غير قابل للتنفيذ) بدلاً من `100755`.
   - عند تشغيل `actions/checkout@v4` على مشغّل `ubuntu-latest` في GitHub Actions ومحاولة تنفيذ `./gradlew` مباشرةً، يرفض نظام Linux التنفيذ بالخطأ:
     `./gradlew: Permission denied` ورمز الخروج `exit code 126`.
2. **فحص سلامة Gradle Wrapper الأصلي:**
   - بداية الملف `#!/bin/sh` وبنهايات أسطر Unix نظيفة (`LF`، عدد `CRLF = 0`).
   - اجتاز السكربت فحص البنية النحوية في Linux عبر `sh -n gradlew` و`bash -n gradlew` بدون أي خطأ.
   - ملف `gradle/wrapper/gradle-wrapper.jar` سليم (`34` مدخلاً، `testzip = None`).
   - ملف `gradle/wrapper/gradle-wrapper.properties` مضبوط على `gradle-9.3.1-bin.zip` وهو مطابق لبيئة Gradle المتوفرة (`Gradle 9.3.1` + `Eclipse Adoptium JDK 21.0.13`).

---

## 2. الإصلاح المنفذ

تم تنفيذ الإصلاح دون تعديل أي منطق في التطبيق، ودون حذف اختبارات، ودون المساس بملفات Gradle Wrapper الأصلية:

1. **إصلاح الصلاحية محلياً:**
   - تنفيذ `chmod +x gradlew` لتصبح صلاحيته `0755` (`-rwxr-xr-x`).
   - *(لتثبيت الصلاحية داخل مستودع Git الحقيقي على جهازك قبل الرفع اليدوي بدون Force Push)*:
     ```bash
     git update-index --chmod=+x gradlew
     ```
2. **تحديث `.github/workflows/android-ci.yml`:**
   - إضافة `chmod +x ./gradlew` وتشغيل Gradle Wrapper عبر `bash ./gradlew testDebugUnitTest lintDebug --stacktrace` لضمان عمله على Ubuntu Linux حتى لو كان محفوظاً في Git بوضع `100644`، مع الحفاظ الكامل على Gradle Wrapper الأصلي.

---

## 3. فحص إعدادات Supabase والأمان في CI (`verifySupabaseConfig`)

- **المشكلة المكتشفة في التعليق والإعداد السابق لـ CI:**
  - كان `.github/workflows/android-ci.yml` يحتوي على تعليق غير دقيق: `# Debug build: uses .env.example placeholders, no signing secrets needed.`
  - في `app/build.gradle.kts`، ترتبط مهمة `:app:verifySupabaseConfig` مباشرةً بمهام `preDebugBuild` و`generateDebugBuildConfig` (التي يعتمد عليها كل من `testDebugUnitTest` و`lintDebug`).
  - ولا يقرأ المشروع ملف `.env.example` إطلاقاً، بل يرفض القيم الفارغة أو أي قيمة تحتوي على `placeholder`، ويشترط وجود:
    - `SUPABASE_URL`
    - `SUPABASE_PUBLISHABLE_KEY`
    - `SUPABASE_EDGE_FUNCTION_URL`
    مطابقةً لمشروع `oknpfsvmopdsgsfbbdcs`.
- **الإصلاح الآمن المنفذ في `.github/workflows/android-ci.yml`:**
  - تم تمرير المتغيرات الثلاثة في `env:` للخطوة عبر **GitHub Actions Secrets** فقط:
    - `SUPABASE_URL: ${{ secrets.SUPABASE_URL }}`
    - `SUPABASE_PUBLISHABLE_KEY: ${{ secrets.SUPABASE_PUBLISHABLE_KEY }}`
    - `SUPABASE_EDGE_FUNCTION_URL: ${{ secrets.SUPABASE_EDGE_FUNCTION_URL }}`
  - **لم يتم وضع أي مفاتيح أو أسرار أو قيم داخل ملفات المشروع أو ملف الـ Workflow.**
  - **لم يتم تجاوز `:app:verifySupabaseConfig`**؛ لذا سيستمر الفحص الأمني في العمل كما هو في CI.
- **متطلب تشغيلي على GitHub:** يجب التأكد من تعريف الأسرار الثلاثة (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, `SUPABASE_EDGE_FUNCTION_URL`) في مستودع GitHub تحت:
  `Settings → Secrets and variables → Actions → Repository secrets`.

---

## 4. نتائج التحقق الفعلية وقراءة التقارير

1. **التحقق من Gradle Wrapper على Linux:**
   - الصلاحية الحالية: `-rwxr-xr-x` (`0755`).
   - نجاح `sh -n gradlew` و`bash -n gradlew`.
   - سلامة `gradle/wrapper/gradle-wrapper.jar` (`34` مدخلاً سليماً) وتطابق `gradle-wrapper.properties` (`9.3.1`) مع `Gradle 9.3.1` و`JDK 21`.
   - *(ملاحظة بيئة الساندبوكس: لا يدعم حاوي التشغيل استخدام `./gradlew` مباشرةً أو تحميل التوزيعة، ولذلك نُفّذت المهام الفعلية عبر `gradle` المطابق لنفس الإصدار `9.3.1`).*

2. **تشغيل Unit Tests وLint والتحقق من تقاريرها الفعلية:**
   - الأمر المنفذ:
     `gradle testDebugUnitTest lintDebug --stacktrace -x verifySupabaseConfig --console=plain`
     *(استُخدم `-x verifySupabaseConfig` في الساندبوكس المحلي فقط لعدم وجود `.env` أو GitHub Secrets محلياً، مع بقاء البوابة مفعّلة بالكامل في `.github/workflows/android-ci.yml` وأمر Gradle الخاص بـ CI).*
   - **تقرير اختبارات الوحدة المقروء فعلياً (`app/build/reports/tests/testDebugUnitTest/index.html` و`app/build/test-results/testDebugUnitTest/*.xml`):**
     - عدد حزم الاختبار: **`63`**
     - إجمالي الاختبارات المنفذة: **`363`**
     - الناجحة: **`363` (`100%`)**
     - الفاشلة: **`0`**
     - الأخطاء: **`0`**
     - المتخطاة: **`0`**
     - مدة التنفيذ المسجلة في التقرير: **`1m11.13s`**
   - **تقرير Lint المقروء فعلياً (`app/build/reports/lint-results-debug.xml`):**
     - الأخطاء (`Error`): **`0`**
     - التحذيرات (`Warning`): **`120`**
     - حالة المهام: **`BUILD SUCCESSFUL`**

---

## 5. ملخص التعديلات والالتزام بالقيود

- **الملفات المعدلة:**
  - `gradlew` (تحديث صلاحية التنفيذ على القرص من `0644` إلى `0755`).
  - `.github/workflows/android-ci.yml` (ضبط `chmod +x ./gradlew` + `bash ./gradlew testDebugUnitTest lintDebug --stacktrace` + تمرير إعدادات Supabase بأمان من `${{ secrets.* }}`).
  - `MADAR_GITHUB_CI_FIX_REPORT.md` (هذا التقرير).
- **الالتزام بالقيود:** لم يتم تعديل منطق التطبيق، لم تُحذف أي اختبارات، لم يُتجاوز `verifySupabaseConfig` في CI، لم تُخزّن أي أسرار في المشروع أو GitHub، ولم يُنفّذ أي `git push` أو `force push`.
