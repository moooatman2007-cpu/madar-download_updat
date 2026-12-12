# Supabase — Madar Teacher

**Production project:** `oknpfsvmopdsgsfbbdcs` (TeacherHub)

## Canonical source layout

- Active migration source files: `supabase/migrations/`
- Legacy/reference SQL only: `supabase/migrations_legacy/`
- Edge Function source: `supabase/functions/`
- Production inventory and drift notes: `supabase/PRODUCTION_DATABASE_DRIFT.md`

As of the 12 December 2026 source reconciliation, `supabase/migrations/` contains 23 SQL files: the existing 17 source files plus six migration sources synchronized from the former `app/supabase/migrations/` directory.

## Production safety — read before using the Supabase CLI

The latest repository audit snapshot records 143 registered production migrations through `20261212083018`. The checked-in migration directory is **not** a complete historical rebuild chain.

**Never run these commands against the production project as part of routine development or repository cleanup:**

- `supabase db push`
- `supabase db reset`
- `supabase migration repair`

The six migration files dated 12 December 2026 were already applied to production according to the production change record. Their presence under `supabase/migrations/` is for source control, review, and audit only. Do not reapply them.

Do not use `migrations_legacy/` as an active production migration chain. A reproducible baseline must first be built and tested in an isolated staging/local environment; no production baseline or migration-history repair is authorized by this documentation.

## Future schema changes

1. Develop and test against local or staging Supabase, never by experimenting on production.
2. Put every new active migration source under `supabase/migrations/`.
3. Review tenant isolation, RLS policy composition, SECURITY DEFINER execution grants, triggers, indexes, and existing-data compatibility.
4. Record whether the migration has been applied to each environment.
5. Compare the real production schema and migration inventory with source files before approving a deployment.

## Edge Functions

Function sources and tests live under `supabase/functions/`. A passing local test or Deno check does not prove the deployed function matches GitHub. Verify deployed-source parity separately before deploying any function. CI must include every deployed entrypoint, including `waha-webhook`.
