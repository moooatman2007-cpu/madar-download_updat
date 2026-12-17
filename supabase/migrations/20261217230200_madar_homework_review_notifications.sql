-- Notify the linked student and active parents when a teacher reviews a homework submission.

ALTER TABLE public.family_notifications
    DROP CONSTRAINT IF EXISTS family_notifications_event_type_check;

ALTER TABLE public.family_notifications
    ADD CONSTRAINT family_notifications_event_type_check
    CHECK (event_type IN (
        'ATTENDANCE_RECORDED',
        'HOMEWORK_CREATED',
        'HOMEWORK_REVIEWED',
        'EXAM_CREATED',
        'EXAM_RESULT_PUBLISHED',
        'RECITATION_RECORDED',
        'MONTHLY_REPORT_PUBLISHED',
        'ANNOUNCEMENT_PUBLISHED',
        'LESSON_PAYMENT_RECORDED',
        'FAMILY_MESSAGE_RECEIVED'
    ));

CREATE OR REPLACE FUNCTION public.review_student_homework_submission(
    p_submission_id uuid,
    p_score numeric DEFAULT NULL,
    p_max_score numeric DEFAULT NULL,
    p_feedback text DEFAULT NULL,
    p_status text DEFAULT 'REVIEWED'
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $function$
DECLARE
    v_uid uuid := auth.uid();
    v_submission public.homework_submissions%ROWTYPE;
    v_status text := upper(COALESCE(p_status, 'REVIEWED'));
    v_feedback text := NULLIF(btrim(p_feedback), '');
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'UNAUTHENTICATED' USING ERRCODE = 'insufficient_privilege';
    END IF;
    SELECT * INTO v_submission
      FROM public.homework_submissions
     WHERE id = p_submission_id
     FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'HOMEWORK_SUBMISSION_NOT_FOUND' USING ERRCODE = 'no_data_found';
    END IF;
    IF NOT public.is_teacher_for_student_record(v_submission.teacher_id, v_submission.organization_id) THEN
        RAISE EXCEPTION 'NOT_AUTHORIZED_TO_REVIEW_SUBMISSION' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF v_status NOT IN ('REVIEWED', 'RETURNED') THEN
        RAISE EXCEPTION 'INVALID_REVIEW_STATUS' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF (p_score IS NULL) <> (p_max_score IS NULL) THEN
        RAISE EXCEPTION 'SCORE_AND_MAX_SCORE_MUST_BE_PROVIDED_TOGETHER' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF p_score IS NOT NULL AND (p_score < 0 OR p_max_score <= 0 OR p_score > p_max_score) THEN
        RAISE EXCEPTION 'INVALID_REVIEW_SCORE' USING ERRCODE = 'check_violation';
    END IF;
    IF v_feedback IS NOT NULL AND char_length(v_feedback) > 2000 THEN
        RAISE EXCEPTION 'FEEDBACK_TOO_LONG' USING ERRCODE = 'string_data_right_truncation';
    END IF;

    UPDATE public.homework_submissions
       SET status = v_status,
           score = p_score,
           max_score = p_max_score,
           feedback = v_feedback,
           reviewed_at = now(),
           reviewed_by = v_uid
     WHERE id = p_submission_id;

    PERFORM public.fanout_student_event_to_family(
        v_submission.teacher_student_id,
        v_submission.teacher_id,
        'HOMEWORK_REVIEWED',
        CASE WHEN v_status = 'REVIEWED' THEN 'تم تصحيح واجبك' ELSE 'مطلوب مراجعة الواجب' END,
        CASE
            WHEN v_status = 'RETURNED' THEN 'أعاد المعلم الواجب مع ملاحظات للمراجعة.'
            WHEN p_score IS NOT NULL THEN 'تم تسجيل درجتك: ' || p_score::text || ' من ' || p_max_score::text
            ELSE 'راجع ملاحظات المعلم على الواجب.'
        END,
        jsonb_build_object(
            'submission_id', p_submission_id,
            'homework_id', v_submission.homework_id,
            'status', v_status,
            'score', p_score,
            'max_score', p_max_score,
            'destination', 'HOMEWORK',
            'dedupe_suffix', v_status || ':' || COALESCE(p_score::text, 'NO_SCORE')
        ),
        'homework_submissions',
        p_submission_id,
        true
    );
    RETURN p_submission_id;
END;
$function$;

REVOKE ALL ON FUNCTION public.review_student_homework_submission(uuid, numeric, numeric, text, text)
    FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.review_student_homework_submission(uuid, numeric, numeric, text, text)
    TO authenticated;
