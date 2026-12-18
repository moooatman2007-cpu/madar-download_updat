-- Stable client request ids make offline material publishing safe to retry.
ALTER TABLE public.teacher_learning_materials
    ADD COLUMN IF NOT EXISTS client_request_id uuid;

CREATE UNIQUE INDEX IF NOT EXISTS teacher_learning_materials_teacher_request_uidx
    ON public.teacher_learning_materials (teacher_id, client_request_id)
    WHERE client_request_id IS NOT NULL;

-- Replace the prior six-argument function with a backward-compatible seventh optional
-- argument. Existing app versions calling six parameters continue to resolve via DEFAULT.
DROP FUNCTION IF EXISTS public.create_teacher_learning_material(uuid, text, text, text, text, text);

CREATE FUNCTION public.create_teacher_learning_material(
    p_teacher_student_id uuid,
    p_title text,
    p_subject_name text DEFAULT NULL,
    p_content text DEFAULT NULL,
    p_resource_url text DEFAULT NULL,
    p_target_type text DEFAULT 'STUDENT',
    p_client_request_id uuid DEFAULT NULL
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_student public.students%ROWTYPE;
    v_target text := upper(COALESCE(p_target_type, 'STUDENT'));
    v_title text := btrim(COALESCE(p_title, ''));
    v_content text := NULLIF(btrim(p_content), '');
    v_url text := NULLIF(btrim(p_resource_url), '');
    v_subject text := NULLIF(btrim(p_subject_name), '');
    v_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF p_teacher_student_id IS NULL THEN
        RAISE EXCEPTION 'INVALID_STUDENT_ID' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF char_length(v_title) NOT BETWEEN 1 AND 160 THEN
        RAISE EXCEPTION 'INVALID_MATERIAL_TITLE' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF v_content IS NULL AND v_url IS NULL THEN
        RAISE EXCEPTION 'MATERIAL_CONTENT_OR_URL_REQUIRED' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF v_content IS NOT NULL AND char_length(v_content) > 5000 THEN
        RAISE EXCEPTION 'MATERIAL_CONTENT_TOO_LONG' USING ERRCODE = 'string_data_right_truncation';
    END IF;
    IF v_url IS NOT NULL AND (char_length(v_url) > 2000 OR v_url !~* '^https://') THEN
        RAISE EXCEPTION 'INVALID_MATERIAL_URL' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF v_subject IS NOT NULL AND char_length(v_subject) > 120 THEN
        RAISE EXCEPTION 'MATERIAL_SUBJECT_TOO_LONG' USING ERRCODE = 'string_data_right_truncation';
    END IF;
    IF v_target NOT IN ('STUDENT', 'GROUP') THEN
        RAISE EXCEPTION 'INVALID_MATERIAL_TARGET' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    SELECT * INTO v_student
      FROM public.students
     WHERE id = p_teacher_student_id AND deleted_at IS NULL
     LIMIT 1;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'STUDENT_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
    IF NOT public.is_teacher_for_student_record(v_student.teacher_id, v_student.organization_id) THEN
        RAISE EXCEPTION 'NOT_AUTHORIZED_TO_PUBLISH_MATERIAL'
            USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF v_target = 'GROUP' AND v_student.group_id IS NULL THEN
        RAISE EXCEPTION 'STUDENT_HAS_NO_ACTIVE_GROUP'
            USING ERRCODE = 'invalid_parameter_value';
    END IF;

    -- Check the idempotency token only after verifying access to the target student.
    IF p_client_request_id IS NOT NULL THEN
        SELECT id INTO v_id
          FROM public.teacher_learning_materials
         WHERE teacher_id = v_student.teacher_id
           AND client_request_id = p_client_request_id
         LIMIT 1;
        IF v_id IS NOT NULL THEN
            RETURN v_id;
        END IF;
    END IF;

    INSERT INTO public.teacher_learning_materials (
        teacher_id, organization_id, teacher_student_id, group_id, target_type,
        subject_name, title, content, resource_url, is_published, created_by, client_request_id
    ) VALUES (
        v_student.teacher_id, v_student.organization_id, v_student.id,
        CASE WHEN v_target = 'GROUP' THEN v_student.group_id ELSE NULL END,
        v_target,
        COALESCE(v_subject, (SELECT t.subject FROM public.teachers t WHERE t.id = v_student.teacher_id)),
        v_title, v_content, v_url, true, v_uid, p_client_request_id
    )
    ON CONFLICT (teacher_id, client_request_id)
        WHERE client_request_id IS NOT NULL
        DO NOTHING
    RETURNING id INTO v_id;

    IF v_id IS NULL THEN
        SELECT id INTO v_id
          FROM public.teacher_learning_materials
         WHERE teacher_id = v_student.teacher_id
           AND client_request_id = p_client_request_id
         LIMIT 1;
    END IF;
    RETURN v_id;
END;
$function$;

REVOKE ALL ON FUNCTION public.create_teacher_learning_material(uuid, text, text, text, text, text, uuid)
    FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_teacher_learning_material(uuid, text, text, text, text, text, uuid)
    TO authenticated;
