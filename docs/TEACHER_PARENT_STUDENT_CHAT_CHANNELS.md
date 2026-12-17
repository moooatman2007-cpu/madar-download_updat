# Separate student and guardian chat channels

Each active teacher/student link has two independent channels:

- `PARENT`: teacher ↔ the linked parent account. Existing parent history remains here.
- `STUDENT`: teacher ↔ the verified student account. It starts empty and is available immediately after the student redeems the teacher's active invitation code; no parent or teacher approval is required.

The student channel is tied to the authenticated student identity and the exact active teacher/student link. It cannot be opened for another student or an unrelated teacher. Explicit safety blocks and closed conversations remain enforced.

The teacher opens both channels from the student record. The inbox labels the recipient. Bulk parent broadcasts target only eligible parent channels. Parent and student histories remain separate.

Migration: `20261217202939_madar_student_chat_no_guardian_approval.sql`.
