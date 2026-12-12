MADAR / SUPABASE SOURCE RECONCILIATION — 2026-12-12

This folder contains AI Studio import/export copies of six SQL source files that
were reconciled into the canonical repository location:

  supabase/migrations/

The canonical files are:
- 20261212081345_harden_payment_ledger_and_student_data_integrity.sql
- 20261212082206_align_monthly_attendance_percentage_with_android.sql
- 20261212082226_optimize_rls_initplans_and_merge_select_policies.sql
- 20261212082345_make_deny_anonymous_policies_restrictive.sql
- 20261212082650_remove_duplicated_teacher_read_policies.sql
- 20261212083018_revoke_client_execution_from_trigger_only_functions.sql

PRODUCTION SAFETY
The 12 December 2026 changes are recorded as already applied to production.
The copies in this folder are not active migrations. Do not reapply them.
Do not run supabase db push, supabase db reset, or supabase migration repair
against production. The full safety and drift notes are in:
  supabase/README.md
  supabase/PRODUCTION_DATABASE_DRIFT.md

For all future migration source changes, edit the canonical files under
supabase/migrations/ and keep this folder as a historical AI Studio transfer
snapshot only.
