# Reconstructed current-state SQL snapshots — not historical migrations

The files in this folder were generated from read-only introspection of the live production database on 12 December 2026.

They are **not the original SQL migration payloads** associated with the historical migration versions in their filenames. Supabase migration history exposes the registered version and name, but the historical SQL body was not found in GitHub branches or commits.

Use these files only as current-state documentation for source recovery and review. Do not move them to `supabase/migrations/`, do not run them against production, and do not treat them as a reproducible migration chain.

The original sources remain missing for:
- `20261126201409_manual_whatsapp_notifications_only_production_ready`
- `20261126203302_fix_manual_notification_request_claim`
- `20261208180740_waha_trigger_function_privileges`

The snapshots intentionally include only the relevant current columns, function bodies, and ACL statements recovered during this audit. They do not assert complete reconstruction of every original statement, policy, helper, or intermediate state.
