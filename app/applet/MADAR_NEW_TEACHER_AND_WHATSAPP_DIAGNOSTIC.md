# MADAR — NEW TEACHER ACCOUNT & WHATSAPP PAIRING DIAGNOSTIC REPORT

## 1. Executive Summary
This report provides a rigorous root-cause analysis for the two critical issues experienced by newly registered teachers in MADAR Android:
1. **WhatsApp Pairing Failure (`Teacher not eligible` / rejection during pairing code request)**.
2. **Empty Classes / Groups List for New Accounts**.

---

## 2. Issue 1: WhatsApp Pairing (`Teacher not eligible`)

### A. Root Cause
- **Account Status Guard (`pending` vs `active`):** New teacher registrations in Supabase default to `account_status = 'pending'` (or awaiting manual/admin activation). 
- **RLS & Server-Side Gates:** Supabase migration policies (e.g., `20261019044122_production_hardening_v1.sql` and `20261023000001_harden_teacher_approval_rls.sql`) strictly restrict operations using the `public.is_active_teacher()` security function. 
- **Edge Function & WAHA Interaction:** When `MoreViewModel.requestPairingCode()` invokes the `waha-session` Edge Function (`REQUEST_PAIRING_CODE`), the backend validates the requesting user's teacher profile and session status. If the account status is `pending` or suspended, or if the teacher lacks active subscription/eligibility flags in the database, the backend or WAHA rejects the request with an eligibility error (`Teacher not eligible` or equivalent HTTP rejection).

### B. Responsible Components, Files, and Lines
- **Client Android ViewModel:** `/app/src/main/java/com/example/ui/more/MoreViewModel.kt` (lines 882–968: `requestPairingCode()`).
- **Supabase Edge Function:** `/supabase/functions/waha-session/index.ts` (handling `REQUEST_PAIRING_CODE`, JWT validation, and teacher DB lookups).
- **Database Security Policies & Functions:** 
  - `public.is_active_teacher()` in Supabase migrations.
  - Table `public.teacher_whatsapp_sessions` RLS policies.

### C. Execution Flow & Failure Point
1. Teacher enters phone number in Settings (`MoreScreen` -> `MoreViewModel.requestPairingCode()`).
2. App formats phone number via `PhoneUtil.formatForWhatsApp()` (Egyptian E.164 without `+`).
3. App sends POST request to `waha-session` Edge Function with Supabase JWT Bearer token.
4. Edge Function extracts user ID (`user.id`), queries the `teachers` table, and checks `is_active_teacher()` or approval/eligibility state.
5. **Failure Point:** Because the new teacher account is in `pending` status, `is_active_teacher()` returns `false`, causing the Edge Function to reject the request (`Teacher not eligible`).

### D. Diagnosis: Android vs Supabase vs WAHA
- **Origin:** Supabase Backend (Database RLS / Edge Function authorization logic enforcing `is_active_teacher()`).
- **Android Role:** Properly forwards the JWT token and handles/displays the error message returned by the server.
- **WAHA Role:** Executes session creation / pairing code generation once authorized by the Edge Function; rejected upstream before reaching WAHA if ineligible.

---

## 3. Issue 2: Empty Classes / Groups for New Accounts

### A. Root Cause
- **Row Level Security (RLS) Block:** In MADAR, classes (`groups`) are strictly tenant-scoped per teacher (`teacher_id = auth.uid() AND public.is_active_teacher()`).
- **Pending Account Restriction:** Newly created accounts have `account_status = 'pending'`. The helper function `public.is_active_teacher()` returns `false` for pending accounts.
- **Query Result:** When `SupabaseGroupRepository` queries the `groups` table for a new account, RLS policies filter out all rows, returning an empty list (`[]`). Furthermore, no default/seed classes are automatically provisioned for unapproved/pending accounts.

### B. Responsible Components, Files, and Lines
- **Repository:** `/app/src/main/java/com/example/data/repository/SupabaseGroupRepository.kt`
- **ViewModel:** `/app/src/main/java/com/example/ui/groups/GroupsViewModel.kt`
- **Database Tables & RLS:** `public.groups` table policies defined in Supabase migrations (`20261019044122_production_hardening_v1.sql` and `20261023000001_harden_teacher_approval_rls.sql`).

### C. Relationship Between the Two Issues
- **Shared Root Cause:** Both issues share the exact same foundational cause: **Teacher Account Approval Status (`pending` vs `active`)** and the database security function `public.is_active_teacher()`.
- **Impact:** 
  - Until a teacher account transitions from `pending` to `active` (via admin approval or seeding policy), RLS blocks reading/writing `groups`, resulting in an empty classes screen.
  - Similarly, WhatsApp pairing (`waha-session`) checks teacher status/eligibility, blocking pairing for pending accounts.

---

## 4. Remediation Plan & Recommendations

### A. Android Changes (Client-Side)
1. **User Feedback & Status Awareness:** Enhance UI state handling in `MoreViewModel` and `GroupsViewModel` to explicitly display an informative banner when an account is pending approval (e.g., "حساب قيد المراجعة / في انتظار اعتماد الإدارة") rather than showing confusing empty states or unhandled server rejection messages.
2. **Offline-First Resilience:** Ensure local Room cache gracefully handles unapproved/pending states without triggering crashes or infinite loading loops.

### B. Supabase / Backend Changes (Server-Side)
1. **Approval Workflow / Onboarding:** Define clear business logic for new teacher onboarding:
   - Either automatically set new accounts to `active` for self-hosted/open deployments, OR provide an admin approval mechanism.
   - If default classes should be available to pending teachers for evaluation, adjust RLS policies on `groups` or implement a sign-up trigger (`handle_new_teacher`) that provisions default categories/stages/groups upon registration.
2. **Edge Function Eligibility Messaging:** Clarify error codes and Arabic messages in `waha-session` Edge Function when rejecting non-active teachers.

---

## 5. Required Verification & Testing
1. **Unit & Integration Tests:** Add Robolectric tests verifying that pending teacher accounts display appropriate status messages and handle group/pairing restrictions gracefully.
2. **RLS & Security Auditing:** Verify that security policies correctly protect production data while allowing legitimate onboarding flows.
