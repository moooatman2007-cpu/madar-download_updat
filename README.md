<div align="center">

# MIDAR — مدار

**Teacher app for running Quran-recitation circles: students, attendance, grades, reports, payments and WhatsApp notifications — offline-first.**

[![Android CI](https://github.com/moooatman2007-cpu/madar-download_updat/actions/workflows/android-ci.yml/badge.svg)](https://github.com/moooatman2007-cpu/madar-download_updat/actions/workflows/android-ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2024%2B-3DDC84?logo=android&logoColor=white)
![Supabase](https://img.shields.io/badge/Backend-Supabase-3ECF8E?logo=supabase&logoColor=white)

[**⬇️ Download the latest APK**](https://github.com/moooatman2007-cpu/madar-download_updat/releases/download/madar-teacher-build-2026-12-09/Madar-Teacher.apk) ·
[All releases](https://github.com/moooatman2007-cpu/madar-download_updat/releases)

</div>

---

**بالعربي:** مدار تطبيق أندرويد للمعلم بيساعده يدير حلقاته وطلابه: تسجيل الحضور بسرعة بالباركود، الدرجات والواجبات والاختبارات، التقارير الشهرية، مدفوعات الحصص، وإشعارات واتساب لأولياء الأمور. التطبيق شغال حتى من غير إنترنت وبيزامن البيانات بعدين.

## Features

- **Students & groups** — add and edit students and organise them into groups and grade levels.
- **Fast attendance** — scan student barcodes with the camera (CameraX + ML Kit) and mark attendance in seconds; generate, print or export student barcodes as PDF.
- **Learning tracking** — recitations (with an approval flow), homework, exams and grades.
- **Reports** — monthly and grade-level reports.
- **Payments & subscriptions** — lesson payments and subscription plans, with receipt and payment-review Edge Functions.
- **Notifications** — Firebase Cloud Messaging push, plus WhatsApp messages to parents through a [WAHA](https://waha.devlike.pro/) session managed by Edge Functions.
- **Offline-first** — local Room database with background sync (WorkManager); the app starts and works without a connection.
- **Secure by design** — Supabase Auth, Row Level Security policies with dedicated hardening migrations, and a build-time check that refuses a `service_role` key in the client.

## Tech stack

| Layer | Tools |
|---|---|
| App | Kotlin, Jetpack Compose, Material 3, Navigation Compose, Coroutines, kotlinx.serialization |
| Local data | Room, DataStore, WorkManager |
| Camera / scanning | CameraX, ML Kit Barcode Scanning, ZXing |
| Backend | Supabase (Auth, PostgREST, Storage), Postgres migrations with RLS |
| Serverless | Supabase Edge Functions (Deno / TypeScript) |
| Messaging | Firebase Cloud Messaging, WAHA (WhatsApp HTTP API) |
| CI | GitHub Actions — unit tests, lint, Edge Function tests, Deno type-check, debug APK build |

## Project structure

```
app/                      Android application (Kotlin / Compose)
  src/main/java/…/ui        screens and view models
  src/main/java/…/data      repositories, Room, Supabase client, auth
  src/main/java/…/core      models and configuration
  src/test, src/androidTest unit and instrumented tests
supabase/
  functions/                Edge Functions (WhatsApp session/webhook, notifications, subscriptions)
  migrations/               SQL migrations (schema, RLS, hardening)
docs/
  reports/                  engineering reports, audits and fix write-ups
  guides/                   upload and release guides (Arabic)
.github/workflows/          CI and release workflows
```

## Getting started

**Requirements:** Android Studio (recent), JDK 21, Node.js 24 and Deno for the Edge Function tests, and a Supabase project.

```bash
git clone https://github.com/moooatman2007-cpu/madar-download_updat.git
cd madar-download_updat
cp .env.example .env     # then fill in the three values below
```

```properties
SUPABASE_URL=
SUPABASE_PUBLISHABLE_KEY=
SUPABASE_EDGE_FUNCTION_URL=
```

> Only the **publishable** key belongs in the app. Never put `SUPABASE_SERVICE_ROLE_KEY`, `WAHA_API_KEY` or `WAHA_WEBHOOK_SECRET` in the client — they live in the Edge Functions' environment.

Open the project in Android Studio and run on a device or emulator, or from the terminal:

```bash
./gradlew assembleDebug                       # build a debug APK
./gradlew testDebugUnitTest lintDebug         # unit tests + lint
./gradlew verifySupabaseConfig -PrequireSupabaseConfig=true   # validate the configuration
```

## Documentation

Engineering notes are kept in [`docs/`](docs):

- [`docs/reports/`](docs/reports) — verification reports, CI fixes, offline-startup fix, security validation.
- [`docs/guides/`](docs/guides) — how to upload the project and publish a release (Arabic).

## Releases

A new APK is published from GitHub Actions when a commit message on `main` contains `[publish-apk]`. For the website download button use the direct asset URL of a published release, not a temporary Actions artifact link.

## Related

- **[admin-moder-](https://github.com/moooatman2007-cpu/admin-moder-)** — MIDAR Admin, the control app for managing teachers, roles, audit logs and broadcast notifications.
