-- Preserve the original RPC response contracts used by already-installed Madar Teacher builds.
-- New management data is exposed through additive RPCs with distinct names.

DROP FUNCTION IF EXISTS public.get_teacher_chat_groups();
CREATE FUNCTION public.get_teacher_chat_groups()
RETURNS TABLE (
    group_id uuid,
    name text,
    description text,
    posting_policy text,
    member_count bigint,
    last_message_preview text,
    last_message_at timestamptz,
    source_group_id uuid,
    is_archived boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        g.id,
        g.name,
        g.description,
        g.posting_policy,
        (
            SELECT count(*)
            FROM public.teacher_chat_group_members m
            WHERE m.group_id = g.id AND m.status = 'ACTIVE'
        ),
        (
            SELECT msg.body
            FROM public.teacher_chat_group_messages msg
            WHERE msg.group_id = g.id
            ORDER BY msg.created_at DESC
            LIMIT 1
        ),
        g.last_message_at,
        g.source_group_id,
        g.is_archived
    FROM public.teacher_chat_groups g
    WHERE g.teacher_id = v_uid
      AND g.is_archived = false
    ORDER BY g.last_message_at DESC NULLS LAST, g.updated_at DESC;
END;
$function$;

DROP FUNCTION IF EXISTS public.get_teacher_chat_group_members(uuid);
CREATE FUNCTION public.get_teacher_chat_group_members(p_group_id uuid)
RETURNS TABLE (
    student_id uuid,
    student_name text,
    student_code text,
    has_family_account boolean,
    status text,
    joined_at timestamptz
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL OR NOT private.is_teacher_for_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        s.id,
        s.full_name,
        s.student_code,
        (m.student_user_id IS NOT NULL),
        m.status,
        m.joined_at
    FROM public.teacher_chat_group_members m
    JOIN public.students s ON s.id = m.student_id
    WHERE m.group_id = p_group_id
    ORDER BY s.full_name;
END;
$function$;

CREATE OR REPLACE FUNCTION public.get_teacher_chat_group_members_with_roles(p_group_id uuid)
RETURNS TABLE (
    student_id uuid,
    student_name text,
    student_code text,
    has_family_account boolean,
    status text,
    joined_at timestamptz,
    member_role text
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL OR NOT private.can_manage_teacher_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        s.id,
        s.full_name,
        s.student_code,
        (m.student_user_id IS NOT NULL),
        m.status,
        m.joined_at,
        m.member_role
    FROM public.teacher_chat_group_members m
    JOIN public.students s ON s.id = m.student_id
    WHERE m.group_id = p_group_id
      AND m.status = 'ACTIVE'
    ORDER BY
        CASE WHEN m.member_role = 'ADMIN' THEN 0 ELSE 1 END,
        s.full_name;
END;
$function$;

CREATE OR REPLACE FUNCTION public.get_teacher_chat_group_settings(p_group_id uuid)
RETURNS TABLE (
    name text,
    description text,
    posting_policy text,
    members_can_add boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL OR NOT private.can_manage_teacher_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT g.name, g.description, g.posting_policy, g.members_can_add
    FROM public.teacher_chat_groups g
    WHERE g.id = p_group_id
      AND g.is_archived = false;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
END;
$function$;

REVOKE ALL ON FUNCTION public.get_teacher_chat_groups() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_members(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_members_with_roles(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_settings(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.get_teacher_chat_groups() TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_members(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_members_with_roles(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_settings(uuid) TO authenticated;
