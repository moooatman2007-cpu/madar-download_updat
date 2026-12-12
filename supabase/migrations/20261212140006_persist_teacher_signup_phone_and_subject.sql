-- Madar Teacher signup metadata persistence.
-- Applied to production project oknpfsvmopdsgsfbbdcs on 2026-12-12.
-- Copies the teacher signup phone and subject from Supabase Auth user metadata
-- into public.teachers without changing the Madar Family signup path,
-- teacher approval defaults, or existing non-empty profile values.

CREATE OR REPLACE FUNCTION public.handle_new_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
DECLARE
    v_full_name text;
    v_stage text;
    v_phone text;
    v_subject text;
    v_account_origin text;
    v_family_intent text;
BEGIN
    IF COALESCE(NEW.is_anonymous, false) THEN
        RETURN NEW;
    END IF;

    -- Account origin is server-controlled; never derive it from user metadata.
    v_account_origin := COALESCE(NEW.raw_app_meta_data->>'account_origin', 'teacher');
    v_family_intent := upper(COALESCE(NEW.raw_app_meta_data->>'family_signup_intent', ''));

    v_full_name := COALESCE(
        NULLIF(trim(NEW.raw_user_meta_data->>'full_name'), ''),
        NULLIF(trim(NEW.raw_user_meta_data->>'name'), ''),
        ''
    );

    -- Madar Family accounts retain their separate registration path.
    IF v_account_origin = 'madar_family' THEN
        IF v_family_intent = 'PARENT' THEN
            INSERT INTO public.parent_profiles (id, full_name, phone, email, status)
            VALUES (
                NEW.id,
                COALESCE(NULLIF(v_full_name, ''), COALESCE(NEW.email, 'ولي أمر')),
                NULLIF(trim(COALESCE(NEW.phone, NEW.raw_user_meta_data->>'phone', '')), ''),
                NULLIF(trim(COALESCE(NEW.email, '')), ''),
                'active'
            )
            ON CONFLICT (id) DO UPDATE
            SET full_name = COALESCE(NULLIF(EXCLUDED.full_name, ''), public.parent_profiles.full_name),
                email = COALESCE(EXCLUDED.email, public.parent_profiles.email),
                updated_at = now();

            INSERT INTO public.notification_preferences (user_id)
            VALUES (NEW.id)
            ON CONFLICT (user_id) DO NOTHING;

            INSERT INTO public.madar_user_role_state (user_id, active_role)
            VALUES (NEW.id, 'PARENT')
            ON CONFLICT (user_id) DO NOTHING;
        ELSIF v_family_intent = 'STUDENT' THEN
            INSERT INTO public.notification_preferences (user_id, payments_enabled)
            VALUES (NEW.id, false)
            ON CONFLICT (user_id) DO UPDATE
            SET payments_enabled = false, updated_at = now();
        END IF;

        RETURN NEW;
    END IF;

    -- Teacher profile fields are copied from signup metadata into public.teachers.
    -- Accept the legacy phone key as well as phone_number, and Auth's phone field.
    v_phone := COALESCE(
        NULLIF(trim(NEW.raw_user_meta_data->>'phone'), ''),
        NULLIF(trim(NEW.raw_user_meta_data->>'phone_number'), ''),
        NULLIF(trim(NEW.phone), '')
    );
    v_subject := NULLIF(trim(NEW.raw_user_meta_data->>'subject'), '');

    v_stage := trim(NEW.raw_user_meta_data->>'educational_stage');
    IF v_stage = 'ابتدائي' OR v_stage = 'إبتدائي' OR v_stage LIKE '%ابتدائ%' THEN
        v_stage := 'ابتدائي';
    ELSIF v_stage = 'ثانوي' OR v_stage LIKE '%ثانو%' THEN
        v_stage := 'ثانوي';
    ELSIF v_stage = 'إعدادي' OR v_stage = 'اعدادي' OR v_stage LIKE '%عداد%' THEN
        v_stage := 'إعدادي';
    ELSE
        v_stage := NULL;
    END IF;

    INSERT INTO public.teachers (
        id, email, full_name, phone_number, subject,
        educational_stage, theme_mode, student_code_counter
    )
    VALUES (
        NEW.id,
        COALESCE(NEW.email, ''),
        v_full_name,
        v_phone,
        v_subject,
        v_stage,
        'SYSTEM',
        0
    )
    ON CONFLICT (id) DO UPDATE SET
        educational_stage = EXCLUDED.educational_stage,
        full_name = EXCLUDED.full_name,
        phone_number = COALESCE(
            NULLIF(trim(public.teachers.phone_number), ''),
            EXCLUDED.phone_number
        ),
        subject = COALESCE(
            NULLIF(trim(public.teachers.subject), ''),
            EXCLUDED.subject
        );

    IF v_stage = 'ابتدائي' THEN
        INSERT INTO public.grades (teacher_id, name, display_order)
        VALUES
            (NEW.id, 'الأول الابتدائي', 1),
            (NEW.id, 'الثاني الابتدائي', 2),
            (NEW.id, 'الثالث الابتدائي', 3),
            (NEW.id, 'الرابع الابتدائي', 4),
            (NEW.id, 'الخامس الابتدائي', 5),
            (NEW.id, 'السادس الابتدائي', 6)
        ON CONFLICT (teacher_id, name) DO NOTHING;
    ELSIF v_stage = 'ثانوي' THEN
        INSERT INTO public.grades (teacher_id, name, display_order)
        VALUES
            (NEW.id, 'الأول الثانوي', 1),
            (NEW.id, 'الثاني الثانوي', 2),
            (NEW.id, 'الثالث الثانوي', 3)
        ON CONFLICT (teacher_id, name) DO NOTHING;
    ELSE
        INSERT INTO public.grades (teacher_id, name, display_order)
        VALUES
            (NEW.id, 'الأول الإعدادي', 1),
            (NEW.id, 'الثاني الإعدادي', 2),
            (NEW.id, 'الثالث الإعدادي', 3)
        ON CONFLICT (teacher_id, name) DO NOTHING;
    END IF;

    RETURN NEW;
END;
$function$;

-- Keep this trigger-only function unavailable to client roles.
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.handle_new_user() TO service_role;
