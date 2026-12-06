-- Finalize attempts that are durably known not to have been sent.
-- This clears the PROCESSING lease and leaves the event in FAILED so the
-- teacher can correct the issue and explicitly request another send.

CREATE OR REPLACE FUNCTION public.finalize_notification_failed_v2(
  p_attempt_id uuid,
  p_claim_token uuid,
  p_event_id uuid,
  p_event_type text,
  p_provider_error text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_meta jsonb := public.notification_event_metadata_v2(p_event_type);
  v_table_name text;
  v_event jsonb;
  v_attempt public.notification_delivery_attempts;
  v_rows integer;
  v_error text;
BEGIN
  IF v_meta IS NULL THEN
    RAISE EXCEPTION 'Unsupported notification event type: %', p_event_type;
  END IF;

  v_table_name := v_meta->>'table_name';
  IF v_table_name IS NULL THEN
    RAISE EXCEPTION 'Invalid notification event metadata';
  END IF;

  EXECUTE format(
    'SELECT to_jsonb(e) FROM public.%I e
      WHERE e.id = $1 AND e.claim_token = $2 AND e.status = $3
      FOR UPDATE',
    v_table_name
  )
  INTO v_event
  USING p_event_id, p_claim_token, 'PROCESSING';

  IF v_event IS NULL THEN
    RAISE EXCEPTION 'Event does not match current PROCESSING lease';
  END IF;

  SELECT * INTO v_attempt
  FROM public.notification_delivery_attempts
  WHERE attempt_id = p_attempt_id
    AND claim_token = p_claim_token
    AND event_id = p_event_id
    AND event_type = upper(trim(p_event_type))
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Attempt, event identity, or claim token is invalid';
  END IF;

  IF v_attempt.provider_status <> 'FAILED'
     OR v_attempt.reconciliation_status <> 'CONFIRMED_NOT_SENT' THEN
    RAISE EXCEPTION 'Only confirmed-not-sent attempts can finalize an event as FAILED';
  END IF;

  v_error := left(
    coalesce(nullif(trim(p_provider_error), ''), v_attempt.provider_error, 'Notification delivery failed'),
    4000
  );

  EXECUTE format(
    'UPDATE public.%I
        SET status = $1, processing_started_at = NULL, claim_token = NULL,
            last_error = $2, updated_at = now()
      WHERE id = $3 AND claim_token = $4 AND status = $5',
    v_table_name
  )
  USING 'FAILED', v_error, p_event_id, p_claim_token, 'PROCESSING';

  GET DIAGNOSTICS v_rows = ROW_COUNT;
  IF v_rows <> 1 THEN
    RAISE EXCEPTION 'Failed to finalize notification event failure state';
  END IF;

  RETURN jsonb_build_object(
    'success', true,
    'event_id', p_event_id,
    'attempt_id', p_attempt_id,
    'event_type', upper(trim(p_event_type)),
    'status', 'FAILED',
    'reconciliation_status', 'CONFIRMED_NOT_SENT'
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.finalize_notification_failed_v2(uuid, uuid, uuid, text, text)
FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.finalize_notification_failed_v2(uuid, uuid, uuid, text, text)
TO service_role;
