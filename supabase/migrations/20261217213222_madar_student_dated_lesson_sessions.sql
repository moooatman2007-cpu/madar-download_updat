-- Expose dated lesson sessions to the verified student account without changing the recurring schedule RPC.

CREATE OR REPLACE FUNCTION public.get_student_lesson_sessions()
RETURNS TABLE (
    source_id uuid,
    family_student_id uuid,
    teacher_student_id uuid,
    teacher_id uuid,
    organization_id uuid,
    group_id uuid,
    teacher_name text,
    subject_name text,
    group_name text,
    session_date date,
    start_time time,
    end_time time,
    location text,
    session_type text,
    session_status text,
    session_notes text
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
    SELECT
        ls.id,
        stl.family_student_id,
        stl.teacher_student_id,
        stl.teacher_id,
        stl.organization_id,
        gr.id,
        t.full_name,
        COALESCE(t.subject, 'مادة دراسية'),
        gr.name,
        ls.session_date,
        ls.start_time,
        ls.end_time,
        gr.location,
        ls.session_type,
        ls.status,
        ls.notes
    FROM public.student_teacher_links stl
    JOIN public.family_students fs
      ON fs.id = stl.family_student_id
     AND fs.status = 'active'
    JOIN public.students s
      ON s.id = stl.teacher_student_id
     AND s.teacher_id = stl.teacher_id
     AND s.deleted_at IS NULL
    JOIN public.groups gr
      ON gr.id = s.group_id
     AND gr.teacher_id = stl.teacher_id
    JOIN public.lesson_sessions ls
      ON ls.group_id = gr.id
     AND ls.teacher_id = stl.teacher_id
    JOIN public.teachers t
      ON t.id = stl.teacher_id
    WHERE stl.family_student_id = v_fs_id
      AND stl.status = 'active'
      AND ls.session_date BETWEEN CURRENT_DATE - 14 AND CURRENT_DATE + 120
    ORDER BY ls.session_date, ls.start_time;
END;
$function$;

REVOKE ALL ON FUNCTION public.get_student_lesson_sessions() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_student_lesson_sessions() TO authenticated;
