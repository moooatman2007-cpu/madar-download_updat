# Production Database Drift and Baseline Strategy\n\n## Follow-up inventory — 17 December 2026\n\nA read-only inventory after the teacher subject work found **167 registered migrations**, with the latest production version `20261217033242` for `20261217032600_teacher_structured_subjects`. The repository now contains 24 active SQL source files; this remains an incomplete rebuild chain, so the existing production safety restrictions still apply.\n\nThe structured-subject migration is applied. It adds `public.teachers.subjects text[]`, preserves `public.teachers.subject`, adds synchronization triggers, and backfills only from recorded teacher/Auth subject metadata. Post-migration counts: 7 teacher rows, 1 with a structured subject, 6 still missing a reliable subject source, and 0 remaining backfill candidates. The six incomplete records are not auto-filled with guessed data; the updated profile screen prompts those teachers to select their subjects.\n

**Supabase project:** `oknpfsvmopdsgsfbbdcs` (TeacherHub)

## Recorded production inventory

The read-only production inventory checked on **12 December 2026** contained **143 registered migration records**, through `20261212083018`.

The canonical source tree contains:
- 23 active SQL files under `supabase/migrations/`;
- 17 legacy/reference SQL files under `supabase/migrations_legacy/`;
- 12 recovered historical WhatsApp SQL files under `supabase/production_migration_archive/whatsapp/`, deliberately outside the CLI migration directory.

The 23 active SQL files are an audit/source subset, not a complete historical rebuild chain. The 12-file WhatsApp archive restores useful development history, but the filenames use development timestamps and are not proven byte-identical to the scripts executed on production. A semantic mapping and outstanding WhatsApp source gaps are recorded in `supabase/WHATSAPP_PRODUCTION_MIGRATION_HISTORY.md`.

## Critical production safeguards

- **Do not run** `supabase db push`, `supabase db reset`, or `supabase migration repair` against production for this reconciliation.
- The six SQL files dated 12 December 2026 were already applied to production according to the production change record. Their move into `supabase/migrations/` is a source-control reconciliation only. **Do not execute them again.**
- Do not use files in `supabase/migrations_legacy/` as a production migration chain.
- Do not use files in `supabase/production_migration_archive/` as active migrations. They are documentary copies only.
- Do not create or mark a baseline as applied on production as part of routine cleanup.

## Safe future workflow

1. Make and validate schema changes in a separate staging project or local Supabase instance.
2. Create one timestamped SQL source file under `supabase/migrations/` for each approved new database change.
3. Review the SQL, RLS effects, SECURITY DEFINER execution grants, triggers, and rollback/recovery implications.
4. Apply a migration to the intended environment only through an explicitly approved deployment process, then record the exact migration identifier and outcome.
5. Before any attempt to make the repository reproducible from scratch, obtain a verified schema baseline in an isolated staging environment and test a complete local rebuild. Do not infer a baseline from the partial production history.

## Edge Function source parity

The live `studentmanager-notification-worker` and `waha-session` sources differed from their GitHub `main` counterparts during this audit. The deployed `waha-webhook/index.ts` matched GitHub `main`. Reconcile and verify Edge Function sources separately; do not treat a migration archive or migration count as evidence of runtime parity.
