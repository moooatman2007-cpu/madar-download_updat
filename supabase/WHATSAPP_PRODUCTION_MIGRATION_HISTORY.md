# WhatsApp migration history and source-parity audit

**Supabase project:** `oknpfsvmopdsgsfbbdcs` (TeacherHub)  
**Inventory checked:** 12 December 2026; 143 production migration records.

## Safety rule

This is a source-recovery and documentation exercise only. No SQL from this folder was applied to production, and no production migration history was repaired or rewritten. Files under `supabase/production_migration_archive/whatsapp/` are excluded from the active CLI path `supabase/migrations/`. Never copy them into that path or use them in a deployment command without a separately reviewed migration plan.

## Recovered WAHA acknowledgement lineage

The following production records exist in the Supabase migration inventory. The matching historical development source was recovered from `fix/notification-delivery-accounting` at commit `c241d1824643a4b0b4d937b24db67b9ce0fccd5f` and placed in the non-active archive.

| Production migration (registered version/name) | Recovered development source file | Relationship / limitation |
|---|---|---|
| `20261206191823_notification_delivery_ack_and_batch_status` | `20261206211000_notification_delivery_ack_and_batch_status.sql` | Matching name; source timestamp differs. |
| `20261206192613_atomic_manual_notification_batch` | `20261206211500_atomic_manual_notification_batch.sql` | Matching name; source timestamp differs. |
| `20261206193358_treat_waha_ack_error_as_failed` | `20261206214500_treat_waha_ack_error_as_failed.sql` | Matching name; source timestamp differs. |
| `20261206193631_retry_explicit_waha_ack_errors` | `20261206215500_retry_explicit_waha_ack_errors.sql` | Matching name; source timestamp differs. |
| `20261206194308_prioritize_waha_ack_errors` | `20261206220000_prioritize_waha_ack_errors.sql` | Matching name; source timestamp differs. |
| `20261206194519_require_manual_authorization_in_batch_status` | `20261206220500_require_manual_authorization_in_batch_status.sql` | Matching name; source timestamp differs. |
| `20261206194556_ack_error_precedes_sent_status` | `20261206221000_ack_error_precedes_sent_status.sql` | Matching name; source timestamp differs. |
| `20261206194726_sync_ack_name_with_numeric_ack` | `20261206221500_sync_ack_name_with_numeric_ack.sql` | Matching name; source timestamp differs. |
| `20261206194959_claim_waha_ack_reconciliation_candidates` | `20261206222000_claim_waha_ack_reconciliation_candidates.sql` | Matching name; source timestamp differs. |
| `20261206195439_auto_retry_confirmed_waha_ack_errors` | `20261206223000_auto_retry_confirmed_waha_ack_errors.sql` | Matching name; source timestamp differs. |
| `20261206195617_fix_ack_error_retry_scope` | `20261206223500_fix_ack_error_retry_scope.sql` | Matching name; source timestamp differs. |
| `20261206200222_prefer_prior_device_delivery_ack` | `20261206224000_prefer_prior_device_delivery_ack.sql` | Matching name; source timestamp differs. |
| `20261206200352_notification_delivery_exact_batch_status` | `supabase/migrations/20261206200500_notification_delivery_exact_batch_status.sql` | Matching name in the active source tree; filename timestamp differs from production. |

**Important:** these correlations recover useful SQL history, not proof that the bytes match the exact scripts run against production. The Supabase migration inventory proves which version/name pairs are registered; it does not return the historical SQL source or a source-file checksum.

## WhatsApp-related production history still missing from Git source

The following registered production migrations did not have a trustworthy, exact source file recovered in this audit:

- `20261126201409_manual_whatsapp_notifications_only_production_ready`
- `20261126203302_fix_manual_notification_request_claim`
- `20261208180740_waha_trigger_function_privileges`

Other notification-related production records were found in the inventory, but their SQL bodies were not reconstructed from live schema snapshots. They remain source-history gaps unless their original migration artifacts are recovered. Do not infer or fabricate historical SQL based only on current function definitions.

## Missing original sources — current-state snapshots only

The exact historical SQL payloads for the following registered production migrations could not be recovered from the repository's branches or commit history:

- `20261126201409_manual_whatsapp_notifications_only_production_ready`
- `20261126203302_fix_manual_notification_request_claim`
- `20261208180740_waha_trigger_function_privileges`

To preserve the state that can be observed today, three **current-state reconstruction snapshots** were added under `supabase/production_migration_archive/reconstructed/`. They were generated from read-only production introspection on 12 December 2026:
- Current manual-send gate columns and `claim_notification_event_v2_core` body.
- Current `request_manual_whatsapp_notification` function body, including its latest WAHA ACK=-1 handling.
- Current WAHA ACK trigger function body and observed execute ACL.

These snapshots are **not original migrations** and are not byte-identical proof of what was run historically. They are not deployable SQL and must never be moved into `supabase/migrations/` or executed. The original historical SQL remains unavailable unless an original backup/export or migration artifact is found.

## Inventory counts and limits

- Production: **143** registered migrations at audit time.
- Active CLI migration folder: **23** SQL files in `supabase/migrations/`.
- Legacy/reference folder: **17** SQL files in `supabase/migrations_legacy/`.
- Recovered WAHA acknowledgement archive: **12** SQL files outside the active migration folder.
- The archive does not make the repository a complete 143-migration rebuild chain. The 17 legacy files are references, not a production bootstrap sequence.

## Related runtime source

- `studentmanager-notification-worker`: canonical code is in `supabase/functions/studentmanager-notification-worker/`.
- `waha-session`: canonical code is in `supabase/functions/waha-session/`.
- `waha-webhook`: production entrypoint was found byte-for-byte aligned with GitHub during the 12 December 2026 audit.

Keep runtime source parity separate from database migration history. An Edge Function deploy does not apply SQL migrations, and restoring archived SQL files does not deploy Edge Functions.
