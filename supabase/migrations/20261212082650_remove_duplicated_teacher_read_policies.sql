-- Remove the two superseded SELECT policies after creating teachers_select_scoped.
DROP POLICY IF EXISTS admins_select_all_teachers ON public.teachers;
DROP POLICY IF EXISTS teachers_select_own ON public.teachers;
