CREATE OR REPLACE FUNCTION public.list_notification_sent_reconciliation_candidates_v1(
  p_teacher_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 50
)
RETURNS TABLE (
  attempt_id uuid,
  claim_token uuid,
  event_type text,
  event_id uuid,
  teacher_id uuid,
  student_id uuid,
  provider_message_id text,
  source_id uuid
)
LANGUAGE sql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
  SELECT
    candidates.attempt_id,
    candidates.claim_token,
    candidates.event_type,
    candidates.event_id,
    candidates.teacher_id,
    candidates.student_id,
    candidates.provider_message_id,
    candidates.source_id
  FROM (
    SELECT
      a.attempt_id, a.claim_token, a.event_type, a.event_id,
      a.teacher_id, a.student_id, a.provider_message_id,
      e.attendance_id AS source_id,
      a.updated_at
    FROM public.notification_delivery_attempts a
    JOIN public.notification_events e
      ON e.id = a.event_id
     AND e.claim_token = a.claim_token
    WHERE a.event_type = 'ABSENCE'
      AND a.provider_status = 'SENT'
      AND a.reconciliation_status = 'CONFIRMED_SENT'
      AND a.provider_message_id IS NOT NULL
      AND e.status = 'FAILED'
      AND e.manual_send_requested_at IS NOT NULL
      AND e.manual_send_requested_by IS NOT NULL
      AND e.manual_send_request_key IS NOT NULL
      AND (p_teacher_id IS NULL OR a.teacher_id = p_teacher_id)

    UNION ALL

    SELECT
      a.attempt_id, a.claim_token, a.event_type, a.event_id,
      a.teacher_id, a.student_id, a.provider_message_id,
      e.homework_id AS source_id,
      a.updated_at
    FROM public.notification_delivery_attempts a
    JOIN public.homework_notification_events e
      ON e.id = a.event_id
     AND e.claim_token = a.claim_token
    WHERE a.event_type = 'HOMEWORK'
      AND a.provider_status = 'SENT'
      AND a.reconciliation_status = 'CONFIRMED_SENT'
      AND a.provider_message_id IS NOT NULL
      AND e.status = 'FAILED'
      AND e.manual_send_requested_at IS NOT NULL
      AND e.manual_send_requested_by IS NOT NULL
      AND e.manual_send_request_key IS NOT NULL
      AND (p_teacher_id IS NULL OR a.teacher_id = p_teacher_id)

    UNION ALL

    SELECT
      a.attempt_id, a.claim_token, a.event_type, a.event_id,
      a.teacher_id, a.student_id, a.provider_message_id,
      e.recitation_id AS source_id,
      a.updated_at
    FROM public.notification_delivery_attempts a
    JOIN public.recitation_notification_events e
      ON e.id = a.event_id
     AND e.claim_token = a.claim_token
    WHERE a.event_type = 'RECITATION'
      AND a.provider_status = 'SENT'
      AND a.reconciliation_status = 'CONFIRMED_SENT'
      AND a.provider_message_id IS NOT NULL
      AND e.status = 'FAILED'
      AND e.manual_send_requested_at IS NOT NULL
      AND e.manual_send_requested_by IS NOT NULL
      AND e.manual_send_request_key IS NOT NULL
      AND (p_teacher_id IS NULL OR a.teacher_id = p_teacher_id)

    UNION ALL

    SELECT
      a.attempt_id, a.claim_token, a.event_type, a.event_id,
      a.teacher_id, a.student_id, a.provider_message_id,
      e.exam_id AS source_id,
      a.updated_at
    FROM public.notification_delivery_attempts a
    JOIN public.exam_notification_events e
      ON e.id = a.event_id
     AND e.claim_token = a.claim_token
    WHERE a.event_type = 'EXAM'
      AND a.provider_status = 'SENT'
      AND a.reconciliation_status = 'CONFIRMED_SENT'
      AND a.provider_message_id IS NOT NULL
      AND e.status = 'FAILED'
      AND e.manual_send_requested_at IS NOT NULL
      AND e.manual_send_requested_by IS NOT NULL
      AND e.manual_send_request_key IS NOT NULL
      AND (p_teacher_id IS NULL OR a.teacher_id = p_teacher_id)

    UNION ALL

    SELECT
      a.attempt_id, a.claim_token, a.event_type, a.event_id,
      a.teacher_id, a.student_id, a.provider_message_id,
      e.monthly_report_id AS source_id,
      a.updated_at
    FROM public.notification_delivery_attempts a
    JOIN public.monthly_report_notification_events e
      ON e.id = a.event_id
     AND e.claim_token = a.claim_token
    WHERE a.event_type = 'MONTHLY_REPORT'
      AND a.provider_status = 'SENT'
      AND a.reconciliation_status = 'CONFIRMED_SENT'
      AND a.provider_message_id IS NOT NULL
      AND e.status = 'FAILED'
      AND e.manual_send_requested_at IS NOT NULL
      AND e.manual_send_requested_by IS NOT NULL
      AND e.manual_send_request_key IS NOT NULL
      AND (p_teacher_id IS NULL OR a.teacher_id = p_teacher_id)
  ) AS candidates
  ORDER BY candidates.updated_at DESC, candidates.attempt_id
  LIMIT GREATEST(1, LEAST(COALESCE(p_limit, 50), 100));
$function$;

REVOKE ALL ON FUNCTION public.list_notification_sent_reconciliation_candidates_v1(uuid, integer)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.list_notification_sent_reconciliation_candidates_v1(uuid, integer)
  TO service_role;
