# Separate student and guardian chat channels

Each active teacher/student link has two independent channels:

- `PARENT`: teacher ↔ the linked parent account. Existing history remains here.
- `STUDENT`: teacher ↔ the verified student account. The channel starts empty and is available as soon as the student redeems the teacher's invitation code and the link becomes active; no guardian or teacher approval is required.

The teacher opens both channels from the student record. The inbox labels the recipient. Bulk parent broadcasts only target eligible parent channels. Account linking never guesses an identity: the student must be registered and verified before the channel can be used.

Migration: `20261217183442_madar_separate_parent_student_chat_channels.sql`.
