# MADAR Supabase Production Database & Migrations

## Overview
- **Production Project Reference:** `oknpfsvmopdsgsfbbdcs`
- **Migration History:** The production database contains **143 registered migrations** as of December 12, 2026.
- **Repository State:** The `supabase/migrations` directory contains 23 active migration files (17 original + 6 newly synchronized source files).
- **Important Note:** Many historical migration scripts predating the initial repository setup are absent from this repository. Therefore, **the database cannot be rebuilt from scratch** using only the files in `supabase/migrations`.

## Safety Guidelines & Restrictions
1. **NO Production Reset/Push:** Never run `supabase db push`, `supabase db reset`, or migration repair commands against production (`oknpfsvmopdsgsfbbdcs`).
2. **Source Control Parity:** The files in `supabase/migrations` are maintained for code review, audit, and schema inspection purposes only.
3. **Baseline Requirement:** Any future database schema restructuring requires a verified baseline dump in a staging/development environment before approval.
