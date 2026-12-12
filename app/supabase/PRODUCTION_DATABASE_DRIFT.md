# Production Database Drift Analysis & Baseline Strategy

## 1. Context & Drift Summary
- **Production DB:** Supabase Project `oknpfsvmopdsgsfbbdcs`
- **Applied Migrations in Prod:** 143 migrations (latest through `20261212083018`).
- **Repository Migrations:** 23 migration files present in `supabase/migrations/`.
- **Drift Nature:** 120 historical migration files exist in production history that are not present in the local Git repository tree.

## 2. Risk Assessment
- Running `supabase db reset` or `supabase db push` against production would cause schema divergence, trigger failures, or constraint violations due to missing foundational history.
- The repository migration folder is a partial audit view rather than an exhaustive genesis record.

## 3. Safe Baseline & Recovery Strategy
1. **Control Plane Isolation:** Keep local Supabase CLI usage unlinked or pointed exclusively to ephemeral local instances (`supabase start`).
2. **Schema Dumps:** For future environment promotions, rely on tested schema dumps (`supabase db dump`) rather than sequential migration replay.
3. **Audit Parity:** New production changes must be accompanied by explicit individual migration source files added to `supabase/migrations/` (as done for the 2026-12-12 hardening batch).
