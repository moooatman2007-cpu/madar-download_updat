-- Store teacher subjects as a real PostgreSQL text[] while retaining
-- public.teachers.subject as the backward-compatible display/search string.
-- Backfill only from existing teacher/Auth metadata. Never infer a missing subject.

ALTER TABLE public.teachers
    ADD COLUMN IF NOT EXISTS subjects text[] NOT NULL DEFAULT ARRAY[]::text[];

DO $constraint$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_catalog.pg_constraint
        WHERE conrelid = 'public.teachers'::regclass
          AND conname = 'teachers_subjects_no_blank_values'
    ) THEN
        ALTER TABLE public.teachers
            ADD CONSTRAINT teachers_subjects_no_blank_values
            CHECK (
                pg_catalog.array_position(subjects, NULL::text) IS NULL
                AND NOT ('' = ANY(subjects))
            ) NOT VALID;
    END IF;
END
$constraint$;

ALTER TABLE public.teachers
    VALIDATE CONSTRAINT teachers_subjects_no_blank_values;

-- Keep the array synchronized for all existing and future clients that only
-- write the legacy subject text field. Arabic comma is the canonical separator.
CREATE OR REPLACE FUNCTION public.madar_sync_teacher_subjects_from_text()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = ''
AS $function$
DECLARE
    v_subjects text[];
BEGIN
    SELECT COALESCE(
        pg_catalog.array_agg(parsed.cleaned_subject ORDER BY parsed.first_position),
        ARRAY[]::text[]
    )
    INTO v_subjects
    FROM (
        SELECT DISTINCT ON (pg_catalog.btrim(source.value))
            pg_catalog.btrim(source.value) AS cleaned_subject,
            source.ordinality AS first_position
        FROM pg_catalog.regexp_split_to_table(
            COALESCE(NEW.subject, ''),
            E'\\s*[،,]\\s*'
        ) WITH ORDINALITY AS source(value, ordinality)
        WHERE NULLIF(pg_catalog.btrim(source.value), '') IS NOT NULL
        ORDER BY pg_catalog.btrim(source.value), source.ordinality
    ) AS parsed;

    NEW.subjects := COALESCE(v_subjects, ARRAY[]::text[]);
    RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.madar_sync_teacher_subjects_from_text() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.madar_sync_teacher_subjects_from_text() TO authenticated, service_role;

DROP TRIGGER IF EXISTS trg_teachers_sync_subjects_from_text ON public.teachers;
CREATE TRIGGER trg_teachers_sync_subjects_from_text
BEFORE INSERT OR UPDATE OF subject
ON public.teachers
FOR EACH ROW
EXECUTE FUNCTION public.madar_sync_teacher_subjects_from_text();

-- Auth's existing on_auth_user_created trigger stays untouched. This additional
-- trigger runs after it (zzzz sorts after the existing trigger name) and copies
-- the structured Auth metadata list exactly, including custom subjects.
CREATE OR REPLACE FUNCTION public.madar_sync_teacher_subjects_from_auth_metadata()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
    v_user_metadata jsonb;
    v_app_metadata jsonb;
    v_subject text;
    v_subjects text[];
BEGIN
    SELECT auth_user.raw_user_meta_data, auth_user.raw_app_meta_data
    INTO v_user_metadata, v_app_metadata
    FROM auth.users AS auth_user
    WHERE auth_user.id = NEW.id;

    IF NOT FOUND THEN
        RETURN NEW;
    END IF;

    -- Family and student accounts must never be materialized as teachers.
    IF COALESCE(v_app_metadata->>'account_origin', 'teacher') <> 'teacher' THEN
        RETURN NEW;
    END IF;

    v_subject := NULLIF(pg_catalog.btrim(v_user_metadata->>'subject'), '');

    IF pg_catalog.jsonb_typeof(v_user_metadata->'subjects') = 'array' THEN
        SELECT COALESCE(
            pg_catalog.array_agg(parsed.cleaned_subject ORDER BY parsed.first_position),
            ARRAY[]::text[]
        )
        INTO v_subjects
        FROM (
            SELECT DISTINCT ON (pg_catalog.btrim(source.value))
                pg_catalog.btrim(source.value) AS cleaned_subject,
                source.ordinality AS first_position
            FROM pg_catalog.jsonb_array_elements_text(v_user_metadata->'subjects')
                WITH ORDINALITY AS source(value, ordinality)
            WHERE NULLIF(pg_catalog.btrim(source.value), '') IS NOT NULL
            ORDER BY pg_catalog.btrim(source.value), source.ordinality
        ) AS parsed;
    ELSE
        v_subjects := ARRAY[]::text[];
    END IF;

    -- Older clients may send only the single backward-compatible subject key.
    IF COALESCE(pg_catalog.cardinality(v_subjects), 0) = 0 AND v_subject IS NOT NULL THEN
        SELECT COALESCE(
            pg_catalog.array_agg(parsed.cleaned_subject ORDER BY parsed.first_position),
            ARRAY[]::text[]
        )
        INTO v_subjects
        FROM (
            SELECT DISTINCT ON (pg_catalog.btrim(source.value))
                pg_catalog.btrim(source.value) AS cleaned_subject,
                source.ordinality AS first_position
            FROM pg_catalog.regexp_split_to_table(v_subject, E'\\s*[،,]\\s*')
                WITH ORDINALITY AS source(value, ordinality)
            WHERE NULLIF(pg_catalog.btrim(source.value), '') IS NOT NULL
            ORDER BY pg_catalog.btrim(source.value), source.ordinality
        ) AS parsed;
    END IF;

    IF COALESCE(pg_catalog.cardinality(v_subjects), 0) > 0 THEN
        UPDATE public.teachers AS teacher
        SET subjects = v_subjects,
            subject = COALESCE(
                NULLIF(pg_catalog.btrim(teacher.subject), ''),
                v_subject,
                pg_catalog.array_to_string(v_subjects, '، ')
            )
        WHERE teacher.id = NEW.id;
    END IF;

    RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.madar_sync_teacher_subjects_from_auth_metadata() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.madar_sync_teacher_subjects_from_auth_metadata() TO supabase_auth_admin, service_role;

DROP TRIGGER IF EXISTS zzzz_madar_sync_teacher_subjects_metadata ON auth.users;
CREATE TRIGGER zzzz_madar_sync_teacher_subjects_metadata
AFTER INSERT OR UPDATE OF raw_user_meta_data
ON auth.users
FOR EACH ROW
EXECUTE FUNCTION public.madar_sync_teacher_subjects_from_auth_metadata();

-- Existing account backfill: prefer the exact Auth subjects array, then the
-- Auth subject string, then the teacher's existing subject string. Rows with
-- no recorded subject remain empty and are completed by the teacher in-profile.
WITH teacher_source AS (
    SELECT
        teacher.id,
        teacher.subject AS legacy_subject,
        NULLIF(pg_catalog.btrim(auth_user.raw_user_meta_data->>'subject'), '') AS metadata_subject,
        CASE
            WHEN pg_catalog.jsonb_typeof(auth_user.raw_user_meta_data->'subjects') = 'array' THEN
                ARRAY(
                    SELECT parsed.cleaned_subject
                    FROM (
                        SELECT DISTINCT ON (pg_catalog.btrim(source.value))
                            pg_catalog.btrim(source.value) AS cleaned_subject,
                            source.ordinality AS first_position
                        FROM pg_catalog.jsonb_array_elements_text(auth_user.raw_user_meta_data->'subjects')
                            WITH ORDINALITY AS source(value, ordinality)
                        WHERE NULLIF(pg_catalog.btrim(source.value), '') IS NOT NULL
                        ORDER BY pg_catalog.btrim(source.value), source.ordinality
                    ) AS parsed
                    ORDER BY parsed.first_position
                )
            ELSE ARRAY[]::text[]
        END AS metadata_subjects
    FROM public.teachers AS teacher
    INNER JOIN auth.users AS auth_user
        ON auth_user.id = teacher.id
    WHERE COALESCE(auth_user.raw_app_meta_data->>'account_origin', 'teacher') = 'teacher'
),
resolved AS (
    SELECT
        source.id,
        CASE
            WHEN pg_catalog.cardinality(source.metadata_subjects) > 0 THEN source.metadata_subjects
            ELSE ARRAY(
                SELECT parsed.cleaned_subject
                FROM (
                    SELECT DISTINCT ON (pg_catalog.btrim(parts.value))
                        pg_catalog.btrim(parts.value) AS cleaned_subject,
                        parts.ordinality AS first_position
                    FROM pg_catalog.regexp_split_to_table(
                        COALESCE(source.metadata_subject, source.legacy_subject, ''),
                        E'\\s*[،,]\\s*'
                    ) WITH ORDINALITY AS parts(value, ordinality)
                    WHERE NULLIF(pg_catalog.btrim(parts.value), '') IS NOT NULL
                    ORDER BY pg_catalog.btrim(parts.value), parts.ordinality
                ) AS parsed
                ORDER BY parsed.first_position
            )
        END AS resolved_subjects,
        source.metadata_subject
    FROM teacher_source AS source
)
UPDATE public.teachers AS teacher
SET subjects = resolved.resolved_subjects,
    subject = COALESCE(
        NULLIF(pg_catalog.btrim(teacher.subject), ''),
        resolved.metadata_subject,
        pg_catalog.array_to_string(resolved.resolved_subjects, '، ')
    )
FROM resolved
WHERE teacher.id = resolved.id
  AND pg_catalog.cardinality(teacher.subjects) = 0
  AND pg_catalog.cardinality(resolved.resolved_subjects) > 0;

COMMENT ON COLUMN public.teachers.subjects IS
    'Structured teacher subjects; public.teachers.subject remains the backward-compatible display string.';
