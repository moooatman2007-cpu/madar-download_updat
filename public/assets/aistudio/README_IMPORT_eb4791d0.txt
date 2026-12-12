MADAR / SUPABASE PRODUCTION SOURCE SYNC — 2026-12-12

This archive contains SQL source files for six migrations that were already
applied successfully to production Supabase project oknpfsvmopdsgsfbbdcs.
The production migration history now contains 143 entries through
20261212083018.

FILES
- 20261212081345_harden_payment_ledger_and_student_data_integrity.sql
- 20261212082206_align_monthly_attendance_percentage_with_android.sql
- 20261212082226_optimize_rls_initplans_and_merge_select_policies.sql
- 20261212082345_make_deny_anonymous_policies_restrictive.sql
- 20261212082650_remove_duplicated_teacher_read_policies.sql
- 20261212083018_revoke_client_execution_from_trigger_only_functions.sql

IMPORTANT
- Add these files to the repository under supabase/migrations/ without changing
  their SQL or filenames.
- Do NOT execute these migrations against production again.
- Do NOT run supabase db push, supabase db reset, or migration repair.
- Production has 143 applied migrations. The current repository previously had
  only 17 root-level active migrations. With these six source files it will
  have 23; many older production migration scripts remain absent.
- This archive does not reconstruct the missing historical scripts or a full
  baseline. Do not claim that a clean database can be rebuilt from this repo.
- Before any future database deployment, create and inspect a proper baseline
  dump in a controlled environment, compare schema and migration history, and
  obtain explicit approval. Never point a blind push/reset at production.

These files are supplied for source-control and audit parity only.
