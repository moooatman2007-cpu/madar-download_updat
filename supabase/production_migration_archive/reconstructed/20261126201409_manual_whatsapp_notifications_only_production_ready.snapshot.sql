-- RECONSTRUCTION SNAPSHOT ONLY — NOT THE ORIGINAL MIGRATION SOURCE.
-- Read-only reverse engineering from the live production database on 12 December 2026.
-- Supabase project: oknpfsvmopdsgsfbbdcs
-- The migration history stores version/name metadata, not the historical SQL payload.
-- This current-state snapshot is not byte-identical evidence of what was executed at
-- the historical migration version. It must NEVER be applied to any database.
-- This file intentionally lives outside supabase/migrations/.

-- Related registered production migration:
-- 20261126201409_manual_whatsapp_notifications_only_production_ready
--
-- Current live event tables contain these manual-send gate fields. The ALTER statements
-- below only describe the observed columns; they are not a recovered original DDL script.
alter table public.notification_events
  add column if not exists manual_send_requested_at timestamptz,
  add column if not exists manual_send_requested_by uuid,
  add column if not exists manual_send_request_key text;
alter table public.homework_notification_events
  add column if not exists manual_send_requested_at timestamptz,
  add column if not exists manual_send_requested_by uuid,
  add column if not exists manual_send_request_key text;
alter table public.recitation_notification_events
  add column if not exists manual_send_requested_at timestamptz,
  add column if not exists manual_send_requested_by uuid,
  add column if not exists manual_send_request_key text;
alter table public.exam_notification_events
  add column if not exists manual_send_requested_at timestamptz,
  add column if not exists manual_send_requested_by uuid,
  add column if not exists manual_send_request_key text;
alter table public.monthly_report_notification_events
  add column if not exists manual_send_requested_at timestamptz,
  add column if not exists manual_send_requested_by uuid,
  add column if not exists manual_send_request_key text;

-- Current live definition of the manual-only worker claim core.
-- Current observed function ACL: {postgres=X/postgres,service_role=X/postgres}
CREATE OR REPLACE FUNCTION public.claim_notification_event_v2_core(p_event_type text, p_teacher_id uuid DEFAULT NULL::uuid)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_meta jsonb := public.notification_event_metadata_v2(p_event_type);
  v_table text;
  v_event jsonb;
  v_claimed jsonb;
  v_id uuid;
  v_teacher uuid;
  v_student uuid;
  v_attempt integer;
  v_attempt_number integer;
  v_token uuid := gen_random_uuid();
  v_logical text;
  v_provider text;
  v_attempt_id uuid;
  v_approval text := '';
BEGIN
  IF v_meta IS NULL THEN
    RAISE EXCEPTION 'Unsupported notification event type: %', p_event_type;
  END IF;

  v_table := v_meta->>'table_name';

  IF upper(trim(p_event_type)) = 'RECITATION' THEN
    v_approval := ' and e.teacher_approved = true ';
  END IF;

  EXECUTE format(
    'select to_jsonb(e)
       from public.%I e
      where e.status = $1
        and e.attempts < 3
        and ($2::uuid is null or e.teacher_id = $2::uuid)
        and e.manual_send_requested_at is not null
        and e.manual_send_requested_by is not null
        and e.manual_send_request_key is not null
        %s
        and exists (
          select 1 from public.students s
          where s.id = e.student_id and s.teacher_id = e.teacher_id
        )
        and exists (
          select 1 from public.teachers t
          where t.id = e.teacher_id
            and t.account_status = ''active''
            and t.subscription_end_date is not null
            and t.subscription_end_date >= now()
        )
      order by e.created_at, e.id
      limit 1
      for update of e skip locked',
    v_table,
    v_approval
  )
  INTO v_event
  USING 'PENDING', p_teacher_id;

  IF v_event IS NULL THEN
    RETURN NULL;
  END IF;

  v_id := (v_event->>'id')::uuid;
  v_teacher := (v_event->>'teacher_id')::uuid;
  v_student := (v_event->>'student_id')::uuid;
  v_logical := public.notification_logical_key_v2(upper(trim(p_event_type)), v_id);
  v_provider := public.notification_provider_idempotency_key_v2(v_logical);

  -- Never send again while an earlier attempt may already have reached WAHA.
  -- Confirmed failures remain retryable; unresolved/sent attempts do not.
  IF EXISTS (
    SELECT 1
    FROM public.notification_delivery_attempts a
    WHERE a.event_type = upper(trim(p_event_type))
      AND a.event_id = v_id
      AND a.provider_status IN ('SENT', 'SENDING', 'UNKNOWN', 'ACCEPTED')
  ) THEN
    RAISE EXCEPTION
      'A previous delivery attempt for event % is sent or unresolved; reconcile it before retrying',
      v_id;
  END IF;

  -- attempt_number is lifetime-monotonic per logical notification.
  -- Event.attempts remains a per-manual-request retry counter, reset by the
  -- authenticated request_manual_whatsapp_notification RPC.
  SELECT COALESCE(MAX(a.attempt_number), 0) + 1
    INTO v_attempt_number
  FROM public.notification_delivery_attempts a
  WHERE a.logical_notification_key = v_logical;

  EXECUTE format(
    'update public.%I e
        set status = $1,
            attempts = e.attempts + 1,
            claim_token = $2,
            processing_started_at = now(),
            updated_at = now()
      where e.id = $3
        and e.status = $4
        and e.manual_send_requested_at is not null
        and e.manual_send_requested_by is not null
        and e.manual_send_request_key is not null
      returning to_jsonb(e)',
    v_table
  )
  INTO v_claimed
  USING 'PROCESSING', v_token, v_id, 'PENDING';

  IF v_claimed IS NULL THEN
    RAISE EXCEPTION 'Event changed before claim: %', v_id;
  END IF;

  v_attempt := (v_claimed->>'attempts')::integer;

  INSERT INTO public.notification_delivery_logicals (
    logical_notification_key,
    event_type,
    event_id,
    teacher_id,
    student_id,
    provider_name,
    provider_idempotency_key
  )
  VALUES (
    v_logical,
    upper(trim(p_event_type)),
    v_id,
    v_teacher,
    v_student,
    'WAHA',
    v_provider
  )
  ON CONFLICT (event_type, event_id)
  DO UPDATE SET updated_at = now();

  INSERT INTO public.notification_delivery_attempts (
    logical_notification_key,
    event_type,
    event_id,
    teacher_id,
    student_id,
    attempt_number,
    provider_name,
    provider_idempotency_key,
    claim_token,
    provider_status,
    reconciliation_status
  )
  VALUES (
    v_logical,
    upper(trim(p_event_type)),
    v_id,
    v_teacher,
    v_student,
    v_attempt_number,
    'WAHA',
    v_provider,
    v_token,
    'NOT_STARTED',
    'NOT_REQUIRED'
  )
  RETURNING attempt_id INTO v_attempt_id;

  RETURN jsonb_build_object(
    'event', v_claimed,
    'attempt_id', v_attempt_id,
    'claim_token', v_token,
    'attempt_number', v_attempt_number,
    'logical_notification_key', v_logical,
    'provider_idempotency_key', v_provider
  );
END;
$function$


-- This is a present-day definition snapshot, not an exact reconstruction of the
-- historical migration's other table policies, helper functions, or statements.
