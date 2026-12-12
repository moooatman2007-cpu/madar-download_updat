-- Reduce repeated auth/permission function evaluation in RLS policies.
-- Merge duplicate SELECT policies where the effective permission is their OR.

DROP POLICY IF EXISTS admins_select_all_teachers ON public.teachers;
DROP POLICY IF EXISTS teachers_select_own ON public.teachers;
CREATE POLICY teachers_select_scoped ON public.teachers
FOR SELECT TO authenticated
USING ((id = (SELECT auth.uid())) OR (SELECT public.is_admin()));

DROP POLICY IF EXISTS lesson_payments_select_for_collection ON public.lesson_payments;
DROP POLICY IF EXISTS lesson_payments_select_own ON public.lesson_payments;
CREATE POLICY lesson_payments_select_scoped ON public.lesson_payments
FOR SELECT TO authenticated
USING (
    ((teacher_id = (SELECT auth.uid())) AND (SELECT public.is_active_teacher()))
    OR (SELECT public.has_org_permission(organization_id, 'view_payments'::text))
    OR (SELECT public.has_org_permission(organization_id, 'record_payments'::text))
    OR (SELECT public.has_active_teacher_secretary_access(teacher_id, 'view_payments'::text))
    OR (SELECT public.has_active_teacher_secretary_access(teacher_id, 'record_payments'::text))
);

-- These were initially created as permissive policies; the following migration
-- converts them to restrictive policies after the semantics are reviewed.
DROP POLICY IF EXISTS attendance_expected_students_deny_anonymous_users ON public.attendance_expected_students;
CREATE POLICY attendance_expected_students_deny_anonymous_users ON public.attendance_expected_students
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS attendance_sessions_deny_anonymous_users ON public.attendance_sessions;
CREATE POLICY attendance_sessions_deny_anonymous_users ON public.attendance_sessions
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS group_days_deny_anonymous_users ON public.group_days;
CREATE POLICY group_days_deny_anonymous_users ON public.group_days
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS groups_deny_anonymous_users ON public.groups;
CREATE POLICY groups_deny_anonymous_users ON public.groups
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS lesson_sessions_deny_anonymous_users ON public.lesson_sessions;
CREATE POLICY lesson_sessions_deny_anonymous_users ON public.lesson_sessions
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS monthly_report_events_select_owner ON public.monthly_report_notification_events;
CREATE POLICY monthly_report_events_select_owner ON public.monthly_report_notification_events
FOR SELECT TO authenticated
USING (
    teacher_id = (SELECT auth.uid())
    AND (SELECT public.is_active_teacher())
    AND EXISTS (
        SELECT 1 FROM public.monthly_reports mr
        WHERE mr.id = monthly_report_notification_events.monthly_report_id
          AND mr.teacher_id = (SELECT auth.uid())
    )
);

DROP POLICY IF EXISTS monthly_report_events_update_owner ON public.monthly_report_notification_events;
CREATE POLICY monthly_report_events_update_owner ON public.monthly_report_notification_events
FOR UPDATE TO authenticated
USING (
    teacher_id = (SELECT auth.uid())
    AND (SELECT public.is_active_teacher())
    AND EXISTS (
        SELECT 1 FROM public.monthly_reports mr
        WHERE mr.id = monthly_report_notification_events.monthly_report_id
          AND mr.teacher_id = (SELECT auth.uid())
    )
)
WITH CHECK (
    teacher_id = (SELECT auth.uid())
    AND (SELECT public.is_active_teacher())
    AND EXISTS (
        SELECT 1 FROM public.monthly_reports mr
        WHERE mr.id = monthly_report_notification_events.monthly_report_id
          AND mr.teacher_id = (SELECT auth.uid())
    )
);

DROP POLICY IF EXISTS notifications_delete_own ON public.notifications;
CREATE POLICY notifications_delete_own ON public.notifications
FOR DELETE TO authenticated
USING (
    (teacher_id = (SELECT auth.uid()) AND (SELECT public.is_active_teacher()))
    OR (SELECT public.has_org_permission(organization_id, 'send_whatsapp'::text))
);

DROP POLICY IF EXISTS notifications_insert_own ON public.notifications;
CREATE POLICY notifications_insert_own ON public.notifications
FOR INSERT TO authenticated
WITH CHECK (
    (teacher_id = (SELECT auth.uid()) AND (SELECT public.is_active_teacher()))
    OR (
        (SELECT public.has_org_permission(organization_id, 'send_whatsapp'::text))
        AND teacher_id = public.organization_owner_id(organization_id)
    )
);

DROP POLICY IF EXISTS notifications_select_own ON public.notifications;
CREATE POLICY notifications_select_own ON public.notifications
FOR SELECT TO authenticated
USING (
    (teacher_id = (SELECT auth.uid()) AND (SELECT public.is_active_teacher()))
    OR (SELECT public.has_org_permission(organization_id, 'send_whatsapp'::text))
);

DROP POLICY IF EXISTS notifications_update_own ON public.notifications;
CREATE POLICY notifications_update_own ON public.notifications
FOR UPDATE TO authenticated
USING (
    (teacher_id = (SELECT auth.uid()) AND (SELECT public.is_active_teacher()))
    OR (SELECT public.has_org_permission(organization_id, 'send_whatsapp'::text))
)
WITH CHECK (
    (teacher_id = (SELECT auth.uid()) AND (SELECT public.is_active_teacher()))
    OR (
        (SELECT public.has_org_permission(organization_id, 'send_whatsapp'::text))
        AND teacher_id = public.organization_owner_id(organization_id)
    )
);

DROP POLICY IF EXISTS organization_members_select_member ON public.organization_members;
CREATE POLICY organization_members_select_member ON public.organization_members
FOR SELECT TO authenticated
USING (
    teacher_id = (SELECT auth.uid())
    OR (SELECT public.is_org_admin(organization_id))
);

DROP POLICY IF EXISTS organizations_select_member ON public.organizations;
CREATE POLICY organizations_select_member ON public.organizations
FOR SELECT TO authenticated
USING (
    owner_teacher_id = (SELECT auth.uid())
    OR EXISTS (
        SELECT 1 FROM public.organization_members m
        WHERE m.organization_id = organizations.id
          AND m.teacher_id = (SELECT auth.uid())
          AND m.status = 'active'
    )
);

DROP POLICY IF EXISTS secretary_invites_admin_insert ON public.secretary_invites;
CREATE POLICY secretary_invites_admin_insert ON public.secretary_invites
FOR INSERT TO authenticated
WITH CHECK (
    (SELECT public.is_org_admin(organization_id))
    AND invited_by = (SELECT auth.uid())
);

DROP POLICY IF EXISTS subscriptions_select_member ON public.subscriptions;
CREATE POLICY subscriptions_select_member ON public.subscriptions
FOR SELECT TO authenticated
USING (
    EXISTS (
        SELECT 1 FROM public.organization_members m
        WHERE m.organization_id = subscriptions.organization_id
          AND m.teacher_id = (SELECT auth.uid())
          AND m.status = 'active'
    )
    OR EXISTS (
        SELECT 1 FROM public.organizations o
        WHERE o.id = subscriptions.organization_id
          AND o.owner_teacher_id = (SELECT auth.uid())
    )
);

DROP POLICY IF EXISTS teacher_secretaries_owner_or_self_select ON public.teacher_secretaries;
CREATE POLICY teacher_secretaries_owner_or_self_select ON public.teacher_secretaries
FOR SELECT TO authenticated
USING (
    owner_teacher_id = (SELECT auth.uid())
    OR secretary_user_id = (SELECT auth.uid())
);

DROP POLICY IF EXISTS teacher_secretary_invites_owner_select ON public.teacher_secretary_invites;
CREATE POLICY teacher_secretary_invites_owner_select ON public.teacher_secretary_invites
FOR SELECT TO authenticated
USING (owner_teacher_id = (SELECT auth.uid()));

DROP POLICY IF EXISTS teacher_subscription_requests_select_own ON public.teacher_subscription_requests;
CREATE POLICY teacher_subscription_requests_select_own ON public.teacher_subscription_requests
FOR SELECT TO authenticated
USING (
    teacher_id = (SELECT auth.uid())
    OR (SELECT public.is_admin())
);
