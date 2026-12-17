# Supabase — Madar Teacher

**Production project:** `oknpfsvmopdsgsfbbdcs` (TeacherHub)

## Canonical source layout

- Active migration source files: `supabase/migrations/` (24 SQL files)
- Legacy/reference SQL only: `supabase/migrations_legacy/` (17 SQL files)
- Recovered historical WhatsApp SQL archive (not executable): `supabase/production_migration_archive/whatsapp/` (12 SQL files)
- Edge Function source: `supabase/functions/`
- Production inventory and drift notes: `supabase/PRODUCTION_DATABASE_DRIFT.md`
- WhatsApp production migration lineage: `supabase/WHATSAPP_PRODUCTION_MIGRATION_HISTORY.md`

## Production safety — read before using the Supabase CLI

The read-only production inventory checked on 12 December 2026 contained **143 registered migrations** through `20261212083018`. A follow-up check on 17 December 2026 found **167 registered migrations**, including `20261217032600_teacher_structured_subjects` (registered production version `20261217033242`). The 24 active SQL files remain a source subset, not a complete historical rebuild chain.

**Never run these commands against the production project as part of routine development or repository cleanup:**

- `supabase db push`
- `supabase db reset`
- `supabase migration repair`

The six SQL files dated 12 December 2026 in the active folder were already applied to production according to the production change record. Their presence under `supabase/migrations/` is for source control, review, and audit only. Do not reapply them.

Do not use `migrations_legacy/` as an active production migration chain. Do not use `production_migration_archive/` as an active migration chain either. A reproducible baseline must first be built and tested in an isolated staging/local environment; no production baseline or migration-history repair is authorized by this documentation.

## Teacher subject storage — 17 December 2026\n\n`20261217032600_teacher_structured_subjects` is applied to TeacherHub. It adds `public.teachers.subjects text[]`, keeps `subject` as the backward-compatible display field, synchronizes the array when older clients update `subject`, and copies the exact Auth `subjects` metadata for new teacher signups. Existing rows are backfilled only from recorded Auth/profile metadata. The read-only post-migration check found 1 of 7 teacher records with a known structured subject and 6 without any reliable saved subject source; those 6 are intentionally left empty and must be completed by the teachers in the profile screen rather than guessed.\n\n## Historical WhatsApp migration recovery

Twelve development SQL sources for WAHA acknowledgement and batch-delivery routines have been restored under `supabase/production_migration_archive/whatsapp/`. Their development timestamps differ from the production migration identifiers. They are preserved as historical source references only; the mapping and known gaps are documented in `supabase/WHATSAPP_PRODUCTION_MIGRATION_HISTORY.md`. Their presence does not prove byte-for-byte identity with the original production migration payloads.

## Future schema changes

1. Develop and test against local or staging Supabase, never by experimenting on production.
2. Put every new active migration source under `supabase/migrations/`.
3. Review tenant isolation, RLS policy composition, SECURITY DEFINER execution grants, triggers, indexes, and existing-data compatibility.
4. Record whether the migration has been applied to each environment.
5. Compare the real production schema and migration inventory with source files before approving a deployment.

## Edge Functions

Function sources and tests live under `supabase/functions/`. A passing local test or Deno check does not prove that the deployed function matches GitHub. Verify deployed-source parity separately before deployment. CI must include every deployed entrypoint, including `waha-webhook`.
