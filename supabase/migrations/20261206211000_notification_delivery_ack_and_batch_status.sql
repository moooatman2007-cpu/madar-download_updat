-- Durable WhatsApp device-delivery acknowledgements and exact batch accounting.
begin;

alter table public.notification_delivery_attempts
  add column if not exists provider_ack smallint,
  add column if not exists provider_ack_name text,
  add column if not exists device_delivered_at timestamptz,
  add column if not exists recipient_read_at timestamptz;

do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conrelid = 'public.notification_delivery_attempts'::regclass
      and conname = 'notification_delivery_attempts_provider_ack_check'
  ) then
    alter table public.notification_delivery_attempts
      add constraint notification_delivery_attempts_provider_ack_check
      check (provider_ack is null or provider_ack between -1 and 4);
  end if;
end;
$$;

-- This short-lived buffer handles the race where WhatsApp emits message.ack
-- before the sender has persisted the provider message ID on its attempt row.
create table if not exists public.waha_notification_message_ack_buffer (
  teacher_id uuid not null,
  session_name text not null,
  provider_message_id text not null,
  provider_ack smallint not null check (provider_ack between -1 and 4),
  provider_ack_name text,
  first_seen_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '10 minutes'),
  primary key (teacher_id, session_name, provider_message_id)
);

alter table public.waha_notification_message_ack_buffer enable row level security;
revoke all on table public.waha_notification_message_ack_buffer from public, anon, authenticated;
grant all on table public.waha_notification_message_ack_buffer to service_role;

create or replace function public.attach_buffered_waha_ack_to_attempt()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_ack smallint;
  v_ack_name text;
  v_session_name text;
begin
  if new.provider_message_id is null or btrim(new.provider_message_id) = '' then
    return new;
  end if;

  select s.session_name into v_session_name
  from public.teacher_whatsapp_sessions s
  where s.teacher_id = new.teacher_id
  limit 1;

  if v_session_name is null then
    return new;
  end if;

  select b.provider_ack, b.provider_ack_name
    into v_ack, v_ack_name
  from public.waha_notification_message_ack_buffer b
  where b.teacher_id = new.teacher_id
    and b.session_name = v_session_name
    and b.provider_message_id = new.provider_message_id
    and b.expires_at > now()
  limit 1;

  if v_ack is not null then
    update public.notification_delivery_attempts a
    set provider_ack = case
          when a.provider_ack is null or v_ack > a.provider_ack then v_ack
          else a.provider_ack
        end,
        provider_ack_name = case
          when a.provider_ack is null or v_ack > a.provider_ack then v_ack_name
          else a.provider_ack_name
        end,
        device_delivered_at = case
          when v_ack >= 2 then coalesce(a.device_delivered_at, now())
          else a.device_delivered_at
        end,
        recipient_read_at = case
          when v_ack >= 3 then coalesce(a.recipient_read_at, now())
          else a.recipient_read_at
        end,
        updated_at = now()
    where a.attempt_id = new.attempt_id;

    delete from public.waha_notification_message_ack_buffer b
    where b.teacher_id = new.teacher_id
      and b.session_name = v_session_name
      and b.provider_message_id = new.provider_message_id;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_attach_buffered_waha_ack_to_attempt
  on public.notification_delivery_attempts;

create trigger trg_attach_buffered_waha_ack_to_attempt
after insert or update of provider_message_id
on public.notification_delivery_attempts
for each row
execute function public.attach_buffered_waha_ack_to_attempt();

create or replace function public.record_waha_message_ack_v1(
  p_session_name text,
  p_provider_message_id text,
  p_ack integer,
  p_ack_name text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_teacher_id uuid;
  v_updated integer := 0;
  v_ack_name text := nullif(btrim(coalesce(p_ack_name, '')), '');
begin
  if p_session_name is null or btrim(p_session_name) = ''
     or p_provider_message_id is null or btrim(p_provider_message_id) = ''
     or p_ack is null or p_ack < -1 or p_ack > 4 then
    raise exception 'Invalid WAHA acknowledgement payload' using errcode = '22023';
  end if;

  select s.teacher_id into v_teacher_id
  from public.teacher_whatsapp_sessions s
  where s.session_name = p_session_name
  limit 1;

  if v_teacher_id is null then
    raise exception 'Unknown WAHA session' using errcode = 'P0002';
  end if;

  delete from public.waha_notification_message_ack_buffer
  where expires_at <= now();

  update public.notification_delivery_attempts a
  set provider_ack = case
        when a.provider_ack is null or p_ack > a.provider_ack then p_ack::smallint
        else a.provider_ack
      end,
      provider_ack_name = case
        when a.provider_ack is null or p_ack > a.provider_ack then v_ack_name
        else a.provider_ack_name
      end,
      device_delivered_at = case
        when p_ack >= 2 then coalesce(a.device_delivered_at, now())
        else a.device_delivered_at
      end,
      recipient_read_at = case
        when p_ack >= 3 then coalesce(a.recipient_read_at, now())
        else a.recipient_read_at
      end,
      updated_at = now()
  where a.teacher_id = v_teacher_id
    and a.provider_message_id = p_provider_message_id;

  get diagnostics v_updated = row_count;

  if v_updated = 0 then
    insert into public.waha_notification_message_ack_buffer (
      teacher_id, session_name, provider_message_id, provider_ack,
      provider_ack_name, first_seen_at, updated_at, expires_at
    )
    values (
      v_teacher_id, p_session_name, p_provider_message_id, p_ack::smallint,
      v_ack_name, now(), now(), now() + interval '10 minutes'
    )
    on conflict (teacher_id, session_name, provider_message_id)
    do update set
      provider_ack = case
        when excluded.provider_ack > waha_notification_message_ack_buffer.provider_ack
          then excluded.provider_ack
        else waha_notification_message_ack_buffer.provider_ack
      end,
      provider_ack_name = case
        when excluded.provider_ack > waha_notification_message_ack_buffer.provider_ack
          then excluded.provider_ack_name
        else waha_notification_message_ack_buffer.provider_ack_name
      end,
      updated_at = now(),
      expires_at = now() + interval '10 minutes';
  end if;

  return jsonb_build_object(
    'ok', true,
    'matched_attempts', v_updated,
    'buffered', v_updated = 0,
    'ack', p_ack,
    'ack_name', v_ack_name
  );
end;
$$;

revoke all on function public.record_waha_message_ack_v1(text, text, integer, text)
  from public, anon, authenticated;
grant execute on function public.record_waha_message_ack_v1(text, text, integer, text)
  to service_role;

-- Return delivery status for the exact recipients in a teacher's batch.
-- DEVICE (ack >= 2) is the delivery confirmation; SERVER (ack = 1) is not.
create or replace function public.get_manual_whatsapp_delivery_status(p_items jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_actor uuid := auth.uid();
  v_item jsonb;
  v_type text;
  v_source_id uuid;
  v_key text;
  v_seen jsonb := '{}'::jsonb;
  v_table text;
  v_source_column text;
  v_event_id uuid;
  v_teacher_id uuid;
  v_event_status text;
  v_attempt_status text;
  v_reconciliation_status text;
  v_ack smallint;
  v_ack_name text;
  v_delivered_at timestamptz;
  v_read_at timestamptz;
  v_state text;
  v_items jsonb := '[]'::jsonb;
  v_total integer := 0;
  v_delivered integer := 0;
  v_pending integer := 0;
  v_failed integer := 0;
begin
  if v_actor is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;
  if p_items is null or jsonb_typeof(p_items) <> 'array'
     or jsonb_array_length(p_items) > 500 then
    raise exception 'p_items must be a JSON array with at most 500 items'
      using errcode = '22023';
  end if;

  for v_item in select value from jsonb_array_elements(p_items)
  loop
    v_type := upper(trim(coalesce(v_item->>'event_type', '')));
    begin
      v_source_id := (v_item->>'source_id')::uuid;
    exception when others then
      raise exception 'Invalid notification source_id' using errcode = '22023';
    end;

    case v_type
      when 'ABSENCE' then
        v_table := 'notification_events'; v_source_column := 'attendance_id';
      when 'HOMEWORK' then
        v_table := 'homework_notification_events'; v_source_column := 'homework_id';
      when 'RECITATION' then
        v_table := 'recitation_notification_events'; v_source_column := 'recitation_id';
      when 'EXAM' then
        v_table := 'exam_notification_events'; v_source_column := 'exam_id';
      when 'MONTHLY_REPORT' then
        v_table := 'monthly_report_notification_events'; v_source_column := 'monthly_report_id';
      else
        raise exception 'Unsupported notification type' using errcode = '22023';
    end case;

    v_key := v_type || ':' || v_source_id::text;
    if v_seen ? v_key then
      continue;
    end if;
    v_seen := v_seen || jsonb_build_object(v_key, true);

    v_event_id := null;
    v_teacher_id := null;
    v_event_status := null;
    v_attempt_status := null;
    v_reconciliation_status := null;
    v_ack := null;
    v_ack_name := null;
    v_delivered_at := null;
    v_read_at := null;

    execute format(
      'select id, teacher_id, status from public.%I where %I = $1 limit 1',
      v_table, v_source_column
    )
    into v_event_id, v_teacher_id, v_event_status
    using v_source_id;

    if v_event_id is null then
      v_state := 'NOT_FOUND';
    else
      if v_actor <> v_teacher_id
         and not coalesce(public.has_active_teacher_secretary_access(v_teacher_id, 'send_whatsapp'), false) then
        raise exception 'Not authorized to view this notification batch'
          using errcode = '42501';
      end if;

      select a.provider_status, a.reconciliation_status, a.provider_ack,
             a.provider_ack_name, a.device_delivered_at, a.recipient_read_at
      into v_attempt_status, v_reconciliation_status, v_ack,
           v_ack_name, v_delivered_at, v_read_at
      from public.notification_delivery_attempts a
      where a.event_type = v_type and a.event_id = v_event_id
      order by a.attempt_number desc, a.created_at desc
      limit 1;

      if coalesce(v_ack, -2) >= 2 then
        v_state := 'DELIVERED';
      elsif v_event_status = 'SENT' and v_ack = 1 then
        v_state := 'SENT_TO_SERVER';
      elsif v_event_status = 'SENT' then
        v_state := 'SENT_WAITING_ACK';
      elsif v_event_status = 'FAILED' then
        v_state := 'FAILED';
      elsif v_event_status = 'PROCESSING' then
        v_state := 'PROCESSING';
      elsif v_event_status = 'PENDING' then
        v_state := 'PENDING';
      else
        v_state := coalesce(v_event_status, 'UNKNOWN');
      end if;
    end if;

    v_total := v_total + 1;
    if v_state = 'DELIVERED' then
      v_delivered := v_delivered + 1;
    elsif v_state in ('PENDING', 'PROCESSING', 'SENT_TO_SERVER', 'SENT_WAITING_ACK') then
      v_pending := v_pending + 1;
    else
      v_failed := v_failed + 1;
    end if;

    v_items := v_items || jsonb_build_array(jsonb_build_object(
      'event_type', v_type,
      'source_id', v_source_id,
      'event_id', v_event_id,
      'event_status', v_event_status,
      'provider_status', v_attempt_status,
      'reconciliation_status', v_reconciliation_status,
      'provider_ack', v_ack,
      'provider_ack_name', v_ack_name,
      'delivered_at', v_delivered_at,
      'read_at', v_read_at,
      'delivery_state', v_state
    ));
  end loop;

  return jsonb_build_object(
    'total_count', v_total,
    'delivered_count', v_delivered,
    'pending_count', v_pending,
    'failed_count', v_failed,
    'items', v_items
  );
end;
$$;

revoke all on function public.get_manual_whatsapp_delivery_status(jsonb)
  from public, anon;
grant execute on function public.get_manual_whatsapp_delivery_status(jsonb)
  to authenticated, service_role;

-- Make a repeat tap for the same stable request key idempotent while its event
-- is already queued or in-flight. A different key remains blocked.
create or replace function public.request_manual_whatsapp_notification(
  p_event_type text, p_source_id uuid, p_request_key text
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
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

  if v_status = 'SENT' then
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
$function$;

revoke all on function public.request_manual_whatsapp_notification(text, uuid, text)
  from public, anon;
grant execute on function public.request_manual_whatsapp_notification(text, uuid, text)
  to authenticated, service_role;

commit;
