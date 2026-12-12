# WhatsApp production-migration source archive

**This folder is archival evidence, not an executable Supabase migration directory.**

Do not move these files into `supabase/migrations/`, do not pass them to `supabase migration up`, and do not run them against production. Their timestamps are the identifiers used by an earlier development branch and do not match the production migration versions recorded by Supabase.

## Provenance and limits

The twelve SQL files were recovered byte-for-byte from branch `fix/notification-delivery-accounting`, commit `c241d1824643a4b0b4d937b24db67b9ce0fccd5f`. They provide historical source for the WAHA acknowledgement/batch-delivery routines. They have **not** been proven byte-identical to the SQL payloads that were executed on production. The mapping in `supabase/WHATSAPP_PRODUCTION_MIGRATION_HISTORY.md` is a semantic/name correlation against the read-only production migration inventory.

Where the production identifier and archived source filename differ, the archived filename is deliberately preserved. Do not rename the archive files to production timestamps: doing so could incorrectly imply exact provenance.

## What is authoritative

- Production migration versions and names: Supabase `list_migrations` inventory.
- Current desired function implementation: `supabase/functions/` on the repository's canonical `main` branch.
- Archived SQL files: development source references only, useful for review and lineage reconstruction.

The production database was not modified while creating this archive.
