-- Teacher self-service account-deletion request workflow.
-- This records and suspends a request; it deliberately does not cascade-delete student,
-- family, attendance, messaging, audit, or financial records.
create table if not exists public.teacher_account_deletion_requests (
    id uuid primary key default gen_random_uuid(),
    teacher_id uuid not null references public.teachers(id) on delete restrict,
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
    constraint teacher_account_deletion_email_nonempty check (length(btrim(email_snapshot)) > 3)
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
comment on column public.teacher_account_deletion_requests.retention_summary is
    'Required operator note describing data erased, anonymized, or retained and the reason before status is set to completed.';
