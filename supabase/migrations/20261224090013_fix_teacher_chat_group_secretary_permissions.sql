-- Scope chat-group management to teachers and organization members with manage_groups.
-- Student group admins remain managers of the group, as in the current WhatsApp-style model.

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
                            OR (
                                om.role = 'secretary'
                                AND COALESCE(
                                    om.permissions @> '{"manage_groups": true}'::jsonb,
                                    false
                                )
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

CREATE OR REPLACE FUNCTION public.get_teacher_chat_group_members(p_group_id uuid)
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
    IF v_uid IS NULL OR NOT private.can_manage_teacher_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT s.id, s.full_name, s.student_code,
           (m.student_user_id IS NOT NULL), m.status, m.joined_at
    FROM public.teacher_chat_group_members m
    JOIN public.students s ON s.id = m.student_id
    WHERE m.group_id = p_group_id
    ORDER BY s.full_name;
END;
$function$;

CREATE OR REPLACE FUNCTION public.manage_teacher_chat_group_member(
    p_group_id uuid,
    p_student_id uuid,
    p_action text
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_family_student_id uuid;
    v_student_user_id uuid;
BEGIN
    IF v_uid IS NULL OR NOT private.can_manage_teacher_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_action = 'REMOVE' THEN
        UPDATE public.teacher_chat_group_members
           SET status = 'REMOVED', left_at = now(), student_user_id = NULL
         WHERE group_id = p_group_id AND student_id = p_student_id AND status = 'ACTIVE';
        IF NOT FOUND THEN
            RAISE EXCEPTION 'ACTIVE_GROUP_MEMBER_NOT_FOUND' USING ERRCODE = 'no_data_found';
        END IF;
        RETURN;
    ELSIF p_action <> 'ADD' THEN
        RAISE EXCEPTION 'INVALID_MEMBER_ACTION' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM public.teacher_chat_groups g
        WHERE g.id = p_group_id AND g.is_archived = false
    ) THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    SELECT fs.id, fs.student_user_id
      INTO v_family_student_id, v_student_user_id
    FROM public.student_teacher_links stl
    JOIN public.family_students fs ON fs.id = stl.family_student_id
    JOIN public.teacher_chat_groups g ON g.id = p_group_id
    WHERE stl.teacher_student_id = p_student_id
      AND stl.teacher_id = g.teacher_id
      AND stl.status = 'active'
      AND fs.status = 'active'
    ORDER BY stl.verified_at DESC NULLS LAST, stl.created_at DESC
    LIMIT 1;

    IF NOT EXISTS (
        SELECT 1 FROM public.students s
        JOIN public.teacher_chat_groups g ON g.id = p_group_id
        WHERE s.id = p_student_id AND s.teacher_id = g.teacher_id AND s.deleted_at IS NULL
    ) THEN
        RAISE EXCEPTION 'INVALID_GROUP_MEMBER' USING ERRCODE = 'insufficient_privilege';
    END IF;

    INSERT INTO public.teacher_chat_group_members (
        group_id, teacher_id, student_id, family_student_id, student_user_id,
        added_by, status, joined_at, left_at
    )
    SELECT p_group_id, g.teacher_id, p_student_id, v_family_student_id, v_student_user_id,
           v_uid, 'ACTIVE', now(), NULL
    FROM public.teacher_chat_groups g
    WHERE g.id = p_group_id
    ON CONFLICT (group_id, student_id)
    DO UPDATE SET family_student_id = EXCLUDED.family_student_id,
                  student_user_id = EXCLUDED.student_user_id,
                  status = 'ACTIVE', added_by = EXCLUDED.added_by,
                  joined_at = now(), left_at = NULL;
END;
$function$;

CREATE OR REPLACE FUNCTION public.add_teacher_chat_group_members(
    p_group_id uuid,
    p_student_ids uuid[]
)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_teacher_id uuid;
    v_members_can_add boolean;
    v_added integer := 0;
    v_student_id uuid;
    v_family_student_id uuid;
    v_student_user_id uuid;
    v_rows integer;
    v_can_manage boolean;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT g.teacher_id, g.members_can_add
      INTO v_teacher_id, v_members_can_add
    FROM public.teacher_chat_groups g
    WHERE g.id = p_group_id AND g.is_archived = false
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    v_can_manage := private.can_manage_teacher_chat_group(p_group_id, v_uid);

    IF NOT v_can_manage AND NOT (
        v_members_can_add
        AND EXISTS (
            SELECT 1 FROM public.teacher_chat_group_members m
            WHERE m.group_id = p_group_id
              AND m.student_user_id = v_uid
              AND m.status = 'ACTIVE'
        )
    ) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_student_ids IS NULL OR cardinality(p_student_ids) = 0 THEN
        RAISE EXCEPTION 'GROUP_MEMBERS_REQUIRED' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF cardinality(p_student_ids) > 100 THEN
        RAISE EXCEPTION 'TOO_MANY_GROUP_MEMBERS' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM unnest(p_student_ids) requested(id)
        LEFT JOIN public.students s
          ON s.id = requested.id
         AND s.teacher_id = v_teacher_id
         AND s.deleted_at IS NULL
        WHERE requested.id IS NULL OR s.id IS NULL
    ) THEN
        RAISE EXCEPTION 'INVALID_GROUP_MEMBER' USING ERRCODE = 'insufficient_privilege';
    END IF;

    FOR v_student_id IN
        SELECT DISTINCT requested.id
        FROM unnest(p_student_ids) requested(id)
        WHERE requested.id IS NOT NULL
    LOOP
        v_family_student_id := NULL;
        v_student_user_id := NULL;

        SELECT fs.id, fs.student_user_id
          INTO v_family_student_id, v_student_user_id
        FROM public.student_teacher_links stl
        JOIN public.family_students fs ON fs.id = stl.family_student_id
        WHERE stl.teacher_student_id = v_student_id
          AND stl.teacher_id = v_teacher_id
          AND stl.status = 'active'
          AND fs.status = 'active'
        ORDER BY stl.verified_at DESC NULLS LAST, stl.created_at DESC
        LIMIT 1;

        INSERT INTO public.teacher_chat_group_members (
            group_id, teacher_id, student_id, family_student_id, student_user_id,
            added_by, status, member_role, joined_at, left_at
        )
        VALUES (
            p_group_id, v_teacher_id, v_student_id, v_family_student_id, v_student_user_id,
            v_uid, 'ACTIVE', 'MEMBER', now(), NULL
        )
        ON CONFLICT (group_id, student_id)
        DO UPDATE SET
            family_student_id = EXCLUDED.family_student_id,
            student_user_id = EXCLUDED.student_user_id,
            added_by = EXCLUDED.added_by,
            status = 'ACTIVE',
            member_role = CASE
                WHEN public.teacher_chat_group_members.status = 'ACTIVE'
                    THEN public.teacher_chat_group_members.member_role
                ELSE 'MEMBER'
            END,
            joined_at = CASE
                WHEN public.teacher_chat_group_members.status = 'ACTIVE'
                    THEN public.teacher_chat_group_members.joined_at
                ELSE now()
            END,
            left_at = NULL
        WHERE public.teacher_chat_group_members.status <> 'ACTIVE';

        GET DIAGNOSTICS v_rows = ROW_COUNT;
        v_added := v_added + v_rows;
    END LOOP;

    RETURN v_added;
END;
$function$;

CREATE OR REPLACE FUNCTION public.set_teacher_chat_group_member_role(
    p_group_id uuid, p_student_id uuid, p_member_role text
)
RETURNS void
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
    IF p_member_role NOT IN ('ADMIN', 'MEMBER') THEN
        RAISE EXCEPTION 'INVALID_MEMBER_ROLE' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    UPDATE public.teacher_chat_group_members
       SET member_role = p_member_role
     WHERE group_id = p_group_id AND student_id = p_student_id AND status = 'ACTIVE';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'ACTIVE_GROUP_MEMBER_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
END;
$function$;

CREATE OR REPLACE FUNCTION public.update_teacher_chat_group_settings(
    p_group_id uuid, p_name text, p_description text,
    p_posting_policy text, p_members_can_add boolean
)
RETURNS void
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
    IF char_length(trim(COALESCE(p_name, ''))) NOT BETWEEN 2 AND 80 THEN
        RAISE EXCEPTION 'GROUP_NAME_INVALID' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF char_length(COALESCE(p_description, '')) > 500 THEN
        RAISE EXCEPTION 'GROUP_DESCRIPTION_TOO_LONG' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF COALESCE(p_posting_policy, '') NOT IN ('ALL_MEMBERS', 'TEACHER_ONLY') THEN
        RAISE EXCEPTION 'GROUP_POSTING_POLICY_INVALID' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    UPDATE public.teacher_chat_groups
       SET name = trim(p_name),
           description = NULLIF(trim(COALESCE(p_description, '')), ''),
           posting_policy = p_posting_policy,
           members_can_add = COALESCE(p_members_can_add, false),
           updated_at = now()
     WHERE id = p_group_id AND is_archived = false;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
END;
$function$;
