-- Record the notification-event INSERT permission hotfix applied to production on 2026-12-04.
-- RLS remains enabled on all five tables. Existing INSERT policies still restrict rows
-- to the authenticated active teacher and validate the event state/ownership.

GRANT INSERT ON TABLE
    public.notification_events,
    public.recitation_notification_events,
    public.homework_notification_events,
    public.exam_notification_events,
    public.monthly_report_notification_events
TO authenticated;
