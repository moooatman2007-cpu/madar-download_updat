-- Shared teacher/student chat groups.
-- One message row is stored once; active members read it through RLS-scoped RPCs.

CREATE TABLE IF NOT EXISTS public.teacher_chat_groups (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id uuid NOT NULL REFERENCES public.teachers(id) ON DELETE CASCADE,
    organization_id uuid NULL,
    source_group_id uuid NULL REFERENCES public.groups(id) ON DELETE SET NULL,
    name text NOT NULL CHECK (char_length(trim(name)) BETWEEN 2 AND 80),
    description text NULL CHECK (description IS NULL OR char_length(description) <= 500),
    posting_policy text NOT NULL DEFAULT 'ALL_MEMBERS'
        CHECK (posting_policy IN ('ALL_MEMBERS', 'TEACHER_ONLY')),
    is_archived boolean NOT NULL DEFAULT false,
    last_message_at timestamptz NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.teacher_chat_group_members (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    group_id uuid NOT NULL REFERENCES public.teacher_chat_groups(id) ON DELETE CASCADE,
    teacher_id uuid NOT NULL REFERENCES public.teachers(id) ON DELETE CASCADE,
    student_id uuid NOT NULL REFERENCES public.students(id) ON DELETE CASCADE,
    family_student_id uuid NULL REFERENCES public.family_students(id) ON DELETE SET NULL,
    student_user_id uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
    status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'REMOVED')),
    added_by uuid NOT NULL REFERENCES auth.users(id),
    joined_at timestamptz NOT NULL DEFAULT now(),
    left_at timestamptz NULL,
    last_read_at timestamptz NULL,
    CONSTRAINT teacher_chat_group_members_group_student_key UNIQUE (group_id, student_id)
);

CREATE TABLE IF NOT EXISTS public.teacher_chat_group_messages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    group_id uuid NOT NULL REFERENCES public.teacher_chat_groups(id) ON DELETE CASCADE,
    sender_user_id uuid NOT NULL REFERENCES auth.users(id),
    sender_role text NOT NULL CHECK (sender_role IN ('TEACHER', 'STUDENT')),
    sender_student_id uuid NULL REFERENCES public.students(id) ON DELETE SET NULL,
    message_type text NOT NULL DEFAULT 'text'
        CHECK (message_type IN ('text', 'system')),
    body text NOT NULL CHECK (char_length(trim(body)) BETWEEN 1 AND 4000),
    client_request_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT teacher_chat_group_messages_idempotency_key
        UNIQUE (group_id, sender_user_id, client_request_id)
);

CREATE INDEX IF NOT EXISTS teacher_chat_groups_teacher_updated_idx
    ON public.teacher_chat_groups (teacher_id, is_archived, updated_at DESC);
CREATE INDEX IF NOT EXISTS teacher_chat_group_members_student_idx
    ON public.teacher_chat_group_members (student_user_id, status, group_id);
CREATE INDEX IF NOT EXISTS teacher_chat_group_members_family_student_idx
    ON public.teacher_chat_group_members (family_student_id, status);
CREATE INDEX IF NOT EXISTS teacher_chat_group_messages_group_created_idx
    ON public.teacher_chat_group_messages (group_id, created_at DESC);

ALTER TABLE public.teacher_chat_groups ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.teacher_chat_group_members ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.teacher_chat_group_messages ENABLE ROW LEVEL SECURITY;

CREATE SCHEMA IF NOT EXISTS private;
REVOKE ALL ON SCHEMA private FROM PUBLIC, anon;
GRANT USAGE ON SCHEMA private TO authenticated;

CREATE OR REPLACE FUNCTION private.can_access_teacher_chat_group(p_group_id uuid, p_user_id uuid)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $function$
    SELECT p_user_id IS NOT NULL AND EXISTS (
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
                    AND om.role IN ('owner', 'admin', 'teacher', 'secretary')
              )
              OR EXISTS (
                  SELECT 1
                  FROM public.teacher_chat_group_members m
                  WHERE m.group_id = g.id
                    AND m.student_user_id = p_user_id
                    AND m.status = 'ACTIVE'
              )
          )
    );
$function$;

CREATE OR REPLACE FUNCTION private.is_teacher_for_chat_group(p_group_id uuid, p_user_id uuid)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $function$
    SELECT p_user_id IS NOT NULL AND EXISTS (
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
                    AND om.role IN ('owner', 'admin', 'teacher', 'secretary')
              )
          )
    );
$function$;

REVOKE ALL ON FUNCTION private.can_access_teacher_chat_group(uuid, uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION private.is_teacher_for_chat_group(uuid, uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION private.sync_teacher_chat_group_student_link() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION private.sync_teacher_chat_group_student_account() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION private.can_access_teacher_chat_group(uuid, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION private.is_teacher_for_chat_group(uuid, uuid) TO authenticated;

DROP POLICY IF EXISTS teacher_chat_groups_select_participants ON public.teacher_chat_groups;
CREATE POLICY teacher_chat_groups_select_participants
ON public.teacher_chat_groups
FOR SELECT TO authenticated
USING (private.can_access_teacher_chat_group(id, (SELECT auth.uid())));

DROP POLICY IF EXISTS teacher_chat_group_members_select_participants ON public.teacher_chat_group_members;
CREATE POLICY teacher_chat_group_members_select_participants
ON public.teacher_chat_group_members
FOR SELECT TO authenticated
USING (private.can_access_teacher_chat_group(group_id, (SELECT auth.uid())));

DROP POLICY IF EXISTS teacher_chat_group_messages_select_participants ON public.teacher_chat_group_messages;
CREATE POLICY teacher_chat_group_messages_select_participants
ON public.teacher_chat_group_messages
FOR SELECT TO authenticated
USING (private.can_access_teacher_chat_group(group_id, (SELECT auth.uid())));

REVOKE ALL ON public.teacher_chat_groups FROM anon, authenticated;
REVOKE ALL ON public.teacher_chat_group_members FROM anon, authenticated;
REVOKE ALL ON public.teacher_chat_group_messages FROM anon, authenticated;
GRANT SELECT ON public.teacher_chat_groups TO authenticated;
GRANT SELECT ON public.teacher_chat_group_members TO authenticated;
GRANT SELECT ON public.teacher_chat_group_messages TO authenticated;

-- Keep a member connected to the verified Family student account when a link is created later.
CREATE OR REPLACE FUNCTION private.sync_teacher_chat_group_student_link()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
    v_family_student_id uuid;
    v_student_user_id uuid;
BEGIN
    SELECT fs.id, fs.student_user_id
      INTO v_family_student_id, v_student_user_id
    FROM public.family_students fs
    WHERE fs.id = NEW.family_student_id
      AND fs.status = 'active';

    IF NEW.status = 'active' AND v_family_student_id IS NOT NULL THEN
        UPDATE public.teacher_chat_group_members m
           SET family_student_id = v_family_student_id,
               student_user_id = v_student_user_id
          FROM public.teacher_chat_groups g
         WHERE m.group_id = g.id
           AND m.student_id = NEW.teacher_student_id
           AND m.teacher_id = NEW.teacher_id
           AND g.teacher_id = NEW.teacher_id;
    END IF;

    RETURN NEW;
END;
$function$;

CREATE OR REPLACE FUNCTION private.sync_teacher_chat_group_student_account()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
BEGIN
    UPDATE public.teacher_chat_group_members m
       SET student_user_id = NEW.student_user_id,
           family_student_id = NEW.id
      FROM public.student_teacher_links stl
     WHERE stl.family_student_id = NEW.id
       AND stl.status = 'active'
       AND stl.teacher_student_id = m.student_id
       AND stl.teacher_id = m.teacher_id
       AND m.status = 'ACTIVE';

    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS teacher_chat_group_student_link_sync ON public.student_teacher_links;
CREATE TRIGGER teacher_chat_group_student_link_sync
AFTER INSERT OR UPDATE OF status, family_student_id, teacher_student_id, teacher_id
ON public.student_teacher_links
FOR EACH ROW
EXECUTE FUNCTION private.sync_teacher_chat_group_student_link();

DROP TRIGGER IF EXISTS teacher_chat_group_student_account_sync ON public.family_students;
CREATE TRIGGER teacher_chat_group_student_account_sync
AFTER UPDATE OF student_user_id, status
ON public.family_students
FOR EACH ROW
EXECUTE FUNCTION private.sync_teacher_chat_group_student_account();

CREATE OR REPLACE FUNCTION public.create_teacher_chat_group(
    p_name text,
    p_description text DEFAULT NULL,
    p_student_ids uuid[] DEFAULT '{}'::uuid[],
    p_source_group_id uuid DEFAULT NULL,
    p_posting_policy text DEFAULT 'ALL_MEMBERS'
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_group_id uuid;
    v_org_id uuid;
    v_student_id uuid;
    v_family_student_id uuid;
    v_student_user_id uuid;
    v_ids uuid[];
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF char_length(trim(COALESCE(p_name, ''))) NOT BETWEEN 2 AND 80 THEN
        RAISE EXCEPTION 'GROUP_NAME_INVALID' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF COALESCE(p_posting_policy, 'ALL_MEMBERS') NOT IN ('ALL_MEMBERS', 'TEACHER_ONLY') THEN
        RAISE EXCEPTION 'GROUP_POSTING_POLICY_INVALID' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF p_source_group_id IS NOT NULL THEN
        IF NOT EXISTS (
            SELECT 1 FROM public.groups g
            WHERE g.id = p_source_group_id
              AND g.teacher_id = v_uid
              AND g.active = true
        ) THEN
            RAISE EXCEPTION 'SOURCE_GROUP_NOT_FOUND' USING ERRCODE = 'insufficient_privilege';
        END IF;
        SELECT organization_id INTO v_org_id
        FROM public.groups WHERE id = p_source_group_id AND teacher_id = v_uid;
        SELECT COALESCE(array_agg(s.id), '{}'::uuid[])
          INTO v_ids
        FROM public.students s
        WHERE s.teacher_id = v_uid
          AND s.group_id = p_source_group_id
          AND s.deleted_at IS NULL;
        IF COALESCE(cardinality(p_student_ids), 0) > 0 THEN
            v_ids := ARRAY(
                SELECT DISTINCT x
                FROM unnest(v_ids || p_student_ids) AS x
                WHERE x IS NOT NULL
            );
        END IF;
    ELSE
        v_ids := ARRAY(
            SELECT DISTINCT x
            FROM unnest(COALESCE(p_student_ids, '{}'::uuid[])) AS x
            WHERE x IS NOT NULL
        );
    END IF;

    IF COALESCE(cardinality(v_ids), 0) = 0 THEN
        RAISE EXCEPTION 'GROUP_MEMBERS_REQUIRED' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM unnest(v_ids) selected(id)
        LEFT JOIN public.students s
          ON s.id = selected.id
         AND s.teacher_id = v_uid
         AND s.deleted_at IS NULL
        WHERE s.id IS NULL
    ) THEN
        RAISE EXCEPTION 'INVALID_GROUP_MEMBER' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_org_id IS NULL THEN
        SELECT s.organization_id INTO v_org_id
        FROM public.students s
        WHERE s.id = ANY(v_ids)
          AND s.teacher_id = v_uid
        ORDER BY s.created_at
        LIMIT 1;
    END IF;

    INSERT INTO public.teacher_chat_groups (
        teacher_id, organization_id, source_group_id, name, description, posting_policy
    )
    VALUES (
        v_uid, v_org_id, p_source_group_id, trim(p_name),
        NULLIF(trim(COALESCE(p_description, '')), ''), p_posting_policy
    )
    RETURNING id INTO v_group_id;

    FOREACH v_student_id IN ARRAY v_ids LOOP
        SELECT fs.id, fs.student_user_id
          INTO v_family_student_id, v_student_user_id
        FROM public.student_teacher_links stl
        JOIN public.family_students fs ON fs.id = stl.family_student_id
        WHERE stl.teacher_student_id = v_student_id
          AND stl.teacher_id = v_uid
          AND stl.status = 'active'
          AND fs.status = 'active'
        ORDER BY stl.verified_at DESC NULLS LAST, stl.created_at DESC
        LIMIT 1;

        INSERT INTO public.teacher_chat_group_members (
            group_id, teacher_id, student_id, family_student_id, student_user_id, added_by
        )
        VALUES (
            v_group_id, v_uid, v_student_id, v_family_student_id, v_student_user_id, v_uid
        );
        v_family_student_id := NULL;
        v_student_user_id := NULL;
    END LOOP;

    RETURN v_group_id;
END;
$function$;

CREATE OR REPLACE FUNCTION public.get_teacher_chat_groups()
RETURNS TABLE (
    group_id uuid, name text, description text, posting_policy text,
    member_count bigint, last_message_preview text, last_message_at timestamptz,
    source_group_id uuid, is_archived boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege'; END IF;
    RETURN QUERY
    SELECT g.id, g.name, g.description, g.posting_policy,
           (SELECT count(*) FROM public.teacher_chat_group_members m WHERE m.group_id = g.id AND m.status = 'ACTIVE'),
           (SELECT msg.body FROM public.teacher_chat_group_messages msg WHERE msg.group_id = g.id ORDER BY msg.created_at DESC LIMIT 1),
           g.last_message_at, g.source_group_id, g.is_archived
    FROM public.teacher_chat_groups g
    WHERE g.teacher_id = v_uid
      AND g.is_archived = false
    ORDER BY g.last_message_at DESC NULLS LAST, g.updated_at DESC;
END;
$function$;

CREATE OR REPLACE FUNCTION public.get_student_chat_groups()
RETURNS TABLE (
    group_id uuid, name text, description text, teacher_id uuid, posting_policy text,
    member_count bigint, last_message_preview text, last_message_at timestamptz,
    last_read_at timestamptz
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege'; END IF;
    RETURN QUERY
    SELECT g.id, g.name, g.description, g.teacher_id, g.posting_policy,
           (SELECT count(*) FROM public.teacher_chat_group_members all_m WHERE all_m.group_id = g.id AND all_m.status = 'ACTIVE'),
           (SELECT msg.body FROM public.teacher_chat_group_messages msg WHERE msg.group_id = g.id ORDER BY msg.created_at DESC LIMIT 1),
           g.last_message_at, mine.last_read_at
    FROM public.teacher_chat_group_members mine
    JOIN public.teacher_chat_groups g ON g.id = mine.group_id
    JOIN public.family_students fs ON fs.id = mine.family_student_id
    WHERE mine.student_user_id = v_uid
      AND mine.status = 'ACTIVE'
      AND fs.student_user_id = v_uid
      AND fs.status = 'active'
      AND g.is_archived = false
    ORDER BY g.last_message_at DESC NULLS LAST, g.updated_at DESC;
END;
$function$;

CREATE OR REPLACE FUNCTION public.get_teacher_chat_group_members(p_group_id uuid)
RETURNS TABLE (
    student_id uuid, student_name text, student_code text,
    has_family_account boolean, status text, joined_at timestamptz
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL OR NOT private.is_teacher_for_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;
    RETURN QUERY
    SELECT s.id, s.full_name, s.student_code, (m.student_user_id IS NOT NULL),
           m.status, m.joined_at
    FROM public.teacher_chat_group_members m
    JOIN public.students s ON s.id = m.student_id
    WHERE m.group_id = p_group_id
    ORDER BY s.full_name;
END;
$function$;

CREATE OR REPLACE FUNCTION public.manage_teacher_chat_group_member(
    p_group_id uuid, p_student_id uuid, p_action text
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
    IF v_uid IS NULL OR NOT private.is_teacher_for_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF p_action = 'REMOVE' THEN
        UPDATE public.teacher_chat_group_members
           SET status = 'REMOVED', left_at = now(), student_user_id = NULL
         WHERE group_id = p_group_id AND student_id = p_student_id;
        RETURN;
    ELSIF p_action <> 'ADD' THEN
        RAISE EXCEPTION 'INVALID_MEMBER_ACTION' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM public.teacher_chat_group_members m
        JOIN public.teacher_chat_groups g ON g.id = m.group_id
        WHERE m.group_id = p_group_id AND m.teacher_id = g.teacher_id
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

CREATE OR REPLACE FUNCTION public.get_teacher_chat_group_messages(
    p_group_id uuid, p_limit integer DEFAULT 100, p_before timestamptz DEFAULT NULL
)
RETURNS TABLE (
    message_id uuid, group_id uuid, sender_user_id uuid, sender_role text,
    sender_student_id uuid, sender_name text, body text, message_type text, created_at timestamptz
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL OR NOT private.can_access_teacher_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;
    RETURN QUERY
    SELECT msg.id, msg.group_id, msg.sender_user_id, msg.sender_role, msg.sender_student_id,
           CASE WHEN msg.sender_role = 'TEACHER' THEN COALESCE(t.full_name, 'المدرس')
                ELSE COALESCE(s.full_name, fs.display_name, 'طالب') END,
           msg.body, msg.message_type, msg.created_at
    FROM public.teacher_chat_group_messages msg
    LEFT JOIN public.teachers t ON t.id = msg.sender_user_id
    LEFT JOIN public.students s ON s.id = msg.sender_student_id
    LEFT JOIN public.teacher_chat_group_members m
      ON m.group_id = msg.group_id AND m.student_id = msg.sender_student_id
    LEFT JOIN public.family_students fs ON fs.id = m.family_student_id
    WHERE msg.group_id = p_group_id
      AND (p_before IS NULL OR msg.created_at < p_before)
    ORDER BY msg.created_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 100), 1), 100);
END;
$function$;

CREATE OR REPLACE FUNCTION public.send_teacher_chat_group_message(
    p_group_id uuid, p_body text, p_client_request_id uuid,
    p_message_type text DEFAULT 'text'
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_group public.teacher_chat_groups%ROWTYPE;
    v_member public.teacher_chat_group_members%ROWTYPE;
    v_message_id uuid;
    v_existing public.teacher_chat_group_messages%ROWTYPE;
    v_sender_role text;
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege'; END IF;
    IF p_client_request_id IS NULL THEN RAISE EXCEPTION 'CLIENT_REQUEST_ID_REQUIRED' USING ERRCODE = 'invalid_parameter_value'; END IF;
    IF char_length(trim(COALESCE(p_body, ''))) NOT BETWEEN 1 AND 4000 THEN
        RAISE EXCEPTION 'MESSAGE_BODY_INVALID' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF COALESCE(p_message_type, 'text') NOT IN ('text') THEN
        RAISE EXCEPTION 'MESSAGE_TYPE_UNSUPPORTED' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT * INTO v_group
    FROM public.teacher_chat_groups
    WHERE id = p_group_id AND is_archived = false
    FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'GROUP_NOT_FOUND' USING ERRCODE = 'no_data_found'; END IF;

    IF private.is_teacher_for_chat_group(p_group_id, v_uid) THEN
        v_sender_role := 'TEACHER';
    ELSE
        SELECT * INTO v_member
        FROM public.teacher_chat_group_members
        WHERE group_id = p_group_id AND student_user_id = v_uid AND status = 'ACTIVE'
        LIMIT 1;
        IF NOT FOUND THEN RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege'; END IF;
        IF v_group.posting_policy = 'TEACHER_ONLY' THEN
            RAISE EXCEPTION 'GROUP_READ_ONLY' USING ERRCODE = 'insufficient_privilege';
        END IF;
        v_sender_role := 'STUDENT';
    END IF;

    SELECT * INTO v_existing
    FROM public.teacher_chat_group_messages
    WHERE group_id = p_group_id
      AND sender_user_id = v_uid
      AND client_request_id = p_client_request_id;
    IF FOUND THEN RETURN v_existing.id; END IF;

    INSERT INTO public.teacher_chat_group_messages (
        group_id, sender_user_id, sender_role, sender_student_id,
        message_type, body, client_request_id
    )
    VALUES (
        p_group_id, v_uid, v_sender_role,
        CASE WHEN v_sender_role = 'STUDENT' THEN v_member.student_id ELSE NULL END,
        'text', trim(p_body), p_client_request_id
    )
    RETURNING id INTO v_message_id;

    UPDATE public.teacher_chat_groups
       SET last_message_at = now(), updated_at = now()
     WHERE id = p_group_id;

    IF v_sender_role = 'TEACHER' THEN
        BEGIN
            PERFORM public.enqueue_family_notification_for_recipient(
                m.student_user_id,
                m.family_student_id,
                v_group.teacher_id,
                m.student_id,
                'FAMILY_MESSAGE_RECEIVED',
                v_group.name,
                left(trim(p_body), 140),
                jsonb_build_object(
                    'recipient_role', 'STUDENT',
                    'destination', 'CHAT_GROUP',
                    'group_id', p_group_id,
                    'message_id', v_message_id
                ),
                'teacher_chat_group_messages',
                v_message_id
            )
            FROM public.teacher_chat_group_members m
            WHERE m.group_id = p_group_id
              AND m.status = 'ACTIVE'
              AND m.student_user_id IS NOT NULL
              AND m.student_user_id <> v_uid;
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING 'Student group chat notification enqueue skipped for message %: %', v_message_id, SQLERRM;
        END;
    ELSE
        BEGIN
            PERFORM public.enqueue_family_notification_for_recipient(
                v_group.teacher_id,
                v_member.family_student_id,
                v_group.teacher_id,
                v_member.student_id,
                'FAMILY_MESSAGE_RECEIVED',
                v_group.name,
                'رسالة جديدة من طالب في المجموعة.',
                jsonb_build_object(
                    'recipient_role', 'TEACHER',
                    'destination', 'TEACHER_MESSAGES',
                    'group_id', p_group_id,
                    'message_id', v_message_id
                ),
                'teacher_chat_group_messages',
                v_message_id
            );
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING 'Teacher group chat notification enqueue skipped for message %: %', v_message_id, SQLERRM;
        END;
    END IF;

    RETURN v_message_id;
END;
$function$;

CREATE OR REPLACE FUNCTION public.mark_teacher_chat_group_read(p_group_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = 'public', 'pg_temp'
AS $function$
DECLARE v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege'; END IF;
    UPDATE public.teacher_chat_group_members
       SET last_read_at = now()
     WHERE group_id = p_group_id
       AND student_user_id = v_uid
       AND status = 'ACTIVE';
    IF NOT FOUND AND NOT private.is_teacher_for_chat_group(p_group_id, v_uid) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;
END;
$function$;

REVOKE ALL ON FUNCTION public.create_teacher_chat_group(text, text, uuid[], uuid, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_groups() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_student_chat_groups() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_members(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.manage_teacher_chat_group_member(uuid, uuid, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_teacher_chat_group_messages(uuid, integer, timestamptz) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.send_teacher_chat_group_message(uuid, text, uuid, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.mark_teacher_chat_group_read(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.create_teacher_chat_group(text, text, uuid[], uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_groups() TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_student_chat_groups() TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_members(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.manage_teacher_chat_group_member(uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_teacher_chat_group_messages(uuid, integer, timestamptz) TO authenticated;
GRANT EXECUTE ON FUNCTION public.send_teacher_chat_group_message(uuid, text, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.mark_teacher_chat_group_read(uuid) TO authenticated;

DO $publication$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime')
       AND NOT EXISTS (
           SELECT 1 FROM pg_publication_tables
           WHERE pubname = 'supabase_realtime'
             AND schemaname = 'public'
             AND tablename = 'teacher_chat_group_messages'
       ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.teacher_chat_group_messages;
    END IF;
END;
$publication$;
