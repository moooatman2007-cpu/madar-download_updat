-- Revoke stale Family student access when a teacher/student or student account link is revoked.
-- Re-linking a verified student restores the same active group membership without restoring
-- memberships that the teacher explicitly removed.

CREATE OR REPLACE FUNCTION private.sync_teacher_chat_group_student_link()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
DECLARE
    v_family_student_id uuid;
    v_student_user_id uuid;
BEGIN
    IF NEW.status = 'active' THEN
        SELECT fs.id, fs.student_user_id
          INTO v_family_student_id, v_student_user_id
        FROM public.family_students fs
        WHERE fs.id = NEW.family_student_id
          AND fs.status = 'active';

        IF v_family_student_id IS NOT NULL THEN
            UPDATE public.teacher_chat_group_members m
               SET family_student_id = v_family_student_id,
                   student_user_id = v_student_user_id
              FROM public.teacher_chat_groups g
             WHERE m.group_id = g.id
               AND m.student_id = NEW.teacher_student_id
               AND m.teacher_id = NEW.teacher_id
               AND g.teacher_id = NEW.teacher_id
               AND m.status = 'ACTIVE';
        END IF;
    ELSE
        UPDATE public.teacher_chat_group_members m
           SET family_student_id = NULL,
               student_user_id = NULL
         WHERE m.student_id = NEW.teacher_student_id
           AND m.teacher_id = NEW.teacher_id
           AND m.status = 'ACTIVE'
           AND NOT EXISTS (
               SELECT 1
               FROM public.student_teacher_links stl
               JOIN public.family_students fs ON fs.id = stl.family_student_id
               WHERE stl.teacher_student_id = NEW.teacher_student_id
                 AND stl.teacher_id = NEW.teacher_id
                 AND stl.status = 'active'
                 AND fs.status = 'active'
           );
    END IF;

    RETURN NEW;
END;
$function$;

CREATE OR REPLACE FUNCTION private.sync_teacher_chat_group_student_account()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $function$
BEGIN
    IF NEW.status = 'active' THEN
        UPDATE public.teacher_chat_group_members m
           SET student_user_id = NEW.student_user_id,
               family_student_id = NEW.id
          FROM public.student_teacher_links stl
         WHERE stl.family_student_id = NEW.id
           AND stl.status = 'active'
           AND stl.teacher_student_id = m.student_id
           AND stl.teacher_id = m.teacher_id
           AND m.status = 'ACTIVE';
    ELSE
        UPDATE public.teacher_chat_group_members
           SET student_user_id = NULL,
               family_student_id = NULL
         WHERE family_student_id = NEW.id
           AND status = 'ACTIVE';
    END IF;

    RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION private.sync_teacher_chat_group_student_link() FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION private.sync_teacher_chat_group_student_account() FROM PUBLIC, anon, authenticated;
