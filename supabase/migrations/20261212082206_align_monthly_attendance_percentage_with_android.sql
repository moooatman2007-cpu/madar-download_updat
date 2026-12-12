-- Align server-side monthly attendance percentages with Android:
-- PRESENT and LATE are both attended. EXCUSED remains in the denominator.

CREATE OR REPLACE FUNCTION public.get_student_monthly_performance(
    p_year integer,
    p_month integer,
    p_grade_id uuid DEFAULT NULL::uuid,
    p_student_id uuid DEFAULT NULL::uuid
)
RETURNS TABLE(
    student_id uuid,
    teacher_id uuid,
    student_name text,
    student_code text,
    grade_id uuid,
    grade_name text,
    year integer,
    month integer,
    attendance_present integer,
    attendance_absent integer,
    attendance_late integer,
    attendance_excused integer,
    attendance_total integer,
    attendance_percentage numeric,
    recitation_count integer,
    recitation_average_percentage numeric,
    exam_count integer,
    exam_average_percentage numeric,
    teacher_note text
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
    v_teacher_id uuid;
    v_start_date date;
    v_next_month_start date;
BEGIN
    v_teacher_id := auth.uid();
    IF v_teacher_id IS NULL OR NOT public.is_active_teacher() THEN
        RETURN;
    END IF;

    IF p_year IS NULL OR p_month IS NULL
       OR p_month < 1 OR p_month > 12
       OR p_year < 2020 OR p_year > 2100 THEN
        RETURN;
    END IF;

    v_start_date := make_date(p_year, p_month, 1);
    v_next_month_start := (v_start_date + interval '1 month')::date;

    RETURN QUERY
    SELECT
        s.id,
        s.teacher_id,
        s.full_name,
        s.student_code,
        s.grade_id,
        g.name,
        p_year,
        p_month,
        COALESCE(att.present_count, 0)::integer,
        COALESCE(att.absent_count, 0)::integer,
        COALESCE(att.late_count, 0)::integer,
        COALESCE(att.excused_count, 0)::integer,
        COALESCE(att.total_days, 0)::integer,
        CASE
            WHEN COALESCE(att.total_days, 0) > 0
            THEN round(
                ((COALESCE(att.present_count, 0) + COALESCE(att.late_count, 0))::numeric
                    / att.total_days::numeric) * 100.0,
                2
            )::numeric(5,2)
            ELSE 0.00::numeric(5,2)
        END,
        COALESCE(rec.rec_count, 0)::integer,
        COALESCE(rec.avg_percentage, 0.00)::numeric(5,2),
        COALESCE(ex.exam_count, 0)::integer,
        COALESCE(ex.avg_percentage, 0.00)::numeric(5,2),
        COALESCE(mr.teacher_note, '')::text
    FROM public.students s
    JOIN public.grades g
      ON g.id = s.grade_id
     AND g.teacher_id = v_teacher_id
    LEFT JOIN LATERAL (
        SELECT
            count(*)::integer AS total_days,
            count(*) FILTER (WHERE a.status = 'PRESENT')::integer AS present_count,
            count(*) FILTER (WHERE a.status = 'ABSENT')::integer AS absent_count,
            count(*) FILTER (WHERE a.status = 'LATE')::integer AS late_count,
            count(*) FILTER (WHERE a.status = 'EXCUSED')::integer AS excused_count
        FROM public.attendance a
        WHERE a.student_id = s.id
          AND a.teacher_id = v_teacher_id
          AND a.date >= v_start_date
          AND a.date < v_next_month_start
    ) att ON true
    LEFT JOIN LATERAL (
        SELECT
            count(*)::integer AS rec_count,
            round(
                COALESCE(
                    avg(CASE WHEN r.max_score > 0
                        THEN (r.score / r.max_score) * 100.0
                        ELSE 0.00 END),
                    0.00
                )::numeric,
                2
            )::numeric(5,2) AS avg_percentage
        FROM public.recitations r
        WHERE r.student_id = s.id
          AND r.teacher_id = v_teacher_id
          AND r.date >= v_start_date
          AND r.date < v_next_month_start
    ) rec ON true
    LEFT JOIN LATERAL (
        SELECT
            count(*)::integer AS exam_count,
            round(
                COALESCE(
                    avg(CASE WHEN e.max_score > 0
                        THEN (e.score / e.max_score) * 100.0
                        ELSE 0.00 END),
                    0.00
                )::numeric,
                2
            )::numeric(5,2) AS avg_percentage
        FROM public.exams e
        WHERE e.student_id = s.id
          AND e.teacher_id = v_teacher_id
          AND e.date >= v_start_date
          AND e.date < v_next_month_start
    ) ex ON true
    LEFT JOIN LATERAL (
        SELECT mr_sub.teacher_note
        FROM public.monthly_reports mr_sub
        WHERE mr_sub.student_id = s.id
          AND mr_sub.teacher_id = v_teacher_id
          AND mr_sub.year = p_year
          AND mr_sub.month = p_month
        ORDER BY mr_sub.updated_at DESC NULLS LAST, mr_sub.id DESC
        LIMIT 1
    ) mr ON true
    WHERE s.teacher_id = v_teacher_id
      AND s.deleted_at IS NULL
      AND (p_student_id IS NULL OR s.id = p_student_id)
      AND (p_grade_id IS NULL OR s.grade_id = p_grade_id)
    ORDER BY s.full_name ASC;
END;
$function$;

CREATE OR REPLACE VIEW public.v_student_monthly_performance
WITH (security_invoker = true)
AS
SELECT
    s.id AS student_id,
    s.teacher_id,
    s.full_name AS student_name,
    s.student_code,
    s.grade_id,
    g.name AS grade_name,
    dates.report_year AS year,
    dates.report_month AS month,
    COALESCE(att.present_count, 0) AS attendance_present,
    COALESCE(att.absent_count, 0) AS attendance_absent,
    COALESCE(att.late_count, 0) AS attendance_late,
    COALESCE(att.excused_count, 0) AS attendance_excused,
    COALESCE(att.total_days, 0) AS attendance_total,
    CASE
        WHEN COALESCE(att.total_days, 0) > 0
        THEN round(
            (COALESCE(att.present_count, 0) + COALESCE(att.late_count, 0))::numeric
            / att.total_days::numeric * 100.0,
            2
        )
        ELSE 0.00
    END AS attendance_percentage,
    COALESCE(rec.rec_count, 0) AS recitation_count,
    COALESCE(rec.avg_percentage, 0.00) AS recitation_average_percentage,
    COALESCE(ex.exam_count, 0) AS exam_count,
    COALESCE(ex.avg_percentage, 0.00) AS exam_average_percentage,
    COALESCE(mr.teacher_note, ''::text) AS teacher_note
FROM public.students s
JOIN public.grades g
  ON g.id = s.grade_id
 AND g.teacher_id = s.teacher_id
CROSS JOIN LATERAL (
    SELECT DISTINCT
        extract(year FROM d.date_val)::integer AS report_year,
        extract(month FROM d.date_val)::integer AS report_month
    FROM (
        SELECT a.date AS date_val
        FROM public.attendance a
        WHERE a.student_id = s.id AND a.teacher_id = s.teacher_id
        UNION
        SELECT r.date
        FROM public.recitations r
        WHERE r.student_id = s.id AND r.teacher_id = s.teacher_id
        UNION
        SELECT e.date
        FROM public.exams e
        WHERE e.student_id = s.id AND e.teacher_id = s.teacher_id
        UNION
        SELECT make_date(m.year, m.month, 1)
        FROM public.monthly_reports m
        WHERE m.student_id = s.id AND m.teacher_id = s.teacher_id
        UNION
        SELECT current_date
    ) d
) dates
LEFT JOIN LATERAL (
    SELECT
        count(*)::integer AS total_days,
        count(*) FILTER (WHERE a.status = 'PRESENT')::integer AS present_count,
        count(*) FILTER (WHERE a.status = 'ABSENT')::integer AS absent_count,
        count(*) FILTER (WHERE a.status = 'LATE')::integer AS late_count,
        count(*) FILTER (WHERE a.status = 'EXCUSED')::integer AS excused_count
    FROM public.attendance a
    WHERE a.student_id = s.id
      AND a.teacher_id = s.teacher_id
      AND extract(year FROM a.date) = dates.report_year::numeric
      AND extract(month FROM a.date) = dates.report_month::numeric
) att ON true
LEFT JOIN LATERAL (
    SELECT
        count(*)::integer AS rec_count,
        round(avg(r.score / r.max_score * 100.0), 2) AS avg_percentage
    FROM public.recitations r
    WHERE r.student_id = s.id
      AND r.teacher_id = s.teacher_id
      AND extract(year FROM r.date) = dates.report_year::numeric
      AND extract(month FROM r.date) = dates.report_month::numeric
) rec ON true
LEFT JOIN LATERAL (
    SELECT
        count(*)::integer AS exam_count,
        round(avg(e.score / e.max_score * 100.0), 2) AS avg_percentage
    FROM public.exams e
    WHERE e.student_id = s.id
      AND e.teacher_id = s.teacher_id
      AND extract(year FROM e.date) = dates.report_year::numeric
      AND extract(month FROM e.date) = dates.report_month::numeric
) ex ON true
LEFT JOIN public.monthly_reports mr
  ON mr.student_id = s.id
 AND mr.teacher_id = s.teacher_id
 AND mr.year = dates.report_year
 AND mr.month = dates.report_month
WHERE s.deleted_at IS NULL;
