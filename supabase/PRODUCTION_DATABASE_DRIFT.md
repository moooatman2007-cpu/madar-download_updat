# Production Database Drift and Baseline Strategy

**Supabase project:** `oknpfsvmopdsgsfbbdcs` (TeacherHub)

## Recorded production inventory

The latest repository audit snapshot dated **12 December 2026** records 143 registered production migrations, through `20261212083018`. The canonical source tree in this repository contains 23 migration files under `supabase/migrations/` after the 12 December source reconciliation.

The 23 checked-in SQL files are an audit/source subset, not a complete historical rebuild chain. Historical production migration sources are missing from the repository, so the production database must not be assumed reproducible from this directory alone.

## Critical production safeguards

- **Do not run** `supabase db push`, `supabase db reset`, or `supabase migration repair` against production.
- The six SQL files dated 12 December 2026 were already applied to production according to the production change record. Their move into `supabase/migrations/` is a source-control reconciliation only. **Do not execute them again.**
- Do not use the legacy files in `supabase/migrations_legacy/` as a production migration chain.
- Do not create or mark a baseline as applied on production as part of routine cleanup.

## Safe future workflow

1. Make and validate schema changes in a separate staging project or local Supabase instance.
2. Create one timestamped SQL source file under `supabase/migrations/` for each approved database change.
3. Review the SQL, RLS effects, SECURITY DEFINER execution grants, triggers, and rollback/recovery implications.
4. Apply a migration to the intended environment only through an explicitly approved deployment process, then record the exact migration identifier and outcome.
5. Before any attempt to make the repository reproducible from scratch, obtain a verified schema baseline in an isolated staging environment and test a complete local rebuild. Do not infer a baseline from the partial production history.

## Outstanding parity checks

The Git repository review does not independently query the live database. Before the next database deployment, compare the current production migration history, schema, policies, and function definitions with the checked-in sources. Edge Function source parity is also a separate outstanding check; do not deploy a function solely because its local file exists.
