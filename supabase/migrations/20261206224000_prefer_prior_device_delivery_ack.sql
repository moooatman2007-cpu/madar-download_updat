-- A prior DEVICE acknowledgement proves this logical notification was delivered.
begin;
CREATE OR REPLACE FUNCTION public.get_manual_whatsapp_delivery_status(p_items jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'pg_temp'
AS $function$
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
  v_manual_requested_at timestamptz;
  v_manual_requested_by uuid;
  v_manual_request_key text;
  v_manual_authorized boolean := false;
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
    v_manual_requested_at := null;
    v_manual_requested_by := null;
    v_manual_request_key := null;
    v_manual_authorized := false;
    v_attempt_status := null;
    v_reconciliation_status := null;
    v_ack := null;
    v_ack_name := null;
    v_delivered_at := null;
    v_read_at := null;

    execute format(
      'select id, teacher_id, status, manual_send_requested_at, manual_send_requested_by, manual_send_request_key from public.%I where %I = $1 limit 1',
      v_table, v_source_column
    )
    into v_event_id, v_teacher_id, v_event_status, v_manual_requested_at, v_manual_requested_by, v_manual_request_key
    using v_source_id;

    if v_event_id is null then
      v_state := 'NOT_FOUND';
    else
      if v_actor <> v_teacher_id
         and not coalesce(public.has_active_teacher_secretary_access(v_teacher_id, 'send_whatsapp'), false) then
        raise exception 'Not authorized to view this notification batch'
          using errcode = '42501';
      end if;

      v_manual_authorized := v_manual_requested_at is not null
        and v_manual_requested_by is not null
        and v_manual_request_key is not null;

      select a.provider_status, a.reconciliation_status, a.provider_ack,
             a.provider_ack_name, a.device_delivered_at, a.recipient_read_at
      into v_attempt_status, v_reconciliation_status, v_ack,
           v_ack_name, v_delivered_at, v_read_at
      from public.notification_delivery_attempts a
      where a.event_type = v_type and a.event_id = v_event_id
      order by (a.provider_ack >= 2) desc, a.attempt_number desc, a.created_at desc
      limit 1;

      if coalesce(v_ack, -2) >= 2 then
        v_state := 'DELIVERED';
      elsif v_ack = -1 then
        v_state := 'FAILED';
      elsif v_event_status = 'SENT' and v_ack = 1 then
        v_state := 'SENT_TO_SERVER';
      elsif v_event_status = 'SENT' then
        v_state := 'SENT_WAITING_ACK';
      elsif v_event_status = 'FAILED' then
        v_state := 'FAILED';
      elsif v_event_status in ('PROCESSING', 'PENDING') and not v_manual_authorized then
        v_state := 'NOT_QUEUED';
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
      'delivery_state', v_state,
      'manual_authorized', v_manual_authorized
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
$function$
;
revoke all on function public.get_manual_whatsapp_delivery_status(jsonb) from public, anon;
grant execute on function public.get_manual_whatsapp_delivery_status(jsonb) to authenticated, service_role;
commit;
