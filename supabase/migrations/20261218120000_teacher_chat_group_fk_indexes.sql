-- Cover foreign-key lookup paths for group membership and message sender references.
CREATE INDEX IF NOT EXISTS teacher_chat_group_members_student_id_idx
    ON public.teacher_chat_group_members (student_id);
CREATE INDEX IF NOT EXISTS teacher_chat_group_members_teacher_id_idx
    ON public.teacher_chat_group_members (teacher_id);
CREATE INDEX IF NOT EXISTS teacher_chat_group_members_added_by_idx
    ON public.teacher_chat_group_members (added_by);
CREATE INDEX IF NOT EXISTS teacher_chat_group_messages_sender_student_id_idx
    ON public.teacher_chat_group_messages (sender_student_id)
    WHERE sender_student_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS teacher_chat_group_messages_sender_user_id_idx
    ON public.teacher_chat_group_messages (sender_user_id);
CREATE INDEX IF NOT EXISTS teacher_chat_groups_source_group_id_idx
    ON public.teacher_chat_groups (source_group_id)
    WHERE source_group_id IS NOT NULL;
