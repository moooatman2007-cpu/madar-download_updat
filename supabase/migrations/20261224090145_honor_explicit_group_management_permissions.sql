-- Align chat-group administration with organization-wide explicit permissions.
-- Owner/admin/teacher roles keep their existing management access; other roles
-- (including secretary and attendance) require manage_groups=true.

CREATE OR REPLACE FUNCTION private.can_manage_teacher_chat_group(
    p_group_id uuid,
    p_user_id uuid
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $function$
    SELECT p_user_id IS NOT NULL AND (
        EXISTS (
            SELECT 1
            FROM public.teacher_chat_groups g
            WHERE g.id = p_group_id
              AND (
                  g.teacher_id = p_user_id
                  OR EXISTS (
                      SELECT 1
                      FROM public.organization_members om
                      WHERE om.organization_id = g.organization_id
                        AND om.teacher_id = p_user_id
                        AND om.status = 'active'
                        AND (
                            om.role IN ('owner', 'admin', 'teacher')
                            OR COALESCE(
                                om.permissions @> '{"manage_groups": true}'::jsonb,
                                false
                            )
                        )
                  )
              )
        )
        OR EXISTS (
            SELECT 1
            FROM public.teacher_chat_group_members m
            WHERE m.group_id = p_group_id
              AND m.student_user_id = p_user_id
              AND m.status = 'ACTIVE'
              AND m.member_role = 'ADMIN'
        )
    );
$function$;

REVOKE ALL ON FUNCTION private.can_manage_teacher_chat_group(uuid, uuid)
    FROM PUBLIC, anon, authenticated;
