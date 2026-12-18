-- Keep activated free-plan teachers eligible without inventing an expiry date.
-- Paid plans still require a non-null, unexpired subscription_end_date.
CREATE OR REPLACE FUNCTION public.is_active_teacher()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
    SELECT EXISTS (
        SELECT 1
        FROM public.teachers t
        WHERE t.id = auth.uid()
          AND t.account_status = 'active'
          AND t.subscription_status = 'active'
          AND (
              (t.subscription_end_date IS NOT NULL AND t.subscription_end_date >= now())
              OR (
                  t.subscription_end_date IS NULL
                  AND EXISTS (
                      SELECT 1
                      FROM public.subscription_plans sp
                      WHERE sp.id = t.plan_id
                        AND sp.code = 'free'
                  )
              )
          )
    );
$function$;
