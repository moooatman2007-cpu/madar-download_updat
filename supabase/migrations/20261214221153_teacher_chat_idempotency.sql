-- Idempotent teacher chat sends.
-- The client persists the same request UUID locally and reuses it after process death/network loss.
CREATE OR REPLACE FUNCTION public.send_teacher_reply_idempotent(
    p_thread_id uuid,
    p_body text,
    p_client_request_id uuid,
    p_attachment_path text DEFAULT NULL::text
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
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
        RAISE EXCEPTION 'NO_PERMISSION: Message body required' USING ERRCODE = 'invalid_parameter_value';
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
        RAISE EXCEPTION 'NO_PERMISSION: Thread is closed' USING ERRCODE = 'check_violation';
    END IF;

    IF NOT public.is_teacher_for_student_record(v_thread.teacher_id, v_thread.organization_id) THEN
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
            SELECT 1
            FROM storage.objects o
            WHERE o.bucket_id = 'family-message-attachments'
              AND o.name = p_attachment_path
        ) THEN
            RAISE EXCEPTION 'UPLOADED_FILE_NOT_FOUND' USING ERRCODE = 'no_data_found';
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
                thread_id,
                sender_user_id,
                sender_role,
                message_type,
                body,
                attachment_path,
                client_request_id
            )
            VALUES (
                p_thread_id,
                v_uid,
                'TEACHER',
                CASE WHEN p_attachment_path IS NOT NULL THEN 'attachment' ELSE 'text' END,
                trim(p_body),
                p_attachment_path,
                p_client_request_id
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

    -- Update inbox ordering only on the first insert; idempotent retries must not
    -- make an old conversation appear newer than the actual last message.
    IF v_created THEN
        UPDATE public.family_message_threads
        SET last_message_at = now(),
            updated_at = now()
        WHERE id = p_thread_id;

        PERFORM public.fanout_student_event_to_family(
            v_thread.teacher_student_id,
            v_thread.teacher_id,
            'FAMILY_MESSAGE_RECEIVED',
            'رسالة جديدة من المعلم',
            left(trim(p_body), 120),
            jsonb_build_object(
                'thread_id', p_thread_id,
                'message_id', v_msg_id,
                'destination', 'TEACHER_DETAILS'
            ),
            'family_messages',
            v_msg_id,
            v_thread.allow_student_participation
        );
    END IF;

    RETURN v_msg_id;
END;
$function$;

REVOKE ALL ON FUNCTION public.send_teacher_reply_idempotent(uuid, text, uuid, text)
    FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.send_teacher_reply_idempotent(uuid, text, uuid, text)
    TO authenticated;
