-- Teacher review workflow for student homework submissions.
-- Direct table writes remain disabled; all review writes go through this scoped RPC.

ALTER TABLE public.homework_submissions
    ADD COLUMN IF NOT EXISTS score numeric(8,2),
    ADD COLUMN IF NOT EXISTS max_score numeric(8,2),
    ADD COLUMN IF NOT EXISTS feedback text,
    ADD COLUMN IF NOT EXISTS reviewed_at timestamptz,
    ADD COLUMN IF NOT EXISTS reviewed_by uuid REFERENCES auth.users(id) ON DELETE SET NULL;

DO $migration$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.homework_submissions'::regclass
          AND conname = 'homework_submissions_review_score_check'
    ) THEN
        ALTER TABLE public.homework_submissions
            ADD CONSTRAINT homework_submissions_review_score_check
            CHECK (
                (score IS NULL AND max_score IS NULL)
                OR (score IS NOT NULL AND max_score IS NOT NULL
                    AND score >= 0 AND max_score > 0 AND score <= max_score)
            );
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.homework_submissions'::regclass
          AND conname = 'homework_submissions_feedback_length_check'
    ) THEN
        ALTER TABLE public.homework_submissions
            ADD CONSTRAINT homework_submissions_feedback_length_check
            CHECK (feedback IS NULL OR char_length(feedback) <= 2000);
    END IF;
END;
$migration$;

CREATE INDEX IF NOT EXISTS idx_homework_submissions_teacher_student_submitted
    ON public.homework_submissions (teacher_id, teacher_student_id, submitted_at DESC);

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
    IF p_submission_id IS NULL THEN
        RAISE EXCEPTION 'INVALID_SUBMISSION_ID' USING ERRCODE = 'invalid_parameter_value';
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
    RETURN p_submission_id;
END;
$function$;

REVOKE ALL ON FUNCTION public.review_student_homework_submission(uuid, numeric, numeric, text, text)
    FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.review_student_homework_submission(uuid, numeric, numeric, text, text)
    TO authenticated;
