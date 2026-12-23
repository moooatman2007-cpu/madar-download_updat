-- WhatsApp-style management for Madar classroom chat groups.
-- All changes are performed through authenticated, scoped RPCs; direct client DML remains revoked.

ALTER TABLE public.teacher_chat_groups
    ADD COLUMN IF NOT EXISTS members_can_add boolean NOT NULL DEFAULT false;

ALTER TABLE public.teacher_chat_group_members
    ADD COLUMN IF NOT EXISTS member_role text NOT NULL DEFAULT 'MEMBER'
    CHECK (member_role IN ('ADMIN', 'MEMBER'));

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
        private.is_teacher_for_chat_group(p_group_id, p_user_id)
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
    is_archived boolean,
    members_can_add boolean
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
        g.is_archived,
        g.members_can_add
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
    v_is_teacher boolean;
    v_is_group_admin boolean;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT g.teacher_id, g.members_can_add
      INTO v_teacher_id, v_members_can_add
    FROM public.teacher_chat_groups g
    WHERE g.id = p_group_id
      AND g.is_archived = false
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    v_is_teacher := private.is_teacher_for_chat_group(p_group_id, v_uid);

    SELECT EXISTS (
        SELECT 1
        FROM public.teacher_chat_group_members m
        WHERE m.group_id = p_group_id
          AND m.student_user_id = v_uid
          AND m.status = 'ACTIVE'
          AND m.member_role = 'ADMIN'
    ) INTO v_is_group_admin;

    IF NOT v_is_teacher
       AND NOT v_is_group_admin
       AND NOT (
           v_members_can_add
           AND EXISTS (
               SELECT 1
               FROM public.teacher_chat_group_members m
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
            group_id,
            teacher_id,
            student_id,
            family_student_id,
            student_user_id,
            added_by,
            status,
            member_role,
            joined_at,
            left_at
        )
        VALUES (
            p_group_id,
            v_teacher_id,
            v_student_id,
            v_family_student_id,
            v_student_user_id,
            v_uid,
            'ACTIVE',
            'MEMBER',
            now(),
            NULL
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
    p_group_id uuid,
    p_student_id uuid,
    p_member_role text
)
RETURNS void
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

    IF p_member_role NOT IN ('ADMIN', 'MEMBER') THEN
        RAISE EXCEPTION 'INVALID_MEMBER_ROLE' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    UPDATE public.teacher_chat_group_members
       SET member_role = p_member_role
     WHERE group_id = p_group_id
       AND student_id = p_student_id
       AND status = 'ACTIVE';

    IF NOT FOUND THEN
        RAISE EXCEPTION 'ACTIVE_GROUP_MEMBER_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
END;
$function$;

CREATE OR REPLACE FUNCTION public.update_teacher_chat_group_settings(
    p_group_id uuid,
    p_name text,
    p_description text,
    p_posting_policy text,
    p_members_can_add boolean
)
RETURNS void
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
     WHERE id = p_group_id
       AND teacher_id = v_uid;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'GROUP_NOT_FOUND_OR_NOT_OWNED' USING ERRCODE = 'insufficient_privilege';
    END IF;
END;
$function$;

REVOKE ALL ON FUNCTION public.get_teacher_chat_groups() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_members(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.add_teacher_chat_group_members(uuid, uuid[]) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.set_teacher_chat_group_member_role(uuid, uuid, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.update_teacher_chat_group_settings(uuid, text, text, text, boolean) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.get_teacher_chat_groups() TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_members(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.add_teacher_chat_group_members(uuid, uuid[]) TO authenticated;
GRANT EXECUTE ON FUNCTION public.set_teacher_chat_group_member_role(uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.update_teacher_chat_group_settings(uuid, text, text, text, boolean) TO authenticated;
