-- Correct the deny-anonymous policies to be restrictive.
-- A permissive deny policy ORs with owner policies and does not enforce a denial.

DROP POLICY IF EXISTS attendance_expected_students_deny_anonymous_users
  ON public.attendance_expected_students;
CREATE POLICY attendance_expected_students_deny_anonymous_users
ON public.attendance_expected_students
AS RESTRICTIVE
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS attendance_sessions_deny_anonymous_users
  ON public.attendance_sessions;
CREATE POLICY attendance_sessions_deny_anonymous_users
ON public.attendance_sessions
AS RESTRICTIVE
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS group_days_deny_anonymous_users ON public.group_days;
CREATE POLICY group_days_deny_anonymous_users
ON public.group_days
AS RESTRICTIVE
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS groups_deny_anonymous_users ON public.groups;
CREATE POLICY groups_deny_anonymous_users
ON public.groups
AS RESTRICTIVE
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);

DROP POLICY IF EXISTS lesson_sessions_deny_anonymous_users ON public.lesson_sessions;
CREATE POLICY lesson_sessions_deny_anonymous_users
ON public.lesson_sessions
AS RESTRICTIVE
FOR ALL TO authenticated
USING (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false)
WITH CHECK (COALESCE(((SELECT auth.jwt()) ->> 'is_anonymous')::boolean, false) = false);
