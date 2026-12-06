create or replace function public.get_manual_notification_delivery_status_v1(p_items jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
declare
  v_actor uuid := auth.uid();
  v_item jsonb;
  v_type text;
  v_event_id uuid;
  v_table text;
  v_teacher_id uuid;
  v_event_status text;
  v_requested_at timestamptz;
  v_requested_by uuid;
  v_request_key text;
  v_last_error text;
  v_attempt jsonb;
  v_ack integer;
  v_provider_status text;
  v_item_status text;
  v_seen jsonb := '{}'::jsonb;
  v_key text;
  v_items jsonb := '[]'::jsonb;
  v_input_count integer := 0;
  v_total integer := 0;
  v_delivered integer := 0;
  v_read integer := 0;
  v_server_sent integer := 0;
  v_failed integer := 0;
  v_pending integer := 0;
  v_missing integer := 0;
begin
  if v_actor is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;

  if p_items is null or jsonb_typeof(p_items) <> 'array'
     or jsonb_array_length(p_items) = 0
     or jsonb_array_length(p_items) > 500 then
    raise exception 'p_items must be a non-empty JSON array with at most 500 items'
      using errcode = '22023';
  end if;

  v_input_count := jsonb_array_length(p_items);

  for v_item in select value from jsonb_array_elements(p_items)
  loop
    v_type := upper(trim(coalesce(v_item->>'event_type', '')));
    begin
      v_event_id := (v_item->>'event_id')::uuid;
    exception when others then
      raise exception 'Invalid notification event_id' using errcode = '22023';
    end;

    if v_type in ('NOTIFICATION_EVENTS', 'NOTIFICATION_EVENTS_ABSENCE') then
      v_type := 'ABSENCE';
    elsif v_type = 'HOMEWORK_NOTIFICATION_EVENTS' then
      v_type := 'HOMEWORK';
    elsif v_type = 'RECITATION_NOTIFICATION_EVENTS' then
      v_type := 'RECITATION';
    elsif v_type = 'EXAM_NOTIFICATION_EVENTS' then
      v_type := 'EXAM';
    elsif v_type = 'MONTHLY_REPORT_NOTIFICATION_EVENTS' then
      v_type := 'MONTHLY_REPORT';
    end if;

    v_table := case v_type
      when 'ABSENCE' then 'notification_events'
      when 'HOMEWORK' then 'homework_notification_events'
      when 'RECITATION' then 'recitation_notification_events'
      when 'EXAM' then 'exam_notification_events'
      when 'MONTHLY_REPORT' then 'monthly_report_notification_events'
      else null
    end;

    if v_table is null then
      raise exception 'Unsupported notification event type: %', v_type
        using errcode = '22023';
    end if;

    v_key := v_type || ':' || v_event_id::text;
    if v_seen ? v_key then
      continue;
    end if;
    v_seen := v_seen || jsonb_build_object(v_key, true);

    v_teacher_id := null;
    v_event_status := null;
    v_requested_at := null;
    v_requested_by := null;
    v_request_key := null;
    v_last_error := null;
    v_attempt := null;

    execute format(
      'select e.teacher_id, e.status, e.manual_send_requested_at,
              e.manual_send_requested_by, e.manual_send_request_key, e.last_error,
              (select to_jsonb(a)
                 from public.notification_delivery_attempts a
                where a.event_type = $2 and a.event_id = e.id
                order by a.attempt_number desc, a.created_at desc
                limit 1)
         from public.%I e
        where e.id = $1',
      v_table
    )
    into v_teacher_id, v_event_status, v_requested_at,
         v_requested_by, v_request_key, v_last_error, v_attempt
    using v_event_id, v_type;

    v_total := v_total + 1;

    if v_teacher_id is null then
      v_missing := v_missing + 1;
      v_items := v_items || jsonb_build_array(jsonb_build_object(
        'event_type', v_type,
        'event_id', v_event_id,
        'status', 'MISSING'
      ));
      continue;
    end if;

    if v_teacher_id <> v_actor then
      raise exception 'Not authorized to inspect notification event %', v_event_id
        using errcode = '42501';
    end if;

    if v_requested_at is null or v_requested_by is null or v_request_key is null then
      raise exception 'Event % has no manual send authorization', v_event_id
        using errcode = '42501';
    end if;

    v_provider_status := coalesce(v_attempt->>'provider_status', '');
    v_ack := nullif(v_attempt->>'provider_ack', '')::integer;

    if v_ack = -1 then
      v_item_status := 'ACK_ERROR';
      v_failed := v_failed + 1;
    elsif v_ack >= 2 then
      v_item_status := case when v_ack >= 3 then 'READ' else 'DEVICE_DELIVERED' end;
      v_delivered := v_delivered + 1;
      if v_ack >= 3 then v_read := v_read + 1; end if;
    elsif v_event_status = 'FAILED' or v_provider_status = 'FAILED' then
      v_item_status := 'FAILED';
      v_failed := v_failed + 1;
    elsif v_provider_status = 'SENT' or v_event_status = 'SENT' then
      v_item_status := case when v_ack in (0, 1) then 'SERVER_ACKNOWLEDGED' else 'SENT_TO_SERVER' end;
      v_server_sent := v_server_sent + 1;
    elsif v_event_status = 'PROCESSING' or v_provider_status = 'SENDING' then
      v_item_status := 'SENDING';
      v_pending := v_pending + 1;
    else
      v_item_status := coalesce(v_event_status, 'PENDING');
      v_pending := v_pending + 1;
    end if;

    v_items := v_items || jsonb_build_array(jsonb_build_object(
      'event_type', v_type,
      'event_id', v_event_id,
      'event_status', v_event_status,
      'provider_status', nullif(v_provider_status, ''),
      'provider_ack', v_ack,
      'provider_ack_name', v_attempt->>'provider_ack_name',
      'provider_message_id', v_attempt->>'provider_message_id',
      'device_delivered_at', v_attempt->>'device_delivered_at',
      'recipient_read_at', v_attempt->>'recipient_read_at',
      'last_error', coalesce(v_last_error, v_attempt->>'provider_error'),
      'status', v_item_status
    ));
  end loop;

  return jsonb_build_object(
    'ok', true,
    'input_count', v_input_count,
    'total_count', v_total,
    'delivered_count', v_delivered,
    'read_count', v_read,
    'server_sent_count', v_server_sent,
    'failed_count', v_failed,
    'pending_count', v_pending,
    'missing_count', v_missing,
    'all_device_delivered', (v_total > 0 and v_delivered = v_total and v_missing = 0),
    'items', v_items
  );
end;
$function$;

revoke all on function public.get_manual_notification_delivery_status_v1(jsonb) from public;
revoke all on function public.get_manual_notification_delivery_status_v1(jsonb) from anon;
grant execute on function public.get_manual_notification_delivery_status_v1(jsonb) to authenticated, service_role;