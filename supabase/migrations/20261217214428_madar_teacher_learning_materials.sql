-- Published subject materials for linked students (teacher-owned, student-readable).
-- All writes use scoped RPCs. The student read RPC derives identity from auth.uid().

CREATE TABLE IF NOT EXISTS public.teacher_learning_materials (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id uuid NOT NULL REFERENCES public.teachers(id) ON DELETE CASCADE,
    organization_id uuid,
    teacher_student_id uuid NOT NULL REFERENCES public.students(id) ON DELETE CASCADE,
    group_id uuid REFERENCES public.groups(id) ON DELETE CASCADE,
    target_type text NOT NULL DEFAULT 'STUDENT'
        CONSTRAINT teacher_learning_materials_target_type_check
        CHECK (target_type IN ('STUDENT', 'GROUP')),
    subject_name text,
    title text NOT NULL,
    content text,
    resource_url text,
    is_published boolean NOT NULL DEFAULT true,
    created_by uuid NOT NULL REFERENCES auth.users(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT teacher_learning_materials_subject_length_check
        CHECK (subject_name IS NULL OR char_length(subject_name) <= 120),
    CONSTRAINT teacher_learning_materials_title_length_check
        CHECK (char_length(btrim(title)) BETWEEN 1 AND 160),
    CONSTRAINT teacher_learning_materials_content_length_check
        CHECK (content IS NULL OR char_length(content) <= 5000),
    CONSTRAINT teacher_learning_materials_url_check
        CHECK (resource_url IS NULL OR (
            char_length(resource_url) <= 2000 AND resource_url ~* '^https://'
        )),
    CONSTRAINT teacher_learning_materials_target_check CHECK (
        (target_type = 'STUDENT' AND group_id IS NULL)
        OR (target_type = 'GROUP' AND group_id IS NOT NULL)
    ),
    CONSTRAINT teacher_learning_materials_content_check CHECK (
        NULLIF(btrim(COALESCE(content, '')), '') IS NOT NULL
        OR NULLIF(btrim(COALESCE(resource_url, '')), '') IS NOT NULL
    )
);

CREATE INDEX IF NOT EXISTS idx_teacher_learning_materials_student_published
    ON public.teacher_learning_materials (teacher_id, teacher_student_id, created_at DESC)
    WHERE is_published = true;

CREATE INDEX IF NOT EXISTS idx_teacher_learning_materials_group_published
    ON public.teacher_learning_materials (teacher_id, group_id, created_at DESC)
    WHERE is_published = true;

ALTER TABLE public.teacher_learning_materials ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.teacher_learning_materials FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.create_teacher_learning_material(
    p_teacher_student_id uuid,
    p_title text,
    p_subject_name text DEFAULT NULL,
    p_content text DEFAULT NULL,
    p_resource_url text DEFAULT NULL,
    p_target_type text DEFAULT 'STUDENT'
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

    INSERT INTO public.teacher_learning_materials (
        teacher_id, organization_id, teacher_student_id, group_id, target_type,
        subject_name, title, content, resource_url, is_published, created_by
    ) VALUES (
        v_student.teacher_id, v_student.organization_id, v_student.id,
        CASE WHEN v_target = 'GROUP' THEN v_student.group_id ELSE NULL END,
        v_target,
        COALESCE(v_subject, (SELECT t.subject FROM public.teachers t WHERE t.id = v_student.teacher_id)),
        v_title, v_content, v_url, true, v_uid
    )
    RETURNING id INTO v_id;
    RETURN v_id;
END;
$function$;

CREATE OR REPLACE FUNCTION public.delete_teacher_learning_material(p_material_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
DECLARE
    v_row public.teacher_learning_materials%ROWTYPE;
BEGIN
    IF auth.uid() IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    SELECT * INTO v_row
      FROM public.teacher_learning_materials
     WHERE id = p_material_id
     FOR UPDATE;
    IF NOT FOUND THEN
        RETURN false;
    END IF;
    IF NOT public.is_teacher_for_student_record(v_row.teacher_id, v_row.organization_id) THEN
        RAISE EXCEPTION 'NOT_AUTHORIZED_TO_DELETE_MATERIAL'
            USING ERRCODE = 'insufficient_privilege';
    END IF;
    DELETE FROM public.teacher_learning_materials WHERE id = p_material_id;
    RETURN true;
END;
$function$;

DROP FUNCTION IF EXISTS public.get_student_learning_materials();

CREATE FUNCTION public.get_student_learning_materials()
RETURNS TABLE (
    source_id uuid, source_type text, teacher_id uuid, teacher_name text,
    subject_name text, title text, content text, resource_url text,
    material_date date, created_at timestamptz
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
DECLARE
    v_fs_id uuid := public.require_bound_student_id();
BEGIN
    RETURN QUERY
    SELECT * FROM (
        SELECT h.id, 'HOMEWORK'::text, stl.teacher_id, t.full_name, t.subject,
               h.title, h.description, NULL::text, h.homework_date, h.created_at
        FROM public.student_teacher_links stl
        JOIN public.homework h ON h.student_id = stl.teacher_student_id AND h.teacher_id = stl.teacher_id
        JOIN public.teachers t ON t.id = stl.teacher_id
        WHERE stl.family_student_id = v_fs_id AND stl.status = 'active'

        UNION ALL

        SELECT r.id, 'RECITATION'::text, stl.teacher_id, t.full_name, t.subject,
               r.title, r.content, NULL::text, r.date, r.created_at
        FROM public.student_teacher_links stl
        JOIN public.recitations r ON r.student_id = stl.teacher_student_id AND r.teacher_id = stl.teacher_id
        JOIN public.teachers t ON t.id = stl.teacher_id
        WHERE stl.family_student_id = v_fs_id AND stl.status = 'active'

        UNION ALL

        SELECT m.id, 'MATERIAL'::text, stl.teacher_id, t.full_name,
               COALESCE(m.subject_name, t.subject), m.title, m.content, m.resource_url,
               m.created_at::date, m.created_at
        FROM public.student_teacher_links stl
        JOIN public.students s
          ON s.id = stl.teacher_student_id AND s.teacher_id = stl.teacher_id AND s.deleted_at IS NULL
        JOIN public.teacher_learning_materials m
          ON m.teacher_id = stl.teacher_id AND m.is_published = true
         AND (
              (m.target_type = 'STUDENT' AND m.teacher_student_id = stl.teacher_student_id)
              OR (m.target_type = 'GROUP' AND m.group_id = s.group_id)
         )
        JOIN public.teachers t ON t.id = stl.teacher_id
        WHERE stl.family_student_id = v_fs_id AND stl.status = 'active'
    ) materials
    ORDER BY materials.created_at DESC
    LIMIT 100;
END;
$function$;

REVOKE ALL ON FUNCTION public.create_teacher_learning_material(uuid, text, text, text, text, text)
    FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.delete_teacher_learning_material(uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_student_learning_materials() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_teacher_learning_material(uuid, text, text, text, text, text)
    TO authenticated;
GRANT EXECUTE ON FUNCTION public.delete_teacher_learning_material(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.get_student_learning_materials() TO authenticated;
