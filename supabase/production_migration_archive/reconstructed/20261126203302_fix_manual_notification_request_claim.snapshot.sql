-- RECONSTRUCTION SNAPSHOT ONLY — NOT THE ORIGINAL MIGRATION SOURCE.
-- Read-only reverse engineering from the live production database on 12 December 2026.
-- Supabase project: oknpfsvmopdsgsfbbdcs
-- The migration history stores version/name metadata, not the historical SQL payload.
-- This current-state snapshot is not byte-identical evidence of what was executed at
-- the historical migration version. It must NEVER be applied to any database.
-- This file intentionally lives outside supabase/migrations/.

-- Related registered production migration:
-- 20261126203302_fix_manual_notification_request_claim
--
-- Current live definition of the manual request RPC, captured using pg_get_functiondef.
-- Current observed function ACL: {postgres=X/postgres,authenticated=X/postgres,service_role=X/postgres}
-- Current function reads the latest provider_ack and only treats SENT as already sent
-- when the latest ACK is not -1 (WAHA confirmed non-delivery).
CREATE OR REPLACE FUNCTION public.request_manual_whatsapp_notification(p_event_type text, p_source_id uuid, p_request_key text)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
declare
  v_actor uuid := auth.uid();
  v_type text := upper(trim(coalesce(p_event_type, '')));
  v_teacher uuid;
  v_student uuid;
  v_org uuid;
  v_table text;
  v_source_column text;
  v_event_id uuid;
  v_status text;
  v_approved boolean;
  v_manual_requested_at timestamptz;
  v_manual_requested_by uuid;
  v_manual_request_key text;
  v_last_provider_ack smallint;
  v_is_owner boolean := false;
  v_approval_update text := '';
begin
  if v_actor is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;
  if p_source_id is null or p_request_key is null
     or length(trim(p_request_key)) = 0 or length(p_request_key) > 200 then
    raise exception 'Invalid manual notification request' using errcode = '22023';
  end if;

  case v_type
    when 'ABSENCE', 'NOTIFICATION_EVENTS' then
      v_table := 'notification_events'; v_source_column := 'attendance_id';
      select a.teacher_id, a.student_id, a.organization_id into v_teacher, v_student, v_org
      from public.attendance a where a.id = p_source_id and a.status = 'ABSENT';
    when 'HOMEWORK', 'HOMEWORK_NOTIFICATION_EVENTS' then
      v_table := 'homework_notification_events'; v_source_column := 'homework_id';
      select h.teacher_id, h.student_id, h.organization_id into v_teacher, v_student, v_org
      from public.homework h where h.id = p_source_id;
    when 'RECITATION', 'RECITATION_NOTIFICATION_EVENTS' then
      v_table := 'recitation_notification_events'; v_source_column := 'recitation_id';
      select r.teacher_id, r.student_id, r.organization_id into v_teacher, v_student, v_org
      from public.recitations r where r.id = p_source_id;
    when 'EXAM', 'EXAM_NOTIFICATION_EVENTS' then
      v_table := 'exam_notification_events'; v_source_column := 'exam_id';
      select e.teacher_id, e.student_id, e.organization_id into v_teacher, v_student, v_org
      from public.exams e where e.id = p_source_id;
    when 'MONTHLY_REPORT', 'MONTHLY_REPORT_NOTIFICATION_EVENTS' then
      v_table := 'monthly_report_notification_events'; v_source_column := 'monthly_report_id';
      select m.teacher_id, m.student_id, m.organization_id into v_teacher, v_student, v_org
      from public.monthly_reports m where m.id = p_source_id;
    else
      raise exception 'Unsupported notification type' using errcode = '22023';
  end case;

  if v_teacher is null or v_student is null then
    raise exception 'Source record is missing or not eligible' using errcode = 'P0002';
  end if;

  v_is_owner := v_actor = v_teacher;
  if v_is_owner then
    if not public.is_active_teacher() then
      raise exception 'Teacher is not active' using errcode = '42501';
    end if;
  elsif not public.has_active_teacher_secretary_access(v_teacher, 'send_whatsapp') then
    raise exception 'Not authorized to send this notification' using errcode = '42501';
  end if;

  execute format(
    'select id, status, %s, manual_send_requested_at, manual_send_requested_by, manual_send_request_key
       from public.%I where %I = $1 and teacher_id = $2 limit 1',
    case when v_table = 'recitation_notification_events' then 'teacher_approved' else 'null::boolean' end,
    v_table, v_source_column
  ) into v_event_id, v_status, v_approved, v_manual_requested_at, v_manual_requested_by, v_manual_request_key
    using p_source_id, v_teacher;

  if v_event_id is not null then
    select a.provider_ack
      into v_last_provider_ack
    from public.notification_delivery_attempts a
    where a.event_type = v_type
      and a.event_id = v_event_id
    order by a.attempt_number desc, a.created_at desc
    limit 1;
  end if;

  if v_status = 'SENT' and v_last_provider_ack is distinct from -1 then
    return jsonb_build_object('ok', true, 'already_sent', true, 'status', 'SENT', 'event_id', v_event_id);
  elsif v_status = 'PROCESSING'
     or (v_status = 'PENDING' and (v_manual_requested_at is not null
        or v_manual_requested_by is not null or v_manual_request_key is not null)) then
    if v_manual_request_key = p_request_key then
      return jsonb_build_object(
        'ok', true, 'already_sent', false, 'idempotent', true,
        'status', v_status, 'event_id', v_event_id, 'manual_retry', false
      );
    end if;
    raise exception 'A manual notification request is already in progress' using errcode = '55000';
  end if;

  if v_table = 'recitation_notification_events' and not v_is_owner and coalesce(v_approved, false) = false then
    raise exception 'Recitation notification requires teacher approval' using errcode = '42501';
  end if;

  if v_event_id is null then
    if v_table = 'exam_notification_events' then
      execute format(
        'insert into public.%I (teacher_id, student_id, %I, status, attempts, manual_send_requested_at, manual_send_requested_by, manual_send_request_key) values ($1,$2,$3,''PENDING'',0,now(),$4,$5) returning id',
        v_table, v_source_column
      ) into v_event_id using v_teacher, v_student, p_source_id, v_actor, p_request_key;
    elsif v_table = 'recitation_notification_events' then
      execute format(
        'insert into public.%I (teacher_id, student_id, %I, status, attempts, teacher_approved, approved_by, approved_at, manual_send_requested_at, manual_send_requested_by, manual_send_request_key, organization_id) values ($1,$2,$3,''PENDING'',0,$4,$5,case when $4 then now() else null end,now(),$6,$7,$8) returning id',
        v_table, v_source_column
      ) into v_event_id using v_teacher, v_student, p_source_id, v_is_owner, case when v_is_owner then v_actor else null end, v_actor, p_request_key, v_org;
    else
      execute format(
        'insert into public.%I (teacher_id, student_id, %I, status, attempts, manual_send_requested_at, manual_send_requested_by, manual_send_request_key, organization_id) values ($1,$2,$3,''PENDING'',0,now(),$4,$5,$6) returning id',
        v_table, v_source_column
      ) into v_event_id using v_teacher, v_student, p_source_id, v_actor, p_request_key, v_org;
    end if;
  else
    v_approval_update := case
      when v_table = 'recitation_notification_events' and v_is_owner
        then 'teacher_approved=true, approved_by=$1, approved_at=now(),'
      else ''
    end;
    execute format(
      'update public.%I
          set status=''PENDING'', attempts=0, sent_at=null, last_error=null,
              processing_started_at=null, claim_token=null,
              %s
              manual_send_requested_at=now(), manual_send_requested_by=$1,
              manual_send_request_key=$2, updated_at=now()
        where id=$3',
      v_table, v_approval_update
    ) using v_actor, p_request_key, v_event_id;
  end if;

  return jsonb_build_object('ok', true, 'already_sent', false, 'status', 'PENDING', 'event_id', v_event_id);
end;
$function$


-- This is a present-day function snapshot, not proof of the exact historical patch.
