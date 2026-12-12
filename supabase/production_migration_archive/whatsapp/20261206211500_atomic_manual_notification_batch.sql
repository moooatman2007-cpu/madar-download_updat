-- Register a manual WhatsApp batch atomically, so a transport failure cannot
-- silently leave only part of a teacher's selected recipients queued.
begin;

create or replace function public.request_manual_whatsapp_notification_batch_v1(
  p_items jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
declare
  v_actor uuid := auth.uid();
  v_item jsonb;
  v_type text;
  v_source_id uuid;
  v_key text;
  v_request_key text;
  v_seen jsonb := '{}'::jsonb;
  v_result jsonb;
  v_items jsonb := '[]'::jsonb;
  v_unique_count integer := 0;
  v_requested_count integer := 0;
  v_idempotent_count integer := 0;
  v_already_sent_count integer := 0;
  v_input_count integer := 0;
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
      v_source_id := (v_item->>'source_id')::uuid;
    exception when others then
      raise exception 'Invalid notification source_id' using errcode = '22023';
    end;

    if v_type in ('NOTIFICATION_EVENTS') then v_type := 'ABSENCE'; end if;
    if v_type = 'HOMEWORK_NOTIFICATION_EVENTS' then v_type := 'HOMEWORK'; end if;
    if v_type = 'RECITATION_NOTIFICATION_EVENTS' then v_type := 'RECITATION'; end if;
    if v_type = 'EXAM_NOTIFICATION_EVENTS' then v_type := 'EXAM'; end if;
    if v_type = 'MONTHLY_REPORT_NOTIFICATION_EVENTS' then v_type := 'MONTHLY_REPORT'; end if;

    if v_type not in ('ABSENCE','HOMEWORK','RECITATION','EXAM','MONTHLY_REPORT') then
      raise exception 'Unsupported notification type' using errcode = '22023';
    end if;

    v_key := v_type || ':' || v_source_id::text;
    if v_seen ? v_key then
      continue;
    end if;
    v_seen := v_seen || jsonb_build_object(v_key, true);

    -- Preserve the stable key already used by the Android app. Retrying the same
    -- set after a lost HTTP response resolves to the same event records.
    v_request_key := 'manual:' || v_actor::text || ':' || v_type || ':' || v_source_id::text;

    -- Any exception aborts this entire transaction; no partially registered
    -- batch is committed.
    v_result := public.request_manual_whatsapp_notification(
      v_type,
      v_source_id,
      v_request_key
    );

    v_unique_count := v_unique_count + 1;
    if coalesce((v_result->>'already_sent')::boolean, false) then
      v_already_sent_count := v_already_sent_count + 1;
    elsif coalesce((v_result->>'idempotent')::boolean, false) then
      v_idempotent_count := v_idempotent_count + 1;
    else
      v_requested_count := v_requested_count + 1;
    end if;

    v_items := v_items || jsonb_build_array(
      jsonb_build_object(
        'event_type', v_type,
        'source_id', v_source_id,
        'event_id', v_result->>'event_id',
        'status', v_result->>'status',
        'already_sent', coalesce((v_result->>'already_sent')::boolean, false),
        'idempotent', coalesce((v_result->>'idempotent')::boolean, false)
      )
    );
  end loop;

  return jsonb_build_object(
    'ok', true,
    'input_count', v_input_count,
    'total_count', v_unique_count,
    'requested_count', v_requested_count,
    'idempotent_count', v_idempotent_count,
    'already_sent_count', v_already_sent_count,
    'duplicate_count', v_input_count - v_unique_count,
    'items', v_items
  );
end;
$function$;

revoke all on function public.request_manual_whatsapp_notification_batch_v1(jsonb)
  from public, anon;
grant execute on function public.request_manual_whatsapp_notification_batch_v1(jsonb)
  to authenticated, service_role;

commit;
