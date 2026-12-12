-- Fix the dynamic SQL bind parameter used for the optional teacher scope.
-- Automatically retry only WAHA-confirmed non-delivery (ACK ERROR).
-- Ambiguous timeouts and SERVER-only acknowledgements are intentionally untouched.
begin;

create or replace function public.requeue_confirmed_waha_ack_errors_v1(
  p_teacher_id uuid default null,
  p_limit integer default 50
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $function$
declare
  v_target record;
  v_event record;
  v_left integer;
  v_updated integer;
  v_requeued integer := 0;
  v_requeued_by_type jsonb := '{}'::jsonb;
begin
  if not pg_try_advisory_xact_lock(hashtextextended('madar:waha_ack_error_retry_v1', 0)) then
    return jsonb_build_object('ok', true, 'skipped', true, 'reason', 'another retry cycle is running', 'requeued_count', 0);
  end if;

  for v_target in
    select * from (values
      ('ABSENCE', 'notification_events', 'attendance_id', 'ATTENDANCE_ABSENT'),
      ('HOMEWORK', 'homework_notification_events', 'homework_id', 'HOMEWORK'),
      ('RECITATION', 'recitation_notification_events', 'recitation_id', 'RECITATION'),
      ('EXAM', 'exam_notification_events', 'exam_id', 'EXAM'),
      ('MONTHLY_REPORT', 'monthly_report_notification_events', 'monthly_report_id', 'MONTHLY_REPORT')
    ) as t(event_type, table_name, source_column, notification_type)
  loop
    v_left := greatest(0, least(coalesce(p_limit, 50), 50) - v_requeued);
    exit when v_left = 0;

    for v_event in execute format(
      $query$
        select e.id, e.teacher_id, e.student_id, e.%I as source_id
        from public.%I e
        where e.status in ('SENT', 'FAILED')
          and e.manual_send_requested_at is not null
          and e.manual_send_requested_by is not null
          and e.manual_send_request_key is not null
          and ($2 is null or e.teacher_id = $2)
          and exists (
            select 1
            from public.notification_delivery_attempts a
            where a.event_type = $1
              and a.event_id = e.id
              and a.provider_ack = -1
              and a.updated_at <= now() - interval '30 seconds'
          )
          and (
            select count(*)
            from public.notification_delivery_attempts a
            where a.event_type = $1
              and a.event_id = e.id
              and a.provider_ack = -1
          ) < 3
          and not exists (
            select 1
            from public.notification_delivery_attempts a
            where a.event_type = $1
              and a.event_id = e.id
              and a.provider_ack >= 2
          )
        order by e.updated_at asc
        limit $3
        for update of e skip locked
      $query$,
      v_target.source_column,
      v_target.table_name
    )
    using v_target.event_type, p_teacher_id, v_left
    loop
      execute format(
        'update public.%I
            set status = ''PENDING'',
                attempts = 0,
                sent_at = null,
                processing_started_at = null,
                claim_token = null,
                last_error = ''WAHA confirmed ACK ERROR; queued for automatic retry'',
                updated_at = now()
          where id = $1 and status in (''SENT'', ''FAILED'')',
        v_target.table_name
      )
      using v_event.id;

      get diagnostics v_updated = row_count;
      if v_updated = 1 then
        update public.notifications n
        set status = 'FAILED',
            sent_at = null,
            failure_reason = 'WAHA confirmed ACK ERROR; queued for automatic retry'
        where n.teacher_id = v_event.teacher_id
          and n.student_id = v_event.student_id
          and n.source_id = v_event.source_id
          and n.notification_type = v_target.notification_type
          and n.channel = 'WHATSAPP'
          and n.status = 'SENT';

        v_requeued := v_requeued + 1;
        v_requeued_by_type := jsonb_set(
          v_requeued_by_type,
          array[v_target.event_type],
          to_jsonb(coalesce((v_requeued_by_type->>v_target.event_type)::integer, 0) + 1),
          true
        );
      end if;
    end loop;
  end loop;

  return jsonb_build_object(
    'ok', true,
    'requeued_count', v_requeued,
    'by_type', v_requeued_by_type,
    'max_ack_error_attempts', 3
  );
end;
$function$;

revoke all on function public.requeue_confirmed_waha_ack_errors_v1(uuid, integer)
  from public, anon, authenticated;
grant execute on function public.requeue_confirmed_waha_ack_errors_v1(uuid, integer)
  to service_role;

commit;
