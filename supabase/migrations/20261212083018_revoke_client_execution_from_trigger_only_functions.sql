-- Revoke direct RPC execution from trigger-only SECURITY DEFINER helpers.
-- PostgreSQL triggers continue to invoke these functions; application RPCs do not need them.

REVOKE ALL ON FUNCTION public.audit_org_member_change() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.evaluation_guard_final_result() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.evaluation_guard_parent_change() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.evaluation_guard_recitation_final() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.evaluation_guard_tenant() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.evaluation_policy_version_immutable() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.guard_announcement_target_teacher() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.log_secretary_change() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.prevent_teacher_stage_change() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.provision_personal_organization_for_teacher() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_attendance() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_exam() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_homework() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_lesson_payment() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_monthly_report() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.trg_family_on_recitation() FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION public.audit_org_member_change() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.evaluation_guard_final_result() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.evaluation_guard_parent_change() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.evaluation_guard_recitation_final() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.evaluation_guard_tenant() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.evaluation_policy_version_immutable() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.guard_announcement_target_teacher() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.log_secretary_change() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.prevent_teacher_stage_change() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.provision_personal_organization_for_teacher() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_attendance() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_exam() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_homework() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_lesson_payment() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_monthly_report() TO postgres, service_role;
GRANT EXECUTE ON FUNCTION public.trg_family_on_recitation() TO postgres, service_role;
