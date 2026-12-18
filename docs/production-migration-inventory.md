# Production Supabase migration inventory

Generated: 2026-12-18  
Project: `TeacherHub` (`oknpfsvmopdsgsfbbdcs`)  
Database engine: PostgreSQL 17.6  
This is an inventory of the production migration ledger versus SQL files present in the two Git repositories. It is **not** a reconstructed SQL archive and must not be replayed as migrations.

## Coverage

- Production ledger entries: **181**
- Teacher repository SQL files under `supabase/`: **67**
- Family repository SQL files under `supabase/`: **50**
- Production versions represented in Teacher repo: **29**
- Production versions represented in Family repo: **28**
- Versions represented in at least one repo: **48**
- Versions represented in both repos: **9**

## Critical handling notes

1. Do not run missing historical migrations against production. The production schema already contains their effects.
2. A filename match is not proof that the SQL contents are byte-identical to the applied production migration. Review content/checksums before any replay.
3. The latest production entry `20261218072134_madar_whatsapp_otp_hook_support` has no matching SQL file in either repository at inventory time. Recover its original SQL from the deployment source/control plane before considering a migration file complete.
4. This inventory does not contain secrets, user data, or service-role credentials.
5. A clean rebuild requires the exact original SQL for every missing version or an independently generated, reviewed baseline schema plus a documented migration squashing strategy. Do not fabricate historical migration SQL from current schema state.

## Production ledger and repository file mapping

| Version | Production migration | Teacher repo file | Family repo file |
|---|---|---|---|
| 20261019044122 | production_hardening_v1 | supabase/migrations/20261019044122_production_hardening_v1.sql | — |
| 20261019115039 | add_waha_processed_events_and_homework_updated_at | supabase/migrations/20261019115039_add_waha_processed_events_and_homework_updated_at.sql | — |
| 20261019115431 | remove_legacy_n8n_integration | supabase/migrations/20261019115431_remove_legacy_n8n_integration.sql | — |
| 20261019170645 | lock_teacher_columns_and_privileges | — | — |
| 20261020213632 | revoke_anon_from_helper_functions | — | — |
| 20261020220141 | block_anonymous_users | — | — |
| 20261024034501 | harden_is_active_teacher_require_valid_subscription | — | — |
| 20261024034534 | admin_reactivate_teacher_require_valid_subscription | — | — |
| 20261024081735 | claim_core_require_eligible_teacher | — | — |
| 20261024081814 | monthly_performance_require_eligible_teacher | — | — |
| 20261024190920 | claim_core_text_delegate_to_binary | — | — |
| 20261024191712 | fix_wrappers_explicit_null_uuid | — | — |
| 20261025182148 | admin_reject_request_guard_active_teacher | — | — |
| 20261025182225 | protect_teacher_sensitive_fields | — | — |
| 20261026215347 | add_missing_audit_columns_operation_type | — | — |
| 20261106112556 | add_saas_organizations_memberships_and_subscriptions | — | — |
| 20261106113952 | add_vodafone_cash_subscription_payment_requests | — | — |
| 20261106114655 | add_admin_subscription_payment_review | — | — |
| 20261106115328 | tighten_public_security_definer_grants | — | — |
| 20261106115347 | remove_public_execute_from_security_helpers | — | — |
| 20261106115815 | add_compatibility_organization_ids_to_core_tables | — | — |
| 20261106131000 | make_teacher_avatars_private | — | — |
| 20261106160950 | add_teacher_stage_scope_columns | — | — |
| 20261106183448 | allow_university_educational_stage | — | — |
| 20261106194503 | add_teacher_receipt_settings | — | — |
| 20261107165922 | recitation_approval_phase1_add_columns | — | — |
| 20261107165929 | recitation_approval_phase2_rls_guard | — | — |
| 20261107165944 | recitation_approval_phase3_approve_rpc | — | — |
| 20261107170001 | recitation_approval_phase4_claim_core_v2 | — | — |
| 20261107170021 | recitation_approval_phase4_claim_by_id_v2 | — | — |
| 20261107170029 | recitation_approval_phase4_claim_legacy_v1 | — | — |
| 20261107171042 | add_secretary_roles_permissions_and_audit | — | — |
| 20261107171516 | lock_secretary_security_definer_functions | — | — |
| 20261108124256 | idempotent_secretary_invite_acceptance | — | — |
| 20261108184030 | add_get_pending_recitation_notifications_rpc | — | — |
| 20261108184805 | harden_get_pending_recitation_notifications | — | — |
| 20261112120336 | phase1_fair_evaluation_schema_base | — | — |
| 20261112120436 | phase1_fair_evaluation_schema_ranking | — | — |
| 20261112120544 | phase1_fair_evaluation_policy_scope | — | — |
| 20261112120610 | phase1_fair_evaluation_tenant_guards | — | — |
| 20261112122319 | phase1_fair_evaluation_relationship_integrity | — | — |
| 20261112123039 | fix_evaluation_guard_tenant_org_variable | — | — |
| 20261113140611 | enforce_student_subscription_limits_v1 | — | — |
| 20261113175244 | subscription_receipts_periods_delivery | — | — |
| 20261113175409 | tighten_subscription_receipt_bucket | — | — |
| 20261113203000 | subscription_receipts | — | — |
| 20261114060000 | separate_qa_data | — | — |
| 20261115210000 | fix_qa_member_teachers_and_sync_subscription | — | — |
| 20261120104500 | add_admin_approve_new_teacher | — | — |
| 20261120140000 | independent_teacher_subscription_workflow | — | — |
| 20261121111835 | fix_claim_notification_event_v2_overload_ambiguity | — | — |
| 20261122091025 | v2_tenant_isolation_round4_forward | — | — |
| 20261123054931 | accept_secretary_invite_explicit_invite_id_policy_b | — | — |
| 20261124092345 | finalize_offline_attendance_contract | — | — |
| 20261124112024 | offline_v1_entity_contracts | — | — |
| 20261124204615 | security_hardening_anon_execute | — | — |
| 20261125095637 | independent_teacher_secretary_contract | — | — |
| 20261125133618 | admin_review_teacher_subscription_request_free_to_paid_upgrade | — | — |
| 20261125171248 | fix_enforce_student_subscription_limit_v1_independent_teacher | — | — |
| 20261126101807 | revoke_teacher_secretary_invite | — | — |
| 20261126175238 | shared_subscription_owner_helpers | — | — |
| 20261126175249 | shared_subscription_access_and_limits | — | — |
| 20261126180620 | shared_subscription_student_limit | — | — |
| 20261126183951 | update_teacher_secretary_permissions | — | — |
| 20261126201409 | manual_whatsapp_notifications_only_production_ready | supabase/production_migration_archive/reconstructed/20261126201409_manual_whatsapp_notifications_only_production_ready.snapshot.sql | — |
| 20261126203302 | fix_manual_notification_request_claim | supabase/production_migration_archive/reconstructed/20261126203302_fix_manual_notification_request_claim.snapshot.sql | — |
| 20261126233152 | fix_independent_group_membership | — | — |
| 20261203121931 | auto_free_plan_on_teacher_approval | — | — |
| 20261203165420 | admin_lifetime_student_limit_bypass | — | — |
| 20261204071529 | allow_system_student_code_counter_update | — | — |
| 20261204075654 | fix_manual_retry_attempt_sequence | — | — |
| 20261204100955 | harden_organization_receipt_delivery | — | — |
| 20261204101004 | revoke_public_execute_whatsapp_review_trigger | — | — |
| 20261204101011 | reconcile_whatsapp_direct_receipts | — | — |
| 20261204105125 | add_admin_revenue_summary | — | — |
| 20261204111821 | production_push_notification_system | — | — |
| 20261204183102 | fix_teacher_recitation_notification_approval | — | — |
| 20261204183750 | allow_manual_request_for_unrequested_pending_event | — | — |
| 20261205125356 | grant_fair_reports_authenticated_v2 | — | — |
| 20261205130444 | auto_personal_organizations_for_teachers | — | — |
| 20261205130458 | provision_personal_organization_on_teacher_activation | — | — |
| 20261206181232 | harden_monthly_reports_write_permissions | supabase/migrations/20261206181232_harden_monthly_reports_write_permissions.sql | — |
| 20261206181813 | finalize_confirmed_failed_notification_events | supabase/migrations/20261206181813_finalize_confirmed_failed_notification_events.sql | — |
| 20261206184729 | fix_notification_retry_attempt_number_sequence | supabase/migrations/20261206184729_fix_notification_retry_attempt_number_sequence.sql | — |
| 20261206185517 | reduce_notification_worker_reconciliation_log_volume | supabase/migrations/20261206185517_reduce_notification_worker_reconciliation_log_volume.sql | — |
| 20261206191823 | notification_delivery_ack_and_batch_status | — | — |
| 20261206192613 | atomic_manual_notification_batch | — | — |
| 20261206193358 | treat_waha_ack_error_as_failed | — | — |
| 20261206193631 | retry_explicit_waha_ack_errors | — | — |
| 20261206194308 | prioritize_waha_ack_errors | — | — |
| 20261206194519 | require_manual_authorization_in_batch_status | — | — |
| 20261206194556 | ack_error_precedes_sent_status | — | — |
| 20261206194726 | sync_ack_name_with_numeric_ack | — | — |
| 20261206194959 | claim_waha_ack_reconciliation_candidates | — | — |
| 20261206195439 | auto_retry_confirmed_waha_ack_errors | — | — |
| 20261206195617 | fix_ack_error_retry_scope | — | — |
| 20261206200222 | prefer_prior_device_delivery_ack | — | — |
| 20261206200352 | notification_delivery_exact_batch_status | — | — |
| 20261207121719 | self_activate_teacher_after_email_confirmation | — | — |
| 20261208175155 | admin_control_plane_hardening | — | — |
| 20261208175402 | admin_trigger_function_privileges | — | — |
| 20261208175636 | push_delivery_ledger | — | — |
| 20261208175823 | scoped_broadcast_claim | — | — |
| 20261208180157 | admin_inbox_event_triggers_v2 | — | — |
| 20261208180230 | admin_broadcast_worker_cron | — | — |
| 20261208180531 | subscription_history_action_compat | — | — |
| 20261208180740 | waha_trigger_function_privileges | supabase/production_migration_archive/reconstructed/20261208180740_waha_trigger_function_privileges.snapshot.sql | — |
| 20261210090658 | 20261210110000_teacher_lesson_calendar | supabase/migrations/20261210090658_teacher_lesson_calendar.sql | — |
| 20261210092027 | madar_family_identity_tables | — | — |
| 20261210092029 | madar_family_invitation_tables | — | — |
| 20261210092030 | madar_family_constraints_and_indexes | — | — |
| 20261210110358 | teacher_payment_ledger | — | — |
| 20261210130533 | madar_family_handle_new_user_fix | — | — |
| 20261210130606 | madar_family_announcements_and_messaging | — | — |
| 20261210130636 | madar_family_notifications_and_outbox | — | — |
| 20261210130718 | madar_family_parent_rpcs | — | — |
| 20261210130746 | madar_family_student_rpcs | — | — |
| 20261210130757 | madar_family_announcements_messaging_rpcs | — | — |
| 20261210130808 | madar_family_phase2_rls_and_grants | — | — |
| 20261210130954 | madar_family_performance_indexes | — | — |
| 20261210131019 | madar_family_storage_bucket | — | — |
| 20261210131043 | madar_family_trigger_fail_safe | — | — |
| 20261210184908 | enforce_teacher_schedule_integrity_and_anonymous_access | — | — |
| 20261210184942 | fix_recurring_schedule_guard_day_checks | — | — |
| 20261210185225 | fix_group_day_guard_for_new_weekdays | — | — |
| 20261210185756 | resolve_existing_teacher_group_schedule_conflicts | — | — |
| 20261210185858 | apply_owner_scoped_schedule_conflict_resolutions | — | — |
| 20261210185946 | complete_remaining_teacher_group_schedule_fixes | — | — |
| 20261210190308 | add_atomic_group_day_replacement_rpc | supabase/migrations/20261210190308_add_atomic_group_day_replacement_rpc.sql | — |
| 20261210194151 | smart_lesson_payment_collection_20261210 | — | — |
| 20261210194303 | fix_unique_lesson_payment_receipt_numbers_20261210 | — | — |
| 20261210194451 | monthly_payment_dues_and_scope_snapshots_20261210 | — | — |
| 20261210194916 | secure_payment_rpcs_and_index_fks_20261210 | — | — |
| 20261210203048 | restrict_smart_payment_views_read_only | — | — |
| 20261211100306 | teacher_grade_monthly_fees_and_auto_dues_20261211 | — | — |
| 20261211121945 | apply_grade_monthly_fee_to_selected_period_20261211 | — | — |
| 20261211122016 | fix_grade_monthly_fee_period_accounting_20261211 | — | — |
| 20261212081345 | harden_payment_ledger_and_student_data_integrity | supabase/migrations/20261212081345_harden_payment_ledger_and_student_data_integrity.sql | — |
| 20261212082206 | align_monthly_attendance_percentage_with_android | supabase/migrations/20261212082206_align_monthly_attendance_percentage_with_android.sql | — |
| 20261212082226 | optimize_rls_initplans_and_merge_select_policies | supabase/migrations/20261212082226_optimize_rls_initplans_and_merge_select_policies.sql | — |
| 20261212082345 | make_deny_anonymous_policies_restrictive | supabase/migrations/20261212082345_make_deny_anonymous_policies_restrictive.sql | — |
| 20261212082650 | remove_duplicated_teacher_read_policies | supabase/migrations/20261212082650_remove_duplicated_teacher_read_policies.sql | — |
| 20261212083018 | revoke_client_execution_from_trigger_only_functions | supabase/migrations/20261212083018_revoke_client_execution_from_trigger_only_functions.sql | — |
| 20261212140006 | persist_teacher_signup_phone_and_subject | supabase/migrations/20261212140006_persist_teacher_signup_phone_and_subject.sql | — |
| 20261212163110 | madar_family_thread_read_and_teacher_reply_guard | — | supabase/migrations/20261212163110_madar_family_thread_read_and_teacher_reply_guard.sql |
| 20261212163112 | madar_family_payment_balance_rpc | — | supabase/migrations/20261212163112_madar_family_payment_balance_rpc.sql |
| 20261213134718 | madar_family_notification_deep_links | — | — |
| 20261213175925 | madar_family_student_learning_workflows | — | supabase/migrations/20261213175925_madar_family_student_learning_workflows.sql |
| 20261213180612 | student_homework_submission_status_and_counts | — | supabase/migrations/20261213180612_student_homework_submission_status_and_counts.sql |
| 20261213181105 | harden_homework_submission_storage_paths | — | supabase/migrations/20261213181105_harden_homework_submission_storage_paths.sql |
| 20261213181326 | allow_student_reactivation_after_teacher_reinvite | — | supabase/migrations/20261213181326_allow_student_reactivation_after_teacher_reinvite.sql |
| 20261213181528 | move_homework_storage_helpers_to_private_schema | — | supabase/migrations/20261213181528_move_homework_storage_helpers_to_private_schema.sql |
| 20261213181818 | fix_homework_submission_metadata_column_order | — | supabase/migrations/20261213181818_fix_homework_submission_metadata_column_order.sql |
| 20261213193952 | madar_family_offline_mutation_idempotency | — | supabase/migrations/20261213193952_madar_family_offline_mutation_idempotency.sql |
| 20261213210810 | madar_family_pro_chat_media_reactions | — | supabase/migrations/20261213210810_madar_family_pro_chat_media_reactions.sql |
| 20261213212711 | lock_family_message_reaction_dml_to_rpc | — | supabase/migrations/20261213212711_lock_family_message_reaction_dml_to_rpc.sql |
| 20261214043150 | 202612140001_family_chat_video_attachments | — | — |
| 20261214043159 | 202612140002_notify_teacher_on_family_message | — | — |
| 20261214043209 | 202612140003_dispatch_chat_push_immediately | — | — |
| 20261214104553 | student_self_registration_invites | — | supabase/migrations/20261214104553_student_self_registration_invites.sql |
| 20261214105617 | fix_student_parent_link_conflict_target | — | supabase/migrations/20261214105617_fix_student_parent_link_conflict_target.sql |
| 20261214121219 | defer_handle_new_user_until_app_metadata | — | supabase/migrations/20261214121219_defer_handle_new_user_until_app_metadata.sql |
| 20261214221153 | teacher_chat_idempotency | supabase/migrations/20261214221153_teacher_chat_idempotency.sql | — |
| 20261215201625 | madar_family_release_safety_and_deletion | — | — |
| 20261215201734 | family_account_deletion_retry | — | — |
| 20261217002442 | madar_family_student_qr_payment_receipts_offline | — | supabase/migrations/20261217002442_madar_family_student_qr_payment_receipts_offline.sql |
| 20261217033242 | 20261217032600_teacher_structured_subjects | — | — |
| 20261217035605 | madar_family_student_personal_planner | — | supabase/migrations/20261217035605_madar_family_student_personal_planner.sql |
| 20261217155906 | madar_family_auto_student_chat_threads | — | supabase/migrations/20261217155906_madar_family_auto_student_chat_threads.sql |
| 20261217160542 | secure_student_contact_thread_preview | — | supabase/migrations/20261217160542_secure_student_contact_thread_preview.sql |
| 20261217160801 | fix_student_contact_thread_conflict_target | — | supabase/migrations/20261217160801_fix_student_contact_thread_conflict_target.sql |
| 20261217183442 | madar_separate_parent_student_chat_channels | supabase/migrations/20261217183442_madar_separate_parent_student_chat_channels.sql | supabase/migrations/20261217183442_madar_separate_parent_student_chat_channels.sql |
| 20261217202939 | madar_student_chat_no_guardian_approval | supabase/migrations/20261217202939_madar_student_chat_no_guardian_approval.sql | supabase/migrations/20261217202939_madar_student_chat_no_guardian_approval.sql |
| 20261217204141 | madar_student_chat_send_without_guardian_approval | supabase/migrations/20261217204141_madar_student_chat_send_without_guardian_approval.sql | supabase/migrations/20261217204141_madar_student_chat_send_without_guardian_approval.sql |
| 20261217212521 | madar_homework_submission_review | supabase/migrations/20261217212521_madar_homework_submission_review.sql | supabase/migrations/20261217212521_madar_homework_submission_review.sql |
| 20261217212533 | madar_student_homework_submission_feedback | supabase/migrations/20261217212533_madar_student_homework_submission_feedback.sql | supabase/migrations/20261217212533_madar_student_homework_submission_feedback.sql |
| 20261217213030 | madar_homework_review_notifications | supabase/migrations/20261217213030_madar_homework_review_notifications.sql | supabase/migrations/20261217213030_madar_homework_review_notifications.sql |
| 20261217213222 | madar_student_dated_lesson_sessions | supabase/migrations/20261217213222_madar_student_dated_lesson_sessions.sql | supabase/migrations/20261217213222_madar_student_dated_lesson_sessions.sql |
| 20261217214428 | madar_teacher_learning_materials | supabase/migrations/20261217214428_madar_teacher_learning_materials.sql | supabase/migrations/20261217214428_madar_teacher_learning_materials.sql |
| 20261218064424 | madar_revoke_family_payment_trigger_rpc | supabase/migrations/20261218064424_madar_revoke_family_payment_trigger_rpc.sql | supabase/migrations/20261218064424_madar_revoke_family_payment_trigger_rpc.sql |
| 20261218072134 | madar_whatsapp_otp_hook_support | — | — |

## Latest migration

- Version: `20261218072134`
- Name: `madar_whatsapp_otp_hook_support`
- Present in repositories: **no / no**

