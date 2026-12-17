-- Student-scoped view of homework submissions and teacher feedback.
-- The authenticated student identity is resolved on the server; no student ID is accepted.

CREATE OR REPLACE FUNCTION public.get_student_homework_submissions(p_homework_id uuid DEFAULT NULL)
RETURNS TABLE (
    id uuid, homework_id uuid, family_student_id uuid, teacher_id uuid, teacher_name text,
    file_name text, storage_bucket text, storage_path text, mime_type text, byte_size integer,
    note text, status text, score numeric, max_score numeric, feedback text,
    submitted_at timestamptz, reviewed_at timestamptz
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
    SELECT hs.id, hs.homework_id, hs.family_student_id, hs.teacher_id, t.full_name,
           hs.file_name, hs.storage_bucket, hs.storage_path, hs.mime_type, hs.byte_size,
           hs.note, hs.status, hs.score, hs.max_score, hs.feedback, hs.submitted_at, hs.reviewed_at
    FROM public.homework_submissions hs
    JOIN public.student_teacher_links stl
      ON stl.family_student_id = hs.family_student_id
     AND stl.teacher_student_id = hs.teacher_student_id
     AND stl.teacher_id = hs.teacher_id
     AND stl.status = 'active'
    JOIN public.teachers t ON t.id = hs.teacher_id
    WHERE hs.family_student_id = v_fs_id
      AND (p_homework_id IS NULL OR hs.homework_id = p_homework_id)
    ORDER BY hs.submitted_at DESC
    LIMIT 100;
END;
$function$;

REVOKE ALL ON FUNCTION public.get_student_homework_submissions(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_student_homework_submissions(uuid) TO authenticated;
