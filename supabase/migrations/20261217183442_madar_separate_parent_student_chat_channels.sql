
-- Separate teacher conversations with the student and their guardian.
-- Legacy conversations become PARENT channels and retain their entire message history.
-- STUDENT channels are created empty; messages are never copied across channels.

ALTER TABLE public.family_message_threads
    ADD COLUMN IF NOT EXISTS recipient_type text NOT NULL DEFAULT 'PARENT';

ALTER TABLE public.family_message_threads
    DROP CONSTRAINT IF EXISTS family_message_threads_family_student_id_teacher_student_id_key;

DO $constraints$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.family_message_threads'::regclass AND conname='family_message_threads_recipient_type_check') THEN
        ALTER TABLE public.family_message_threads ADD CONSTRAINT family_message_threads_recipient_type_check CHECK (recipient_type IN ('PARENT','STUDENT'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.family_message_threads'::regclass AND conname='family_message_threads_student_teacher_recipient_key') THEN
        ALTER TABLE public.family_message_threads ADD CONSTRAINT family_message_threads_student_teacher_recipient_key UNIQUE (family_student_id,teacher_student_id,recipient_type);
    END IF;
END;
$constraints$;

UPDATE public.family_message_threads fmt
SET parent_participant_id=COALESCE(fmt.parent_participant_id,parent_link.parent_id),
    student_participant_id=fs.student_user_id
FROM public.family_students fs
LEFT JOIN LATERAL (
    SELECT psl.parent_id FROM public.parent_student_links psl
    WHERE psl.family_student_id=fs.id AND psl.status='active'
    ORDER BY psl.is_primary DESC,psl.created_at ASC LIMIT 1
) parent_link ON true
WHERE fmt.family_student_id=fs.id AND fmt.recipient_type='PARENT';

INSERT INTO public.family_message_threads (
    family_student_id,teacher_id,teacher_student_id,organization_id,
    parent_participant_id,student_participant_id,recipient_type
)
SELECT stl.family_student_id,stl.teacher_id,stl.teacher_student_id,stl.organization_id,
       parent_link.parent_id,fs.student_user_id,'PARENT'
FROM public.student_teacher_links stl
JOIN public.family_students fs ON fs.id=stl.family_student_id AND fs.status='active'
JOIN public.students s ON s.id=stl.teacher_student_id AND s.teacher_id=stl.teacher_id AND s.deleted_at IS NULL
LEFT JOIN LATERAL (
    SELECT psl.parent_id FROM public.parent_student_links psl
    WHERE psl.family_student_id=fs.id AND psl.status='active'
    ORDER BY psl.is_primary DESC,psl.created_at ASC LIMIT 1
) parent_link ON true
WHERE stl.status='active'
ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
DO UPDATE SET
    parent_participant_id=COALESCE(public.family_message_threads.parent_participant_id,EXCLUDED.parent_participant_id),
    student_participant_id=EXCLUDED.student_participant_id,
    updated_at=now();

INSERT INTO public.family_message_threads (
    family_student_id,teacher_id,teacher_student_id,organization_id,
    parent_participant_id,student_participant_id,recipient_type,
    allow_student_participation,status,
    student_participation_consent_at,student_participation_consented_by,
    student_participation_consent_version
)
SELECT p.family_student_id,p.teacher_id,p.teacher_student_id,p.organization_id,
       p.parent_participant_id,fs.student_user_id,'STUDENT',
       p.allow_student_participation,p.status,
       p.student_participation_consent_at,p.student_participation_consented_by,
       p.student_participation_consent_version
FROM public.family_message_threads p
JOIN public.family_students fs ON fs.id=p.family_student_id
WHERE p.recipient_type='PARENT'
ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
DO UPDATE SET
    parent_participant_id=COALESCE(public.family_message_threads.parent_participant_id,EXCLUDED.parent_participant_id),
    student_participant_id=EXCLUDED.student_participant_id,
    allow_student_participation=EXCLUDED.allow_student_participation,
    student_participation_consent_at=EXCLUDED.student_participation_consent_at,
    student_participation_consented_by=EXCLUDED.student_participation_consented_by,
    student_participation_consent_version=EXCLUDED.student_participation_consent_version,
    updated_at=now();

CREATE OR REPLACE FUNCTION public.ensure_family_message_thread_for_active_link()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
DECLARE
    v_student_user_id uuid;
    v_parent_id uuid;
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
            p.parent_participant_id, v_student_user_id, 'STUDENT',
            p.allow_student_participation,
            p.student_participation_consent_at,
            p.student_participation_consented_by,
            p.student_participation_consent_version
        FROM public.family_message_threads p
        WHERE p.family_student_id = NEW.family_student_id
          AND p.teacher_student_id = NEW.teacher_student_id
          AND p.recipient_type = 'PARENT'
        ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
        DO UPDATE SET
            parent_participant_id = COALESCE(
                public.family_message_threads.parent_participant_id,
                EXCLUDED.parent_participant_id
            ),
            student_participant_id = EXCLUDED.student_participant_id,
            allow_student_participation = EXCLUDED.allow_student_participation,
            student_participation_consent_at = EXCLUDED.student_participation_consent_at,
            student_participation_consented_by = EXCLUDED.student_participation_consented_by,
            student_participation_consent_version = EXCLUDED.student_participation_consent_version,
            updated_at = now();
    END IF;

    RETURN NEW;
END;
$function$


CREATE OR REPLACE FUNCTION public.sync_family_message_thread_parent_participant()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
DECLARE
    v_parent_id uuid;
BEGIN
    SELECT psl.parent_id
    INTO v_parent_id
    FROM public.parent_student_links psl
    WHERE psl.family_student_id = NEW.family_student_id
      AND psl.status = 'active'
    ORDER BY psl.is_primary DESC, psl.created_at ASC
    LIMIT 1;

    UPDATE public.family_message_threads fmt
       SET parent_participant_id = v_parent_id,
           updated_at = now()
     WHERE fmt.family_student_id = NEW.family_student_id;

    RETURN NEW;
END;
$function$


CREATE OR REPLACE FUNCTION public.sync_family_message_thread_student_participant()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
BEGIN
    UPDATE public.family_message_threads fmt
       SET student_participant_id = NEW.student_user_id,
           updated_at = now()
     WHERE fmt.family_student_id = NEW.id;

    RETURN NEW;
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
           AND v_thread.student_participation_consent_at IS NOT NULL
           AND v_thread.student_participation_consented_by IS NOT NULL
           AND public.is_student_user_of_family_student(v_thread.family_student_id);
    END IF;

    RETURN false;
END;
$function$


CREATE OR REPLACE FUNCTION public.get_parent_message_threads(p_family_student_id uuid DEFAULT NULL::uuid)
 RETURNS TABLE(thread_id uuid, family_student_id uuid, student_name text, teacher_id uuid, teacher_student_id uuid, teacher_name text, subject_name text, status text, last_message_preview text, last_message_at timestamp with time zone, allow_student_participation boolean)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := public.require_active_parent_id();
BEGIN
    IF p_family_student_id IS NOT NULL
       AND NOT public.is_parent_of_family_student(p_family_student_id) THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        fmt.id,
        fmt.family_student_id,
        fs.display_name,
        fmt.teacher_id,
        fmt.teacher_student_id,
        t.full_name,
        t.subject,
        fmt.status,
        (
            SELECT fm.body
            FROM public.family_messages fm
            WHERE fm.thread_id = fmt.id
              AND fm.status <> 'deleted'
            ORDER BY fm.created_at DESC
            LIMIT 1
        ),
        fmt.last_message_at,
        fmt.allow_student_participation
    FROM public.parent_student_links psl
    JOIN public.family_students fs
      ON fs.id = psl.family_student_id
     AND fs.status = 'active'
    JOIN public.family_message_threads fmt
      ON fmt.family_student_id = fs.id
     AND fmt.recipient_type = 'PARENT'
    JOIN public.teachers t ON t.id = fmt.teacher_id
    WHERE psl.parent_id = v_uid
      AND psl.status = 'active'
      AND (p_family_student_id IS NULL OR fmt.family_student_id = p_family_student_id)
    ORDER BY fmt.last_message_at DESC NULLS LAST, fmt.created_at DESC;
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
    -- Idempotently repair both typed channels for every active teacher link.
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
        p.allow_student_participation,
        p.student_participation_consent_at,
        p.student_participation_consented_by,
        p.student_participation_consent_version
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
        student_participation_consent_at = EXCLUDED.student_participation_consent_at,
        student_participation_consented_by = EXCLUDED.student_participation_consented_by,
        student_participation_consent_version = EXCLUDED.student_participation_consent_version,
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
             AND fmt.student_participation_consent_at IS NOT NULL
             AND fmt.student_participation_consented_by IS NOT NULL THEN (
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
        fmt.allow_student_participation
    FROM public.family_message_threads fmt
    JOIN public.teachers t ON t.id = fmt.teacher_id
    JOIN public.student_teacher_links stl
      ON stl.family_student_id = fmt.family_student_id
     AND stl.teacher_id = fmt.teacher_id
     AND stl.teacher_student_id = fmt.teacher_student_id
     AND stl.status = 'active'
    WHERE fmt.family_student_id = v_fs_id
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
        fmt.id, fmt.family_student_id, fmt.teacher_id, fmt.teacher_student_id,
        t.full_name, t.subject, fmt.status,
        (
            SELECT fm.body FROM public.family_messages fm
            WHERE fm.thread_id = fmt.id AND fm.status <> 'deleted'
            ORDER BY fm.created_at DESC LIMIT 1
        ),
        fmt.last_message_at
    FROM public.family_message_threads fmt
    JOIN public.teachers t ON t.id = fmt.teacher_id
    WHERE fmt.family_student_id = v_fs_id
      AND fmt.recipient_type = 'STUDENT'
      AND fmt.student_participant_id = auth.uid()
      AND fmt.allow_student_participation
      AND fmt.student_participation_consent_at IS NOT NULL
      AND fmt.student_participation_consented_by IS NOT NULL
    ORDER BY fmt.last_message_at DESC NULLS LAST, fmt.created_at DESC;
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
    v_consent_version constant text := 'madar-family-chat-consent-v1';
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    v_is_parent := public.is_parent_of_family_student(p_family_student_id);
    v_is_student := public.is_student_user_of_family_student(p_family_student_id);

    IF NOT v_is_parent AND NOT v_is_student THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT
        stl.teacher_student_id,
        stl.organization_id,
        fs.student_user_id
    INTO v_link
    FROM public.student_teacher_links stl
    JOIN public.family_students fs ON fs.id = stl.family_student_id
    JOIN public.students s
      ON s.id = stl.teacher_student_id
     AND s.teacher_id = stl.teacher_id
     AND s.deleted_at IS NULL
    WHERE stl.family_student_id = p_family_student_id
      AND stl.teacher_id = p_teacher_id
      AND stl.status = 'active'
      AND fs.status = 'active'
    LIMIT 1;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'NOT_LINKED' USING ERRCODE = 'no_data_found';
    END IF;

    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type
    )
    VALUES (
        p_family_student_id, p_teacher_id, v_link.teacher_student_id,
        v_link.organization_id,
        CASE WHEN v_is_parent THEN v_uid ELSE NULL END,
        v_link.student_user_id,
        'PARENT'
    )
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO NOTHING;

    SELECT fmt.id
    INTO v_parent_thread_id
    FROM public.family_message_threads fmt
    WHERE fmt.family_student_id = p_family_student_id
      AND fmt.teacher_student_id = v_link.teacher_student_id
      AND fmt.recipient_type = 'PARENT'
    FOR UPDATE;

    INSERT INTO public.family_message_threads (
        family_student_id, teacher_id, teacher_student_id, organization_id,
        parent_participant_id, student_participant_id, recipient_type
    )
    VALUES (
        p_family_student_id, p_teacher_id, v_link.teacher_student_id,
        v_link.organization_id,
        CASE WHEN v_is_parent THEN v_uid ELSE NULL END,
        v_link.student_user_id,
        'STUDENT'
    )
    ON CONFLICT ON CONSTRAINT family_message_threads_student_teacher_recipient_key
    DO NOTHING;

    SELECT fmt.id
    INTO v_student_thread_id
    FROM public.family_message_threads fmt
    WHERE fmt.family_student_id = p_family_student_id
      AND fmt.teacher_student_id = v_link.teacher_student_id
      AND fmt.recipient_type = 'STUDENT'
    FOR UPDATE;

    IF EXISTS (
        SELECT 1
        FROM public.family_message_thread_blocks b
        WHERE b.thread_id IN (v_parent_thread_id, v_student_thread_id)
          AND b.revoked_at IS NULL
          AND (
              (v_is_parent AND b.thread_id = v_parent_thread_id)
              OR (v_is_student AND b.thread_id = v_student_thread_id)
          )
    ) THEN
        RAISE EXCEPTION 'THREAD_BLOCKED' USING ERRCODE = 'check_violation';
    END IF;

    IF v_is_parent THEN
        IF COALESCE(p_allow_student_participation, false) THEN
            IF v_link.student_user_id IS NULL THEN
                RAISE EXCEPTION 'STUDENT_ACCOUNT_NOT_LINKED'
                    USING ERRCODE = 'check_violation';
            END IF;

            IF NOT EXISTS (
                SELECT 1
                FROM public.parent_student_links psl
                WHERE psl.parent_id = v_uid
                  AND psl.family_student_id = p_family_student_id
                  AND psl.status = 'active'
                  AND psl.can_manage_links = true
            ) THEN
                RAISE EXCEPTION 'GUARDIAN_PERMISSION_REQUIRED'
                    USING ERRCODE = 'insufficient_privilege';
            END IF;
        END IF;

        UPDATE public.family_message_threads
        SET parent_participant_id = v_uid,
            student_participant_id = v_link.student_user_id,
            allow_student_participation = COALESCE(p_allow_student_participation, false),
            student_participation_consent_at =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN now() ELSE NULL END,
            student_participation_consented_by =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN v_uid ELSE NULL END,
            student_participation_consent_version =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN v_consent_version ELSE NULL END,
            updated_at = now()
        WHERE id = v_parent_thread_id;

        UPDATE public.family_message_threads
        SET parent_participant_id = v_uid,
            student_participant_id = v_link.student_user_id,
            allow_student_participation = COALESCE(p_allow_student_participation, false),
            student_participation_consent_at =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN now() ELSE NULL END,
            student_participation_consented_by =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN v_uid ELSE NULL END,
            student_participation_consent_version =
                CASE WHEN COALESCE(p_allow_student_participation, false) THEN v_consent_version ELSE NULL END,
            updated_at = now()
        WHERE id = v_student_thread_id;

        INSERT INTO public.family_message_parent_consents (
            thread_id, family_student_id, parent_user_id, student_user_id, action, consent_version
        )
        VALUES (
            v_parent_thread_id, p_family_student_id, v_uid, v_link.student_user_id,
            CASE WHEN COALESCE(p_allow_student_participation, false) THEN 'GRANTED' ELSE 'REVOKED' END,
            v_consent_version
        );

        RETURN v_parent_thread_id;
    END IF;

    -- Student sessions can only resolve the STUDENT channel after guardian consent.
    IF NOT EXISTS (
        SELECT 1
        FROM public.family_message_threads guardian
        WHERE guardian.id = v_parent_thread_id
          AND guardian.recipient_type = 'PARENT'
          AND guardian.allow_student_participation
          AND guardian.student_participation_consent_at IS NOT NULL
          AND guardian.student_participation_consented_by IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'PARENT_APPROVAL_REQUIRED'
            USING ERRCODE = 'insufficient_privilege';
    END IF;

    UPDATE public.family_message_threads student_thread
    SET parent_participant_id = (
            SELECT guardian.parent_participant_id
            FROM public.family_message_threads guardian
            WHERE guardian.id = v_parent_thread_id
        ),
        student_participant_id = v_link.student_user_id,
        allow_student_participation = true,
        student_participation_consent_at = (
            SELECT guardian.student_participation_consent_at
            FROM public.family_message_threads guardian
            WHERE guardian.id = v_parent_thread_id
        ),
        student_participation_consented_by = (
            SELECT guardian.student_participation_consented_by
            FROM public.family_message_threads guardian
            WHERE guardian.id = v_parent_thread_id
        ),
        student_participation_consent_version = (
            SELECT guardian.student_participation_consent_version
            FROM public.family_message_threads guardian
            WHERE guardian.id = v_parent_thread_id
        ),
        updated_at = now()
    WHERE student_thread.id = v_student_thread_id;

    RETURN v_student_thread_id;
END;
$function$


DROP FUNCTION IF EXISTS public.get_teacher_message_threads(integer, integer);

CREATE OR REPLACE FUNCTION public.get_teacher_message_threads(p_limit integer DEFAULT 30, p_offset integer DEFAULT 0)
 RETURNS TABLE(thread_id uuid, family_student_id uuid, teacher_student_id uuid, student_name text, status text, last_message_preview text, last_message_at timestamp with time zone, recipient_type text, parent_participant_id uuid, student_participant_id uuid, allow_student_participation boolean)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_limit integer := LEAST(GREATEST(COALESCE(p_limit, 30), 1), 100);
    v_offset integer := GREATEST(COALESCE(p_offset, 0), 0);
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.teachers t WHERE t.id = v_uid) THEN
        RAISE EXCEPTION 'INVALID_ROLE' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        fmt.id,
        fmt.family_student_id,
        fmt.teacher_student_id,
        s.full_name,
        fmt.status,
        (
            SELECT fm.body
            FROM public.family_messages fm
            WHERE fm.thread_id = fmt.id
              AND fm.status <> 'deleted'
            ORDER BY fm.created_at DESC
            LIMIT 1
        ),
        fmt.last_message_at,
        fmt.recipient_type,
        fmt.parent_participant_id,
        fmt.student_participant_id,
        fmt.allow_student_participation
    FROM public.family_message_threads fmt
    JOIN public.students s
      ON s.id = fmt.teacher_student_id
     AND s.teacher_id = fmt.teacher_id
    WHERE public.is_teacher_for_student_record(fmt.teacher_id, fmt.organization_id)
    ORDER BY fmt.last_message_at DESC NULLS LAST, fmt.created_at DESC
    LIMIT v_limit OFFSET v_offset;
END;
$function$


CREATE OR REPLACE FUNCTION public.get_family_thread_messages(p_thread_id uuid, p_limit integer DEFAULT 50, p_offset integer DEFAULT 0)
 RETURNS TABLE(message_id uuid, thread_id uuid, sender_user_id uuid, sender_role text, message_type text, body text, attachment_path text, status text, read_at timestamp with time zone, created_at timestamp with time zone)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_limit integer := LEAST(GREATEST(COALESCE(p_limit, 50), 1), 100);
    v_offset integer := GREATEST(COALESCE(p_offset, 0), 0);
BEGIN
    IF auth.uid() IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF NOT public.can_access_family_message_thread(p_thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT
        fm.id, fm.thread_id, fm.sender_user_id, fm.sender_role,
        fm.message_type, fm.body, fm.attachment_path, fm.status,
        fm.read_at, fm.created_at
    FROM public.family_messages fm
    WHERE fm.thread_id = p_thread_id
      AND fm.status <> 'deleted'
    ORDER BY fm.created_at DESC
    LIMIT v_limit OFFSET v_offset;
END;
$function$


CREATE OR REPLACE FUNCTION public.get_family_thread_message_reactions(p_thread_id uuid)
 RETURNS TABLE(message_id uuid, reaction text, reaction_count integer, reacted_by_me boolean)
 LANGUAGE plpgsql
 STABLE SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF NOT public.can_access_family_message_thread(p_thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    RETURN QUERY
    SELECT fmr.message_id, fmr.reaction, count(*)::integer, bool_or(fmr.user_id = v_uid)
    FROM public.family_message_reactions fmr
    JOIN public.family_messages fm ON fm.id = fmr.message_id
    WHERE fm.thread_id = p_thread_id
      AND fm.status <> 'deleted'
    GROUP BY fmr.message_id, fmr.reaction
    ORDER BY fmr.message_id, fmr.reaction;
END;
$function$


CREATE OR REPLACE FUNCTION public.mark_family_thread_read(p_thread_id uuid)
 RETURNS integer
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_updated integer := 0;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF NOT public.can_access_family_message_thread(p_thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    UPDATE public.family_messages
       SET read_at = now(),
           status = 'read'
     WHERE thread_id = p_thread_id
       AND sender_user_id <> v_uid
       AND read_at IS NULL
       AND status <> 'deleted';

    GET DIAGNOSTICS v_updated = ROW_COUNT;
    RETURN v_updated;
END;
$function$


CREATE OR REPLACE FUNCTION public.mark_family_message_read(p_message_id uuid)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_msg public.family_messages%ROWTYPE;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT *
    INTO v_msg
    FROM public.family_messages
    WHERE id = p_message_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    IF NOT public.can_access_family_message_thread(v_msg.thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_msg.sender_user_id <> v_uid AND v_msg.read_at IS NULL THEN
        UPDATE public.family_messages
        SET read_at = now(), status = 'read'
        WHERE id = p_message_id;
    END IF;

    RETURN p_message_id;
END;
$function$


CREATE OR REPLACE FUNCTION public.toggle_family_message_reaction(p_message_id uuid, p_reaction text)
 RETURNS void
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread_id uuid;
    v_existing text;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_reaction NOT IN ('👍', '❤️', '😂', '😮', '😢', '👏') THEN
        RAISE EXCEPTION 'INVALID_REACTION' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT fm.thread_id
    INTO v_thread_id
    FROM public.family_messages fm
    WHERE fm.id = p_message_id
      AND fm.status <> 'deleted';

    IF NOT FOUND THEN
        RAISE EXCEPTION 'MESSAGE_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    IF NOT public.can_access_family_message_thread(v_thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT fmr.reaction
    INTO v_existing
    FROM public.family_message_reactions fmr
    WHERE fmr.message_id = p_message_id
      AND fmr.user_id = v_uid;

    IF v_existing = p_reaction THEN
        DELETE FROM public.family_message_reactions
        WHERE message_id = p_message_id
          AND user_id = v_uid;
    ELSE
        INSERT INTO public.family_message_reactions(message_id, user_id, reaction)
        VALUES (p_message_id, v_uid, p_reaction)
        ON CONFLICT (message_id, user_id)
        DO UPDATE SET reaction = EXCLUDED.reaction, created_at = now();
    END IF;
END;
$function$


CREATE OR REPLACE FUNCTION public.can_access_family_thread_storage(p_object_name text, p_require_open_for_upload boolean DEFAULT false)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
    SELECT EXISTS (
        SELECT 1
        FROM public.family_message_threads fmt
        WHERE fmt.id = public.try_parse_uuid(split_part(p_object_name, '/', 1))
          AND (NOT p_require_open_for_upload OR fmt.status = 'open')
          AND NOT EXISTS (
              SELECT 1
              FROM public.family_message_thread_blocks b
              WHERE b.thread_id = fmt.id
                AND b.revoked_at IS NULL
          )
          AND public.can_access_family_message_thread(fmt.id)
    );
$function$


CREATE OR REPLACE FUNCTION public.report_family_message_safety_concern(p_thread_id uuid, p_reason text DEFAULT 'OTHER'::text, p_message_id uuid DEFAULT NULL::uuid, p_details text DEFAULT NULL::text)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
    v_report_id uuid;
    v_reason text := upper(trim(COALESCE(p_reason, 'OTHER')));
    v_reported_user_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT * INTO v_thread
    FROM public.family_message_threads
    WHERE id = p_thread_id;

    IF NOT FOUND OR NOT public.can_access_family_message_thread(p_thread_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_reason NOT IN (
        'INAPPROPRIATE_CONTENT', 'UNWANTED_CONTACT', 'BULLYING',
        'PERSONAL_INFORMATION', 'SUSPICIOUS_LINK', 'OTHER'
    ) THEN
        RAISE EXCEPTION 'INVALID_REPORT_REASON' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF p_message_id IS NOT NULL AND NOT EXISTS (
        SELECT 1
        FROM public.family_messages fm
        WHERE fm.id = p_message_id
          AND fm.thread_id = p_thread_id
          AND fm.status <> 'deleted'
    ) THEN
        RAISE EXCEPTION 'MESSAGE_NOT_IN_THREAD' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    v_reported_user_id := CASE
        WHEN v_uid = v_thread.teacher_id THEN
            CASE WHEN v_thread.recipient_type = 'STUDENT'
                 THEN v_thread.student_participant_id
                 ELSE v_thread.parent_participant_id END
        ELSE v_thread.teacher_id
    END;

    INSERT INTO public.family_message_safety_reports(
        thread_id, message_id, reporter_user_id, reported_user_id, reason, details
    )
    VALUES (
        p_thread_id, p_message_id, v_uid, v_reported_user_id, v_reason,
        left(regexp_replace(COALESCE(p_details, ''), '[[:cntrl:]]', ' ', 'g'), 1000)
    )
    RETURNING id INTO v_report_id;

    RETURN v_report_id;
END;
$function$


CREATE OR REPLACE FUNCTION public.block_family_message_thread(p_thread_id uuid, p_reason text DEFAULT 'SAFETY_CONCERN'::text)
 RETURNS boolean
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    SELECT * INTO v_thread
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
        IF NOT (
            v_thread.student_participant_id = v_uid
            AND public.is_student_user_of_family_student(v_thread.family_student_id)
            AND v_thread.allow_student_participation
            AND v_thread.student_participation_consent_at IS NOT NULL
        ) THEN
            RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
        END IF;
    ELSE
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    INSERT INTO public.family_message_thread_blocks(thread_id, blocked_by_user_id, reason)
    VALUES (
        p_thread_id, v_uid,
        left(regexp_replace(COALESCE(p_reason, 'SAFETY_CONCERN'), '[[:cntrl:]]', ' ', 'g'), 120)
    )
    ON CONFLICT (thread_id) WHERE revoked_at IS NULL DO NOTHING;

    UPDATE public.family_message_threads
    SET status = 'closed',
        updated_at = now()
    WHERE id = p_thread_id;

    IF v_thread.recipient_type = 'PARENT' THEN
        UPDATE public.family_message_threads
        SET allow_student_participation = false,
            student_participation_consent_at = NULL,
            student_participation_consented_by = NULL,
            student_participation_consent_version = NULL,
            updated_at = now()
        WHERE family_student_id = v_thread.family_student_id
          AND teacher_student_id = v_thread.teacher_student_id
          AND recipient_type = 'STUDENT';

        INSERT INTO public.family_message_parent_consents(
            thread_id, family_student_id, parent_user_id, student_user_id, action, consent_version
        )
        VALUES (
            p_thread_id, v_thread.family_student_id, v_uid,
            v_thread.student_participant_id, 'REVOKED', 'madar-family-chat-safety-v1'
        );
    END IF;

    RETURN true;
END;
$function$


CREATE OR REPLACE FUNCTION public.send_family_message_idempotent(p_thread_id uuid, p_body text, p_client_request_id uuid, p_attachment_path text DEFAULT NULL::text)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
    v_existing public.family_messages%ROWTYPE;
    v_role text;
    v_msg_id uuid;
    v_created boolean := false;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF p_client_request_id IS NULL THEN
        RAISE EXCEPTION 'CLIENT_REQUEST_ID_REQUIRED' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF char_length(trim(COALESCE(p_body, ''))) = 0 THEN
        RAISE EXCEPTION 'NO_PERMISSION: Message body required' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT * INTO v_thread
    FROM public.family_message_threads
    WHERE id = p_thread_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    IF v_thread.status <> 'open' OR EXISTS (
        SELECT 1 FROM public.family_message_thread_blocks b
        WHERE b.thread_id = p_thread_id AND b.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION 'NO_PERMISSION: Thread is closed or blocked' USING ERRCODE = 'check_violation';
    END IF;

    IF v_thread.recipient_type = 'PARENT'
       AND public.is_parent_of_family_student(v_thread.family_student_id) THEN
        v_role := 'PARENT';
    ELSIF v_thread.recipient_type = 'STUDENT'
       AND v_thread.student_participant_id = v_uid
       AND public.is_student_user_of_family_student(v_thread.family_student_id)
       AND v_thread.allow_student_participation
       AND v_thread.student_participation_consent_at IS NOT NULL
       AND v_thread.student_participation_consented_by IS NOT NULL THEN
        v_role := 'STUDENT';
    ELSE
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_attachment_path IS NOT NULL THEN
        IF char_length(trim(p_attachment_path)) = 0
           OR p_attachment_path ~ '\.\.'
           OR p_attachment_path ~ '\\'
           OR p_attachment_path ~* '^[a-z]+://'
           OR left(p_attachment_path, 1) = '/'
           OR split_part(p_attachment_path, '/', 1) <> p_thread_id::text
           OR split_part(p_attachment_path, '/', 2) <> v_uid::text
           OR array_length(string_to_array(p_attachment_path, '/'), 1) <> 3
           OR char_length(split_part(p_attachment_path, '/', 3)) = 0 THEN
            RAISE EXCEPTION 'NO_PERMISSION: Invalid attachment path'
                USING ERRCODE = 'invalid_parameter_value';
        END IF;

        IF NOT EXISTS (
            SELECT 1 FROM storage.objects o
            WHERE o.bucket_id = 'family-message-attachments'
              AND o.name = p_attachment_path
        ) THEN
            RAISE EXCEPTION 'UPLOADED_FILE_NOT_FOUND' USING ERRCODE = 'no_data_found';
        END IF;
    END IF;

    SELECT * INTO v_existing
    FROM public.family_messages
    WHERE sender_user_id = v_uid
      AND client_request_id = p_client_request_id;

    IF FOUND THEN
        IF v_existing.thread_id <> p_thread_id
           OR v_existing.body <> trim(p_body)
           OR v_existing.attachment_path IS DISTINCT FROM p_attachment_path
           OR v_existing.sender_role <> v_role THEN
            RAISE EXCEPTION 'CLIENT_REQUEST_ID_REUSED_WITH_DIFFERENT_PAYLOAD'
                USING ERRCODE = 'invalid_parameter_value';
        END IF;
        v_msg_id := v_existing.id;
    END IF;

    IF v_msg_id IS NULL THEN
        BEGIN
            INSERT INTO public.family_messages(
                thread_id, sender_user_id, sender_role, message_type,
                body, attachment_path, client_request_id
            )
            VALUES (
                p_thread_id, v_uid, v_role,
                CASE WHEN p_attachment_path IS NOT NULL THEN 'attachment' ELSE 'text' END,
                trim(p_body), p_attachment_path, p_client_request_id
            )
            RETURNING id INTO v_msg_id;
            v_created := true;
        EXCEPTION WHEN unique_violation THEN
            SELECT * INTO v_existing
            FROM public.family_messages
            WHERE sender_user_id = v_uid
              AND client_request_id = p_client_request_id;

            IF NOT FOUND
               OR v_existing.thread_id <> p_thread_id
               OR v_existing.body <> trim(p_body)
               OR v_existing.attachment_path IS DISTINCT FROM p_attachment_path
               OR v_existing.sender_role <> v_role THEN
                RAISE EXCEPTION 'CLIENT_REQUEST_ID_REUSED_WITH_DIFFERENT_PAYLOAD'
                    USING ERRCODE = 'invalid_parameter_value';
            END IF;
            v_msg_id := v_existing.id;
        END;
    END IF;

    IF v_created THEN
        UPDATE public.family_message_threads
        SET last_message_at = now(), updated_at = now()
        WHERE id = p_thread_id;

        BEGIN
            PERFORM public.enqueue_family_notification_for_recipient(
                v_thread.teacher_id, v_thread.family_student_id, v_thread.teacher_id,
                v_thread.teacher_student_id, 'FAMILY_MESSAGE_RECEIVED',
                CASE WHEN v_role = 'STUDENT'
                     THEN 'رسالة جديدة من الطالب'
                     ELSE 'رسالة جديدة من ولي الأمر' END,
                'لديك رسالة جديدة في محادثات مدار.',
                jsonb_build_object(
                    'thread_id', p_thread_id,
                    'message_id', v_msg_id,
                    'recipient_role', 'TEACHER',
                    'destination', 'TEACHER_MESSAGES',
                    'sender_role', v_role
                ),
                'family_messages', v_msg_id
            );
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING 'Teacher chat notification enqueue skipped for message %: %', v_msg_id, SQLERRM;
        END;
    END IF;

    RETURN v_msg_id;
END;
$function$


CREATE OR REPLACE FUNCTION public.send_family_message(p_thread_id uuid, p_body text, p_attachment_path text DEFAULT NULL::text)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
    v_role text;
    v_msg_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF char_length(trim(COALESCE(p_body, ''))) = 0 THEN
        RAISE EXCEPTION 'NO_PERMISSION: Message body required' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT * INTO v_thread
    FROM public.family_message_threads
    WHERE id = p_thread_id
    FOR UPDATE;

    IF NOT FOUND OR v_thread.status <> 'open' THEN
        RAISE EXCEPTION 'THREAD_NOT_FOUND_OR_CLOSED' USING ERRCODE = 'check_violation';
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.family_message_thread_blocks b
        WHERE b.thread_id = p_thread_id AND b.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION 'THREAD_BLOCKED' USING ERRCODE = 'check_violation';
    END IF;

    IF v_thread.recipient_type = 'PARENT'
       AND public.is_parent_of_family_student(v_thread.family_student_id) THEN
        v_role := 'PARENT';
    ELSIF v_thread.recipient_type = 'STUDENT'
       AND v_thread.student_participant_id = v_uid
       AND public.is_student_user_of_family_student(v_thread.family_student_id)
       AND v_thread.allow_student_participation
       AND v_thread.student_participation_consent_at IS NOT NULL
       AND v_thread.student_participation_consented_by IS NOT NULL THEN
        v_role := 'STUDENT';
    ELSE
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_attachment_path IS NOT NULL THEN
        IF char_length(trim(p_attachment_path)) = 0
           OR p_attachment_path ~ '\.\.'
           OR p_attachment_path ~ '\\'
           OR p_attachment_path ~* '^[a-z]+://'
           OR left(p_attachment_path, 1) = '/'
           OR split_part(p_attachment_path, '/', 1) <> p_thread_id::text
           OR split_part(p_attachment_path, '/', 2) <> v_uid::text
           OR array_length(string_to_array(p_attachment_path, '/'), 1) <> 3
           OR char_length(split_part(p_attachment_path, '/', 3)) = 0 THEN
            RAISE EXCEPTION 'NO_PERMISSION: Invalid attachment path'
                USING ERRCODE = 'invalid_parameter_value';
        END IF;
    END IF;

    INSERT INTO public.family_messages (
        thread_id, sender_user_id, sender_role, message_type, body, attachment_path
    )
    VALUES (
        p_thread_id, v_uid, v_role,
        CASE WHEN p_attachment_path IS NOT NULL THEN 'attachment' ELSE 'text' END,
        trim(p_body), p_attachment_path
    )
    RETURNING id INTO v_msg_id;

    UPDATE public.family_message_threads
    SET last_message_at = now(), updated_at = now()
    WHERE id = p_thread_id;

    RETURN v_msg_id;
END;
$function$


CREATE OR REPLACE FUNCTION public.send_teacher_reply_idempotent(p_thread_id uuid, p_body text, p_client_request_id uuid, p_attachment_path text DEFAULT NULL::text)
 RETURNS uuid
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_thread public.family_message_threads%ROWTYPE;
    v_existing public.family_messages%ROWTYPE;
    v_msg_id uuid;
    v_created boolean := false;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF p_client_request_id IS NULL THEN
        RAISE EXCEPTION 'CLIENT_REQUEST_ID_REQUIRED' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    IF char_length(trim(COALESCE(p_body, ''))) = 0 THEN
        RAISE EXCEPTION 'NO_PERMISSION: Message body required'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT *
    INTO v_thread
    FROM public.family_message_threads
    WHERE id = p_thread_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;

    IF v_thread.status <> 'open' THEN
        RAISE EXCEPTION 'NO_PERMISSION: Thread is closed'
            USING ERRCODE = 'check_violation';
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.family_message_thread_blocks b
        WHERE b.thread_id = p_thread_id AND b.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION 'NO_PERMISSION: Thread is blocked'
            USING ERRCODE = 'check_violation';
    END IF;

    IF NOT public.is_teacher_for_student_record(v_thread.teacher_id, v_thread.organization_id) THEN
        RAISE EXCEPTION 'NO_PERMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;

    IF v_thread.recipient_type = 'PARENT' THEN
        IF v_thread.parent_participant_id IS NULL
           OR NOT EXISTS (
                SELECT 1
                FROM public.parent_student_links psl
                JOIN public.parent_profiles pp ON pp.id = psl.parent_id
                WHERE psl.family_student_id = v_thread.family_student_id
                  AND psl.parent_id = v_thread.parent_participant_id
                  AND psl.status = 'active'
                  AND pp.status = 'active'
           ) THEN
            RAISE EXCEPTION 'PARENT_ACCOUNT_NOT_LINKED'
                USING ERRCODE = 'check_violation';
        END IF;
    ELSIF v_thread.recipient_type = 'STUDENT' THEN
        IF v_thread.student_participant_id IS NULL
           OR NOT v_thread.allow_student_participation
           OR v_thread.student_participation_consent_at IS NULL
           OR v_thread.student_participation_consented_by IS NULL THEN
            RAISE EXCEPTION 'PARENT_APPROVAL_REQUIRED'
                USING ERRCODE = 'insufficient_privilege';
        END IF;
    ELSE
        RAISE EXCEPTION 'INVALID_RECIPIENT_TYPE'
            USING ERRCODE = 'check_violation';
    END IF;

    IF p_attachment_path IS NOT NULL THEN
        IF char_length(trim(p_attachment_path)) = 0
           OR p_attachment_path ~ '\.\.'
           OR p_attachment_path ~ '\\'
           OR p_attachment_path ~* '^[a-z]+://'
           OR left(p_attachment_path, 1) = '/'
           OR split_part(p_attachment_path, '/', 1) <> p_thread_id::text
           OR split_part(p_attachment_path, '/', 2) <> v_uid::text
           OR array_length(string_to_array(p_attachment_path, '/'), 1) <> 3
           OR char_length(split_part(p_attachment_path, '/', 3)) = 0 THEN
            RAISE EXCEPTION 'NO_PERMISSION: Invalid attachment path'
                USING ERRCODE = 'invalid_parameter_value';
        END IF;

        IF NOT EXISTS (
            SELECT 1 FROM storage.objects o
            WHERE o.bucket_id = 'family-message-attachments'
              AND o.name = p_attachment_path
        ) THEN
            RAISE EXCEPTION 'UPLOADED_FILE_NOT_FOUND'
                USING ERRCODE = 'no_data_found';
        END IF;
    END IF;

    SELECT *
    INTO v_existing
    FROM public.family_messages
    WHERE sender_user_id = v_uid
      AND client_request_id = p_client_request_id
    FOR UPDATE;

    IF FOUND THEN
        IF v_existing.thread_id <> p_thread_id
           OR v_existing.body <> trim(p_body)
           OR v_existing.attachment_path IS DISTINCT FROM p_attachment_path
           OR v_existing.sender_role <> 'TEACHER' THEN
            RAISE EXCEPTION 'CLIENT_REQUEST_ID_REUSED_WITH_DIFFERENT_PAYLOAD'
                USING ERRCODE = 'invalid_parameter_value';
        END IF;
        v_msg_id := v_existing.id;
    ELSE
        BEGIN
            INSERT INTO public.family_messages (
                thread_id, sender_user_id, sender_role, message_type,
                body, attachment_path, client_request_id
            )
            VALUES (
                p_thread_id, v_uid, 'TEACHER',
                CASE WHEN p_attachment_path IS NOT NULL THEN 'attachment' ELSE 'text' END,
                trim(p_body), p_attachment_path, p_client_request_id
            )
            RETURNING id INTO v_msg_id;
            v_created := true;
        EXCEPTION WHEN unique_violation THEN
            SELECT *
            INTO v_existing
            FROM public.family_messages
            WHERE sender_user_id = v_uid
              AND client_request_id = p_client_request_id;

            IF NOT FOUND
               OR v_existing.thread_id <> p_thread_id
               OR v_existing.body <> trim(p_body)
               OR v_existing.attachment_path IS DISTINCT FROM p_attachment_path
               OR v_existing.sender_role <> 'TEACHER' THEN
                RAISE EXCEPTION 'CLIENT_REQUEST_ID_REUSED_WITH_DIFFERENT_PAYLOAD'
                    USING ERRCODE = 'invalid_parameter_value';
            END IF;
            v_msg_id := v_existing.id;
        END;
    END IF;

    IF v_created THEN
        UPDATE public.family_message_threads
        SET last_message_at = now(), updated_at = now()
        WHERE id = p_thread_id;

        IF v_thread.recipient_type = 'PARENT' THEN
            PERFORM public.fanout_student_event_to_family(
                v_thread.teacher_student_id,
                v_thread.teacher_id,
                'FAMILY_MESSAGE_RECEIVED',
                'رسالة جديدة من المعلم',
                left(trim(p_body), 120),
                jsonb_build_object(
                    'thread_id', p_thread_id,
                    'message_id', v_msg_id,
                    'destination', 'TEACHER_DETAILS',
                    'recipient_role', 'PARENT'
                ),
                'family_messages',
                v_msg_id,
                false
            );
        ELSIF v_thread.student_participant_id IS NOT NULL THEN
            PERFORM public.enqueue_family_notification_for_recipient(
                v_thread.student_participant_id,
                v_thread.family_student_id,
                v_thread.teacher_id,
                v_thread.teacher_student_id,
                'FAMILY_MESSAGE_RECEIVED',
                'رسالة جديدة من المعلم',
                left(trim(p_body), 120),
                jsonb_build_object(
                    'thread_id', p_thread_id,
                    'message_id', v_msg_id,
                    'destination', 'TEACHER_DETAILS',
                    'recipient_role', 'STUDENT'
                ),
                'family_messages',
                v_msg_id
            );
        END IF;
    END IF;

    RETURN v_msg_id;
END;
$function$



DROP TRIGGER IF EXISTS trg_sync_family_message_thread_parent_participant ON public.parent_student_links;
CREATE TRIGGER trg_sync_family_message_thread_parent_participant
AFTER INSERT OR UPDATE OF parent_id,family_student_id,status ON public.parent_student_links
FOR EACH ROW EXECUTE FUNCTION public.sync_family_message_thread_parent_participant();

DROP TRIGGER IF EXISTS trg_sync_family_message_thread_student_participant ON public.family_students;
CREATE TRIGGER trg_sync_family_message_thread_student_participant
AFTER UPDATE OF student_user_id,status ON public.family_students
FOR EACH ROW EXECUTE FUNCTION public.sync_family_message_thread_student_participant();

REVOKE ALL ON FUNCTION public.can_access_family_message_thread(uuid) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.can_access_family_message_thread(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.get_parent_message_threads(uuid) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_parent_message_threads(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.get_student_contact_threads() FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_student_contact_threads() TO authenticated;
REVOKE ALL ON FUNCTION public.get_student_message_threads() FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_student_message_threads() TO authenticated;
REVOKE ALL ON FUNCTION public.create_family_message_thread(uuid,uuid,boolean) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.create_family_message_thread(uuid,uuid,boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.get_teacher_message_threads(integer,integer) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_teacher_message_threads(integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.get_family_thread_messages(uuid,integer,integer) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_family_thread_messages(uuid,integer,integer) TO authenticated;
REVOKE ALL ON FUNCTION public.get_family_thread_message_reactions(uuid) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.get_family_thread_message_reactions(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.mark_family_thread_read(uuid) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.mark_family_thread_read(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.mark_family_message_read(uuid) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.mark_family_message_read(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.toggle_family_message_reaction(uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.toggle_family_message_reaction(uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.can_access_family_thread_storage(text,boolean) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.can_access_family_thread_storage(text,boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.report_family_message_safety_concern(uuid,text,uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.report_family_message_safety_concern(uuid,text,uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.block_family_message_thread(uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.block_family_message_thread(uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.send_family_message_idempotent(uuid,text,uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.send_family_message_idempotent(uuid,text,uuid,text) TO authenticated;
REVOKE ALL ON FUNCTION public.send_family_message(uuid,text,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.send_family_message(uuid,text,text) TO authenticated;
REVOKE ALL ON FUNCTION public.send_teacher_reply_idempotent(uuid,text,uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.send_teacher_reply_idempotent(uuid,text,uuid,text) TO authenticated;

-- Trigger-only identity sync helpers must never be callable through the Data API.
REVOKE ALL ON FUNCTION public.sync_family_message_thread_parent_participant() FROM PUBLIC,anon,authenticated;
REVOKE ALL ON FUNCTION public.sync_family_message_thread_student_participant() FROM PUBLIC,anon,authenticated;

DROP POLICY IF EXISTS family_threads_select_participant ON public.family_message_threads;
CREATE POLICY family_threads_select_participant ON public.family_message_threads
FOR SELECT TO authenticated USING (public.can_access_family_message_thread(id));

DROP POLICY IF EXISTS family_messages_select_participant ON public.family_messages;
CREATE POLICY family_messages_select_participant ON public.family_messages
FOR SELECT TO authenticated USING (public.can_access_family_message_thread(thread_id));

DROP POLICY IF EXISTS family_message_reactions_select_participant ON public.family_message_reactions;
CREATE POLICY family_message_reactions_select_participant ON public.family_message_reactions
FOR SELECT TO authenticated USING (
    EXISTS (
        SELECT 1 FROM public.family_messages fm
        WHERE fm.id=family_message_reactions.message_id
          AND public.can_access_family_message_thread(fm.thread_id)
    )
);

DROP POLICY IF EXISTS family_attachments_select_participant ON public.family_message_attachments;
CREATE POLICY family_attachments_select_participant ON public.family_message_attachments
FOR SELECT TO authenticated USING (public.can_access_family_message_thread(thread_id));
