-- Student messaging authorization is based on the verified active teacher invitation link.
-- Guardian consent metadata is no longer used as an access gate; explicit safety blocks remain.

-- Backfill existing active student channels without inventing guardian consent.
UPDATE public.family_message_threads st
SET student_participant_id = fs.student_user_id,
    allow_student_participation = (
        fs.student_user_id IS NOT NULL
        AND EXISTS (
            SELECT 1
            FROM public.student_teacher_links stl
            JOIN public.students s
              ON s.id = stl.teacher_student_id
             AND s.teacher_id = stl.teacher_id
             AND s.deleted_at IS NULL
            WHERE stl.family_student_id = st.family_student_id
              AND stl.teacher_id = st.teacher_id
              AND stl.teacher_student_id = st.teacher_student_id
              AND stl.status = 'active'
        )
        AND NOT EXISTS (
            SELECT 1
            FROM public.family_message_thread_blocks b
            JOIN public.family_message_threads blocked_thread
              ON blocked_thread.id = b.thread_id
            WHERE b.revoked_at IS NULL
              AND blocked_thread.family_student_id = st.family_student_id
              AND blocked_thread.teacher_student_id = st.teacher_student_id
              AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
        )
    ),
    student_participation_consent_at = NULL,
    student_participation_consented_by = NULL,
    student_participation_consent_version = NULL,
    updated_at = now()
FROM public.family_students fs
WHERE st.family_student_id = fs.id
  AND st.recipient_type = 'STUDENT';

CREATE OR REPLACE FUNCTION public.block_family_message_thread(p_thread_id uuid, p_reason text DEFAULT 'SAFETY_CONCERN'::text)
 RETURNS boolean
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
    v_student_thread_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT *
      INTO v_thread
    FROM public.family_message_threads
    WHERE id = p_thread_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'THREAD_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    IF v_thread.recipient_type = 'PARENT' THEN
        IF NOT public.is_parent_of_family_student(v_thread.family_student_id) THEN
            RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
        END IF;
    ELSIF v_thread.recipient_type = 'STUDENT' THEN
        IF v_thread.student_participant_id <> v_uid
           OR NOT public.is_student_user_of_family_student(v_thread.family_student_id)
           OR NOT EXISTS (
               SELECT 1
               FROM public.student_teacher_links stl
               WHERE stl.family_student_id = v_thread.family_student_id
                 AND stl.teacher_id = v_thread.teacher_id
                 AND stl.teacher_student_id = v_thread.teacher_student_id
                 AND stl.status = 'active'
           ) THEN
            RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
        END IF;
    ELSE
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    INSERT INTO public.family_message_thread_blocks(thread_id, blocked_by_user_id, reason)
    VALUES (
        p_thread_id,
        v_uid,
        left(regexp_replace(COALESCE(p_reason, 'SAFETY_CONCERN'), '[[:cntrl:]]', ' ', 'g'), 120)
    )
    ON CONFLICT (thread_id) WHERE revoked_at IS NULL DO NOTHING;

    UPDATE public.family_message_threads
    SET status = 'closed',
        allow_student_participation = CASE WHEN recipient_type = 'STUDENT' THEN false ELSE allow_student_participation END,
        student_participation_consent_at = NULL,
        student_participation_consented_by = NULL,
        student_participation_consent_version = NULL,
        updated_at = now()
    WHERE id = p_thread_id;

    IF v_thread.recipient_type = 'PARENT' THEN
        SELECT fmt.id
          INTO v_student_thread_id
        FROM public.family_message_threads fmt
        WHERE fmt.family_student_id = v_thread.family_student_id
          AND fmt.teacher_student_id = v_thread.teacher_student_id
          AND fmt.recipient_type = 'STUDENT'
        FOR UPDATE;

        IF v_student_thread_id IS NOT NULL THEN
            INSERT INTO public.family_message_thread_blocks(thread_id, blocked_by_user_id, reason)
            VALUES (
                v_student_thread_id,
                v_uid,
                left(regexp_replace(COALESCE(p_reason, 'SAFETY_CONCERN'), '[[:cntrl:]]', ' ', 'g'), 120)
            )
            ON CONFLICT (thread_id) WHERE revoked_at IS NULL DO NOTHING;

            UPDATE public.family_message_threads
            SET status = 'closed',
                allow_student_participation = false,
                student_participation_consent_at = NULL,
                student_participation_consented_by = NULL,
                student_participation_consent_version = NULL,
                updated_at = now()
            WHERE id = v_student_thread_id;
        END IF;
    END IF;

    RETURN true;
END;
$function$

CREATE OR REPLACE FUNCTION public.can_access_family_message_thread(p_thread_id uuid)
 RETURNS boolean
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
BEGIN
    IF v_uid IS NULL THEN
        RETURN false;
    END IF;

    SELECT *
      INTO v_thread
    FROM public.family_message_threads fmt
    WHERE fmt.id = p_thread_id;

    IF NOT FOUND THEN
        RETURN false;
    END IF;

    IF public.is_teacher_for_student_record(v_thread.teacher_id, v_thread.organization_id) THEN
        RETURN true;
    END IF;

    IF v_thread.recipient_type = 'PARENT' THEN
        RETURN public.is_parent_of_family_student(v_thread.family_student_id);
    END IF;

    IF v_thread.recipient_type = 'STUDENT' THEN
        RETURN v_thread.student_participant_id = v_uid
           AND v_thread.allow_student_participation
           AND public.is_student_user_of_family_student(v_thread.family_student_id)
           AND EXISTS (
               SELECT 1
               FROM public.student_teacher_links stl
               WHERE stl.family_student_id = v_thread.family_student_id
                 AND stl.teacher_id = v_thread.teacher_id
                 AND stl.teacher_student_id = v_thread.teacher_student_id
                 AND stl.status = 'active'
           )
           AND NOT EXISTS (
               SELECT 1
               FROM public.family_message_thread_blocks b
               JOIN public.family_message_threads blocked_thread
                 ON blocked_thread.id = b.thread_id
               WHERE b.revoked_at IS NULL
                 AND blocked_thread.family_student_id = v_thread.family_student_id
                 AND blocked_thread.teacher_student_id = v_thread.teacher_student_id
                 AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
           );
    END IF;

    RETURN false;
END;
$function$

CREATE OR REPLACE FUNCTION public.create_family_message_thread(p_family_student_id uuid, p_teacher_id uuid, p_allow_student_participation boolean DEFAULT false)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_is_parent boolean;
    v_is_student boolean;
    v_link record;
    v_parent_thread_id uuid;
    v_student_thread_id uuid;
    v_parent_participant_id uuid;
    v_student_chat_available boolean;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    v_is_parent := public.is_parent_of_family_student(p_family_student_id);
    v_is_student := public.is_student_user_of_family_student(p_family_student_id);

    IF NOT v_is_parent AND NOT v_is_student THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT stl.teacher_student_id, stl.organization_id, fs.student_user_id
      INTO v_link
    FROM public.student_teacher_links stl
    JOIN public.family_students fs
      ON fs.id = stl.family_student_id
     AND fs.status = 'active'
    JOIN public.students s
      ON s.id = stl.teacher_student_id
     AND s.teacher_id = stl.teacher_id
     AND s.deleted_at IS NULL
    WHERE stl.family_student_id = p_family_student_id
      AND stl.teacher_id = p_teacher_id
      AND stl.status = 'active'
    LIMIT 1;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'no_data_found';
    END IF;

    SELECT psl.parent_id
      INTO v_parent_participant_id
    FROM public.parent_student_links psl
    WHERE psl.family_student_id = p_family_student_id
      AND psl.status = 'active'
    ORDER BY psl.is_primary DESC, psl.created_at ASC
    LIMIT 1;

    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type
    )
    VALUES (
        p_family_student_id, p_teacher_id, v_link.teacher_student_id,
        v_link.organization_id,
        v_parent_participant_id, v_link.student_user_id, 'PARENT'
    )
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO NOTHING;

    SELECT fmt.id
      INTO v_parent_thread_id
    FROM public.family_message_threads fmt
    WHERE fmt.family_student_id = p_family_student_id
      AND fmt.teacher_id = p_teacher_id
      AND fmt.teacher_student_id = v_link.teacher_student_id
      AND fmt.recipient_type = 'PARENT'
    FOR UPDATE;

    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type,
        allow_student_participation,
        student_participation_consent_at,
        student_participation_consented_by,
        student_participation_consent_version
    )
    VALUES (
        p_family_student_id, p_teacher_id, v_link.teacher_student_id,
        v_link.organization_id,
        v_parent_participant_id, v_link.student_user_id, 'STUDENT',
        (
            v_link.student_user_id IS NOT NULL
            AND NOT EXISTS (
                SELECT 1
                FROM public.family_message_thread_blocks b
                JOIN public.family_message_threads blocked_thread
                  ON blocked_thread.id = b.thread_id
                WHERE b.revoked_at IS NULL
                  AND blocked_thread.family_student_id = p_family_student_id
                  AND blocked_thread.teacher_student_id = v_link.teacher_student_id
                  AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
            )
        ),
        NULL, NULL, NULL
    )
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO NOTHING;

    SELECT fmt.id
      INTO v_student_thread_id
    FROM public.family_message_threads fmt
    WHERE fmt.family_student_id = p_family_student_id
      AND fmt.teacher_id = p_teacher_id
      AND fmt.teacher_student_id = v_link.teacher_student_id
      AND fmt.recipient_type = 'STUDENT'
    FOR UPDATE;

    IF v_is_parent THEN
        IF EXISTS (
            SELECT 1
            FROM public.family_message_thread_blocks b
            WHERE b.thread_id = v_parent_thread_id
              AND b.revoked_at IS NULL
        ) THEN
            RAISE EXCEPTION 'THREAD_BLOCKED' USING ERRCODE = 'check_violation';
        END IF;

        UPDATE public.family_message_threads
        SET parent_participant_id = v_uid,
            student_participant_id = v_link.student_user_id,
            updated_at = now()
        WHERE id = v_parent_thread_id;

        RETURN v_parent_thread_id;
    END IF;

    IF v_link.student_user_id IS DISTINCT FROM v_uid
       OR NOT public.is_student_user_of_family_student(p_family_student_id) THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.family_message_thread_blocks b
        WHERE b.thread_id IN (v_parent_thread_id, v_student_thread_id)
          AND b.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION 'THREAD_BLOCKED' USING ERRCODE = 'check_violation';
    END IF;

    v_student_chat_available := true;

    UPDATE public.family_message_threads
    SET parent_participant_id = v_parent_participant_id,
        student_participant_id = v_uid,
        allow_student_participation = v_student_chat_available,
        student_participation_consent_at = NULL,
        student_participation_consented_by = NULL,
        student_participation_consent_version = NULL,
        updated_at = now()
    WHERE id = v_student_thread_id;

    RETURN v_student_thread_id;
END;
$function$

CREATE OR REPLACE FUNCTION public.ensure_family_message_thread_for_active_link()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
DECLARE
    v_student_user_id uuid;
    v_parent_id uuid;
    v_parent_thread_id uuid;
    v_student_thread_id uuid;
    v_student_chat_available boolean;
BEGIN
    IF NEW.status = 'active'
       AND EXISTS (
           SELECT 1
           FROM public.family_students fs
           WHERE fs.id = NEW.family_student_id
             AND fs.status = 'active'
       )
       AND EXISTS (
           SELECT 1
           FROM public.students s
           WHERE s.id = NEW.teacher_student_id
             AND s.teacher_id = NEW.teacher_id
             AND s.deleted_at IS NULL
       ) THEN

        SELECT fs.student_user_id
          INTO v_student_user_id
        FROM public.family_students fs
        WHERE fs.id = NEW.family_student_id;

        SELECT psl.parent_id
          INTO v_parent_id
        FROM public.parent_student_links psl
        WHERE psl.family_student_id = NEW.family_student_id
          AND psl.status = 'active'
        ORDER BY psl.is_primary DESC, psl.created_at ASC
        LIMIT 1;

        INSERT INTO public.family_message_threads (
            family_student_id, teacher_id, teacher_student_id, organization_id,
            parent_participant_id, student_participant_id, recipient_type
        )
        VALUES (
            NEW.family_student_id, NEW.teacher_id, NEW.teacher_student_id, NEW.organization_id,
            v_parent_id, v_student_user_id, 'PARENT'
        )
        ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
        DO UPDATE SET
            parent_participant_id = COALESCE(
                public.family_message_threads.parent_participant_id,
                EXCLUDED.parent_participant_id
            ),
            student_participant_id = EXCLUDED.student_participant_id,
            updated_at = now();

        SELECT fmt.id
          INTO v_parent_thread_id
        FROM public.family_message_threads fmt
        WHERE fmt.family_student_id = NEW.family_student_id
          AND fmt.teacher_id = NEW.teacher_id
          AND fmt.teacher_student_id = NEW.teacher_student_id
          AND fmt.recipient_type = 'PARENT';

        SELECT fmt.id
          INTO v_student_thread_id
        FROM public.family_message_threads fmt
        WHERE fmt.family_student_id = NEW.family_student_id
          AND fmt.teacher_id = NEW.teacher_id
          AND fmt.teacher_student_id = NEW.teacher_student_id
          AND fmt.recipient_type = 'STUDENT';

        v_student_chat_available := v_student_user_id IS NOT NULL
            AND NOT EXISTS (
                SELECT 1
                FROM public.family_message_thread_blocks b
                JOIN public.family_message_threads blocked_thread
                  ON blocked_thread.id = b.thread_id
                WHERE b.revoked_at IS NULL
                  AND blocked_thread.family_student_id = NEW.family_student_id
                  AND blocked_thread.teacher_student_id = NEW.teacher_student_id
                  AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
            );

        INSERT INTO public.family_message_threads (
            family_student_id, teacher_id, teacher_student_id, organization_id,
            parent_participant_id, student_participant_id, recipient_type,
            allow_student_participation,
            student_participation_consent_at,
            student_participation_consented_by,
            student_participation_consent_version
        )
        VALUES (
            NEW.family_student_id, NEW.teacher_id, NEW.teacher_student_id, NEW.organization_id,
            v_parent_id, v_student_user_id, 'STUDENT',
            v_student_chat_available, NULL, NULL, NULL
        )
        ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
        DO UPDATE SET
            parent_participant_id = COALESCE(
                public.family_message_threads.parent_participant_id,
                EXCLUDED.parent_participant_id
            ),
            student_participant_id = EXCLUDED.student_participant_id,
            allow_student_participation = v_student_chat_available,
            student_participation_consent_at = NULL,
            student_participation_consented_by = NULL,
            student_participation_consent_version = NULL,
            updated_at = now();
    END IF;

    RETURN NEW;
END;
$function$

CREATE OR REPLACE FUNCTION public.get_student_contact_threads()
 RETURNS TABLE(thread_id uuid, family_student_id uuid, teacher_id uuid, teacher_student_id uuid, teacher_name text, subject_name text, status text, last_message_preview text, last_message_at timestamp with time zone, allow_student_participation boolean)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
DECLARE
    v_fs_id uuid := public.require_bound_student_id();
BEGIN
    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type
    )
    SELECT
        stl.family_student_id, stl.teacher_id, stl.teacher_student_id, stl.organization_id,
        parent_link.parent_id, fs.student_user_id, 'PARENT'
    FROM public.student_teacher_links stl
    JOIN public.family_students fs
      ON fs.id = stl.family_student_id
     AND fs.status = 'active'
    JOIN public.students s
      ON s.id = stl.teacher_student_id
     AND s.teacher_id = stl.teacher_id
     AND s.deleted_at IS NULL
    LEFT JOIN LATERAL (
        SELECT psl.parent_id
        FROM public.parent_student_links psl
        WHERE psl.family_student_id = fs.id
          AND psl.status = 'active'
        ORDER BY psl.is_primary DESC, psl.created_at ASC
        LIMIT 1
    ) parent_link ON true
    WHERE stl.family_student_id = v_fs_id
      AND stl.status = 'active'
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO UPDATE SET
        parent_participant_id = COALESCE(
            public.family_message_threads.parent_participant_id,
            EXCLUDED.parent_participant_id
        ),
        student_participant_id = EXCLUDED.student_participant_id,
        updated_at = now();

    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type,
        allow_student_participation,
        student_participation_consent_at,
        student_participation_consented_by,
        student_participation_consent_version
    )
    SELECT
        p.family_student_id, p.teacher_id, p.teacher_student_id, p.organization_id,
        p.parent_participant_id, fs.student_user_id, 'STUDENT',
        (
            fs.student_user_id IS NOT NULL
            AND NOT EXISTS (
                SELECT 1
                FROM public.family_message_thread_blocks b
                JOIN public.family_message_threads blocked_thread
                  ON blocked_thread.id = b.thread_id
                WHERE b.revoked_at IS NULL
                  AND blocked_thread.family_student_id = p.family_student_id
                  AND blocked_thread.teacher_student_id = p.teacher_student_id
                  AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
            )
        ),
        NULL, NULL, NULL
    FROM public.family_message_threads p
    JOIN public.family_students fs ON fs.id = p.family_student_id
    WHERE p.family_student_id = v_fs_id
      AND p.recipient_type = 'PARENT'
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO UPDATE SET
        parent_participant_id = COALESCE(
            public.family_message_threads.parent_participant_id,
            EXCLUDED.parent_participant_id
        ),
        student_participant_id = EXCLUDED.student_participant_id,
        allow_student_participation = EXCLUDED.allow_student_participation,
        student_participation_consent_at = NULL,
        student_participation_consented_by = NULL,
        student_participation_consent_version = NULL,
        updated_at = now();

    RETURN QUERY
    SELECT
        fmt.id,
        fmt.family_student_id,
        fmt.teacher_id,
        fmt.teacher_student_id,
        t.full_name,
        t.subject,
        fmt.status,
        CASE
            WHEN fmt.allow_student_participation
             AND NOT EXISTS (
                 SELECT 1
                 FROM public.family_message_thread_blocks b
                 JOIN public.family_message_threads blocked_thread
                   ON blocked_thread.id = b.thread_id
                 WHERE b.revoked_at IS NULL
                   AND blocked_thread.family_student_id = fmt.family_student_id
                   AND blocked_thread.teacher_student_id = fmt.teacher_student_id
                   AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
             )
            THEN (
                SELECT fm.body
                FROM public.family_messages fm
                WHERE fm.thread_id = fmt.id
                  AND fm.status <> 'deleted'
                ORDER BY fm.created_at DESC
                LIMIT 1
            )
            ELSE NULL
        END,
        fmt.last_message_at,
        (
            fmt.allow_student_participation
            AND NOT EXISTS (
                SELECT 1
                FROM public.family_message_thread_blocks b
                JOIN public.family_message_threads blocked_thread
                  ON blocked_thread.id = b.thread_id
                WHERE b.revoked_at IS NULL
                  AND blocked_thread.family_student_id = fmt.family_student_id
                  AND blocked_thread.teacher_student_id = fmt.teacher_student_id
                  AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
            )
        )
    FROM public.family_message_threads fmt
    JOIN public.family_students fs
      ON fs.id = fmt.family_student_id
     AND fs.status = 'active'
     AND fs.student_user_id = auth.uid()
    JOIN public.teachers t ON t.id = fmt.teacher_id
    JOIN public.student_teacher_links stl
      ON stl.family_student_id = fmt.family_student_id
     AND stl.teacher_id = fmt.teacher_id
     AND stl.teacher_student_id = fmt.teacher_student_id
     AND stl.status = 'active'
    WHERE fmt.family_student_id = v_fs_id
      AND fmt.student_participant_id = auth.uid()
      AND fmt.recipient_type = 'STUDENT'
    ORDER BY fmt.last_message_at DESC NULLS LAST, fmt.created_at DESC;
END;
$function$

CREATE OR REPLACE FUNCTION public.get_student_message_threads()
 RETURNS TABLE(thread_id uuid, family_student_id uuid, teacher_id uuid, teacher_student_id uuid, teacher_name text, subject_name text, status text, last_message_preview text, last_message_at timestamp with time zone)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_fs_id uuid := public.require_bound_student_id();
BEGIN
    RETURN QUERY
    SELECT
        fmt.id,
        fmt.family_student_id,
        fmt.teacher_id,
        fmt.teacher_student_id,
        t.full_name,
        t.subject,
        fmt.status,
        CASE
            WHEN fmt.allow_student_participation
             AND NOT EXISTS (
                 SELECT 1
                 FROM public.family_message_thread_blocks b
                 JOIN public.family_message_threads blocked_thread
                   ON blocked_thread.id = b.thread_id
                 WHERE b.revoked_at IS NULL
                   AND blocked_thread.family_student_id = fmt.family_student_id
                   AND blocked_thread.teacher_student_id = fmt.teacher_student_id
                   AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
             )
            THEN (
                SELECT fm.body
                FROM public.family_messages fm
                WHERE fm.thread_id = fmt.id
                  AND fm.status <> 'deleted'
                ORDER BY fm.created_at DESC
                LIMIT 1
            )
            ELSE NULL
        END,
        fmt.last_message_at
    FROM public.family_message_threads fmt
    JOIN public.student_teacher_links stl
      ON stl.family_student_id = fmt.family_student_id
     AND stl.teacher_id = fmt.teacher_id
     AND stl.teacher_student_id = fmt.teacher_student_id
     AND stl.status = 'active'
    WHERE fmt.family_student_id = v_fs_id
      AND fmt.recipient_type = 'STUDENT'
      AND fmt.student_participant_id = auth.uid()
      AND fmt.allow_student_participation
      AND NOT EXISTS (
          SELECT 1
          FROM public.family_message_thread_blocks b
          JOIN public.family_message_threads blocked_thread
            ON blocked_thread.id = b.thread_id
          WHERE b.revoked_at IS NULL
            AND blocked_thread.family_student_id = fmt.family_student_id
            AND blocked_thread.teacher_student_id = fmt.teacher_student_id
            AND blocked_thread.recipient_type IN ('PARENT', 'STUDENT')
      )
    ORDER BY fmt.last_message_at DESC NULLS LAST, fmt.created_at DESC;
END;
$function$
