-- Teacher lesson calendar: individual dated lesson outcomes and make-up sessions.
-- No recurring rows are stored here; regular lessons are generated from groups + group_days.
-- Composite keys below ensure a session can only reference a group/source owned by the same teacher.
create unique index if not exists groups_teacher_id_id_calendar_uidx
    on public.groups (teacher_id, id);

create table if not exists public.lesson_sessions (
    id uuid primary key default gen_random_uuid(),
    teacher_id uuid not null references public.teachers(id) on delete cascade,
    group_id uuid not null,
    session_date date not null,
    start_time time without time zone not null,
    end_time time without time zone not null,
    session_type text not null default 'REGULAR'
        check (session_type in ('REGULAR', 'MAKEUP')),
    status text not null default 'SCHEDULED'
        check (status in ('SCHEDULED', 'COMPLETED', 'CANCELLED', 'POSTPONED')),
    source_session_id uuid,
    notes text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint lesson_sessions_time_range_check check (end_time > start_time),
    constraint lesson_sessions_teacher_id_id_unique unique (teacher_id, id),
    constraint lesson_sessions_group_same_teacher_fk
        foreign key (teacher_id, group_id)
        references public.groups (teacher_id, id)
        on delete restrict,
    constraint lesson_sessions_source_same_teacher_fk
        foreign key (teacher_id, source_session_id)
        references public.lesson_sessions (teacher_id, id)
        on delete restrict
);

create index if not exists lesson_sessions_teacher_date_time_idx
    on public.lesson_sessions (teacher_id, session_date, start_time);
create index if not exists lesson_sessions_group_date_idx
    on public.lesson_sessions (group_id, session_date);
create index if not exists lesson_sessions_source_session_idx
    on public.lesson_sessions (source_session_id)
    where source_session_id is not null;

alter table public.lesson_sessions enable row level security;

drop policy if exists lesson_sessions_select on public.lesson_sessions;
create policy lesson_sessions_select
on public.lesson_sessions
for select
to authenticated
using (
    (
        teacher_id = (select auth.uid())
        and is_active_teacher()
    )
    or has_active_teacher_secretary_access(teacher_id, 'view_students'::text)
    or exists (
        select 1
        from public.groups g
        where g.id = lesson_sessions.group_id
          and g.teacher_id = lesson_sessions.teacher_id
          and has_org_permission(g.organization_id, 'view_students'::text)
    )
);

drop policy if exists lesson_sessions_insert on public.lesson_sessions;
create policy lesson_sessions_insert
on public.lesson_sessions
for insert
to authenticated
with check (
    (
        teacher_id = (select auth.uid())
        and is_active_teacher()
    )
    or has_active_teacher_secretary_access(teacher_id, 'manage_groups'::text)
    or exists (
        select 1
        from public.groups g
        where g.id = lesson_sessions.group_id
          and g.teacher_id = lesson_sessions.teacher_id
          and has_org_permission(g.organization_id, 'manage_groups'::text)
    )
);

drop policy if exists lesson_sessions_update on public.lesson_sessions;
create policy lesson_sessions_update
on public.lesson_sessions
for update
to authenticated
using (
    (
        teacher_id = (select auth.uid())
        and is_active_teacher()
    )
    or has_active_teacher_secretary_access(teacher_id, 'manage_groups'::text)
    or exists (
        select 1
        from public.groups g
        where g.id = lesson_sessions.group_id
          and g.teacher_id = lesson_sessions.teacher_id
          and has_org_permission(g.organization_id, 'manage_groups'::text)
    )
)
with check (
    (
        teacher_id = (select auth.uid())
        and is_active_teacher()
    )
    or has_active_teacher_secretary_access(teacher_id, 'manage_groups'::text)
    or exists (
        select 1
        from public.groups g
        where g.id = lesson_sessions.group_id
          and g.teacher_id = lesson_sessions.teacher_id
          and has_org_permission(g.organization_id, 'manage_groups'::text)
    )
);

drop policy if exists lesson_sessions_delete on public.lesson_sessions;
create policy lesson_sessions_delete
on public.lesson_sessions
for delete
to authenticated
using (
    (
        teacher_id = (select auth.uid())
        and is_active_teacher()
    )
    or has_active_teacher_secretary_access(teacher_id, 'manage_groups'::text)
    or exists (
        select 1
        from public.groups g
        where g.id = lesson_sessions.group_id
          and g.teacher_id = lesson_sessions.teacher_id
          and has_org_permission(g.organization_id, 'manage_groups'::text)
    )
);

-- New public tables must receive explicit Data API grants; RLS remains the row-level guard.
revoke all on table public.lesson_sessions from anon;
grant select, insert, update, delete on table public.lesson_sessions to authenticated;

comment on table public.lesson_sessions is
    'Dated teacher lesson outcomes and make-up sessions; recurring schedule is derived from groups and group_days.';
