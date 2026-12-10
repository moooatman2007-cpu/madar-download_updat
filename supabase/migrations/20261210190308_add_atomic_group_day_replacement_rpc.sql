-- Replace a group's recurring weekdays atomically.
-- SECURITY INVOKER keeps the existing group_days RLS policies in force.
CREATE OR REPLACE FUNCTION public.replace_group_days_atomic(
  p_teacher_id uuid,
  p_group_id uuid,
  p_days text[]
)
RETURNS void
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path TO 'public', 'pg_temp'
AS $function$
DECLARE
  v_day text;
BEGIN
  IF p_teacher_id IS NULL OR p_group_id IS NULL THEN
    RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Teacher and group are required.';
  END IF;

  IF p_days IS NULL OR cardinality(p_days)=0 THEN
    RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='At least one weekday is required.';
  END IF;

  IF cardinality(p_days) <> (SELECT count(DISTINCT x) FROM unnest(p_days) AS x) THEN
    RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Duplicate weekdays are not allowed.';
  END IF;

  FOREACH v_day IN ARRAY p_days LOOP
    IF v_day NOT IN ('SATURDAY','SUNDAY','MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY') THEN
      RAISE EXCEPTION USING ERRCODE='23514', MESSAGE='Invalid weekday value.';
    END IF;
  END LOOP;

  IF NOT EXISTS (
    SELECT 1 FROM public.groups g
    WHERE g.teacher_id=p_teacher_id AND g.id=p_group_id
  ) THEN
    RAISE EXCEPTION USING ERRCODE='23503', MESSAGE='Group does not belong to the specified teacher.';
  END IF;

  -- RLS authorizes the caller. The group_days trigger serializes and rejects overlaps.
  -- The DELETE and INSERT roll back together if any weekday conflicts.
  DELETE FROM public.group_days
  WHERE teacher_id=p_teacher_id AND group_id=p_group_id;

  INSERT INTO public.group_days(teacher_id,group_id,day_of_week)
  SELECT p_teacher_id,p_group_id,x
  FROM unnest(p_days) AS x;
END;
$function$;

REVOKE ALL ON FUNCTION public.replace_group_days_atomic(uuid,uuid,text[]) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.replace_group_days_atomic(uuid,uuid,text[]) TO authenticated;
