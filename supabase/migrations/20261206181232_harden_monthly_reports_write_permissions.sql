-- Keep report visibility separate from report mutation rights.
-- Teachers retain access to their own records. Organization owners/admins retain
-- elevated access through has_org_permission; delegated users need manage_reports.

DROP POLICY IF EXISTS monthly_reports_insert_own ON public.monthly_reports;
CREATE POLICY monthly_reports_insert_own
ON public.monthly_reports
FOR INSERT TO authenticated
WITH CHECK (
  (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
  OR (public.has_org_permission(organization_id, 'manage_reports')
      AND teacher_id = public.organization_owner_id(organization_id))
  OR public.has_active_teacher_secretary_access(teacher_id, 'manage_reports')
);

DROP POLICY IF EXISTS monthly_reports_update_own ON public.monthly_reports;
CREATE POLICY monthly_reports_update_own
ON public.monthly_reports
FOR UPDATE TO authenticated
USING (
  (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
  OR public.has_org_permission(organization_id, 'manage_reports')
  OR public.has_active_teacher_secretary_access(teacher_id, 'manage_reports')
)
WITH CHECK (
  (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
  OR (public.has_org_permission(organization_id, 'manage_reports')
      AND teacher_id = public.organization_owner_id(organization_id))
  OR public.has_active_teacher_secretary_access(teacher_id, 'manage_reports')
);

DROP POLICY IF EXISTS monthly_reports_delete_own ON public.monthly_reports;
CREATE POLICY monthly_reports_delete_own
ON public.monthly_reports
FOR DELETE TO authenticated
USING (
  (teacher_id = (SELECT auth.uid()) AND public.is_active_teacher())
  OR public.has_org_permission(organization_id, 'manage_reports')
  OR public.has_active_teacher_secretary_access(teacher_id, 'manage_reports')
);

CREATE OR REPLACE FUNCTION public.update_teacher_secretary_permissions(
  p_relation_id uuid, p_permissions jsonb
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
  v_permissions jsonb;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING errcode = '42501';
  END IF;
  IF jsonb_typeof(coalesce(p_permissions, '{}'::jsonb)) <> 'object' THEN
    RAISE EXCEPTION 'Permissions must be a JSON object' USING errcode = '22023';
  END IF;
  v_permissions := jsonb_build_object(
    'view_students', case when jsonb_typeof(p_permissions->'view_students') = 'boolean' then p_permissions->'view_students' else 'false'::jsonb end,
    'add_students', case when jsonb_typeof(p_permissions->'add_students') = 'boolean' then p_permissions->'add_students' else 'false'::jsonb end,
    'edit_students', case when jsonb_typeof(p_permissions->'edit_students') = 'boolean' then p_permissions->'edit_students' else 'false'::jsonb end,
    'manage_groups', case when jsonb_typeof(p_permissions->'manage_groups') = 'boolean' then p_permissions->'manage_groups' else 'false'::jsonb end,
    'view_attendance', case when jsonb_typeof(p_permissions->'view_attendance') = 'boolean' then p_permissions->'view_attendance' else 'false'::jsonb end,
    'record_attendance', case when jsonb_typeof(p_permissions->'record_attendance') = 'boolean' then p_permissions->'record_attendance' else 'false'::jsonb end,
    'edit_attendance', case when jsonb_typeof(p_permissions->'edit_attendance') = 'boolean' then p_permissions->'edit_attendance' else 'false'::jsonb end,
    'view_recitations', case when jsonb_typeof(p_permissions->'view_recitations') = 'boolean' then p_permissions->'view_recitations' else 'false'::jsonb end,
    'record_recitations', case when jsonb_typeof(p_permissions->'record_recitations') = 'boolean' then p_permissions->'record_recitations' else 'false'::jsonb end,
    'view_grades', case when jsonb_typeof(p_permissions->'view_grades') = 'boolean' then p_permissions->'view_grades' else 'false'::jsonb end,
    'record_grades', case when jsonb_typeof(p_permissions->'record_grades') = 'boolean' then p_permissions->'record_grades' else 'false'::jsonb end,
    'manage_homework', case when jsonb_typeof(p_permissions->'manage_homework') = 'boolean' then p_permissions->'manage_homework' else 'false'::jsonb end,
    'view_payments', case when jsonb_typeof(p_permissions->'view_payments') = 'boolean' then p_permissions->'view_payments' else 'false'::jsonb end,
    'record_payments', case when jsonb_typeof(p_permissions->'record_payments') = 'boolean' then p_permissions->'record_payments' else 'false'::jsonb end,
    'send_whatsapp', case when jsonb_typeof(p_permissions->'send_whatsapp') = 'boolean' then p_permissions->'send_whatsapp' else 'false'::jsonb end,
    'view_reports', case when jsonb_typeof(p_permissions->'view_reports') = 'boolean' then p_permissions->'view_reports' else 'false'::jsonb end,
    'manage_reports', case when jsonb_typeof(p_permissions->'manage_reports') = 'boolean' then p_permissions->'manage_reports' else 'false'::jsonb end
  );
  UPDATE public.teacher_secretaries
  SET permissions = v_permissions, updated_at = pg_catalog.now()
  WHERE id = p_relation_id AND owner_teacher_id = auth.uid() AND status = 'active';
  RETURN FOUND;
END;
$function$;
