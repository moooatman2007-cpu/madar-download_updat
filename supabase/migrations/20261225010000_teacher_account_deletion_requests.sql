-- Teacher self-service account-deletion request workflow.
-- This records and suspends a request; it deliberately does not cascade-delete student,
-- family, attendance, messaging, audit, or financial records.
create table if not exists public.teacher_account_deletion_requests (
    id uuid primary key default gen_random_uuid(),
    teacher_id uuid references public.teachers(id) on delete set null,
    teacher_id_snapshot uuid not null,
    email_snapshot text not null,
    previous_account_status text not null,
    status text not null default 'requested'
        check (status in ('requested', 'reviewing', 'completed', 'rejected', 'cancelled')),
    request_source text not null default 'privacy_web',
    requested_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    processed_at timestamptz,
    processed_by uuid references auth.users(id) on delete set null,
    retention_summary text,
    constraint teacher_account_deletion_email_nonempty check (length(btrim(email_snapshot)) > 3),
    constraint teacher_account_deletion_completion_audited check (
        status <> 'completed'
        or (
            processed_at is not null
            and length(btrim(coalesce(retention_summary, ''))) >= 20
        )
    )
);

create unique index if not exists uq_teacher_active_deletion_request
    on public.teacher_account_deletion_requests (teacher_id)
    where status in ('requested', 'reviewing');

create index if not exists idx_teacher_deletion_requests_status_time
    on public.teacher_account_deletion_requests (status, requested_at desc);

alter table public.teacher_account_deletion_requests enable row level security;
revoke all on table public.teacher_account_deletion_requests from public, anon, authenticated;
grant all on table public.teacher_account_deletion_requests to service_role;

comment on table public.teacher_account_deletion_requests is
    'Verified teacher account-deletion requests. Processing must follow the retention policy; linked student, family, educational, audit and financial records are never cascade-deleted by this request endpoint.';
comment on column public.teacher_account_deletion_requests.teacher_id_snapshot is
    'Immutable historical user UUID snapshot; unlike teacher_id, this does not retain an FK and remains after Auth/teacher deletion.';
comment on column public.teacher_account_deletion_requests.retention_summary is
    'Required operator note (at least 20 characters) describing data erased, anonymized, or retained and the reason before status is set to completed.';


-- Admin review workflow. It never purges records itself; final completion is allowed only
-- after the account has already been removed through the approved admin deletion procedure.
create or replace function public.admin_process_teacher_deletion_request(
    p_request_id uuid,
    p_action text,
    p_retention_summary text default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $function$
declare
    v_request public.teacher_account_deletion_requests%rowtype;
    v_actor uuid := auth.uid();
    v_note text := btrim(coalesce(p_retention_summary, ''));
    v_restored_status text;
begin
    if v_actor is null or not public.has_admin_permission('teachers_delete') then
        raise exception 'Unauthorized: teachers_delete required'
            using errcode = '42501';
    end if;

    if p_request_id is null or p_action not in ('review', 'reject', 'complete') then
        raise exception 'Invalid teacher deletion review action'
            using errcode = '22023';
    end if;

    select *
      into v_request
      from public.teacher_account_deletion_requests
     where id = p_request_id
     for update;

    if not found then
        raise exception 'Teacher deletion request not found'
            using errcode = 'P0002';
    end if;

    if v_request.status not in ('requested', 'reviewing') then
        raise exception 'Teacher deletion request is already closed'
            using errcode = '55000';
    end if;

    if p_action = 'review' then
        update public.teacher_account_deletion_requests
           set status = 'reviewing',
               updated_at = now()
         where id = p_request_id;
        return jsonb_build_object('success', true, 'status', 'reviewing');
    end if;

    if length(v_note) < 20 then
        raise exception 'A retention/deletion note of at least 20 characters is required'
            using errcode = '22023';
    end if;

    if p_action = 'reject' then
        if v_request.teacher_id is null then
            raise exception 'Deleted teacher account cannot be restored from a deletion request'
                using errcode = '55000';
        end if;

        v_restored_status := case
            when v_request.previous_account_status in ('active', 'pending', 'rejected', 'suspended')
                then v_request.previous_account_status
            else 'suspended'
        end;

        update public.teachers
           set account_status = v_restored_status,
               updated_at = now()
         where id = v_request.teacher_id
           and account_status = 'suspended';

        update public.teacher_account_deletion_requests
           set status = 'rejected',
               processed_at = now(),
               processed_by = v_actor,
               retention_summary = v_note,
               updated_at = now()
         where id = p_request_id;

        return jsonb_build_object(
            'success', true,
            'status', 'rejected',
            'restored_account_status', v_restored_status
        );
    end if;

    -- Completion is only an audit close-out after the account has already been deleted.
    if v_request.teacher_id is not null
       or exists (
           select 1 from auth.users
            where id = v_request.teacher_id_snapshot
       )
       or exists (
           select 1 from public.teachers
            where id = v_request.teacher_id_snapshot
       ) then
        raise exception 'Teacher account must be deleted through the approved admin procedure before completion'
            using errcode = '55000';
    end if;

    update public.teacher_account_deletion_requests
       set status = 'completed',
           processed_at = now(),
           processed_by = v_actor,
           retention_summary = v_note,
           updated_at = now()
     where id = p_request_id;

    return jsonb_build_object('success', true, 'status', 'completed');
end;
$function$;

revoke all on function public.admin_process_teacher_deletion_request(uuid, text, text) from public, anon;
grant execute on function public.admin_process_teacher_deletion_request(uuid, text, text) to authenticated;
