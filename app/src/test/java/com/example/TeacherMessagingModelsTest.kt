package com.example

import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageThread
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeacherMessagingModelsTest {

    @Test
    fun attachmentAcceptsOnlyPrivateBucketMimeTypesWithinFiveMegabytes() {
        val valid = TeacherMessageAttachment("lesson.pdf", "application/pdf", ByteArray(512))
        val unsupported = TeacherMessageAttachment("script.txt", "text/plain", ByteArray(512))
        val oversized = TeacherMessageAttachment(
            "large.png",
            "image/png",
            ByteArray(TeacherMessageAttachment.MAX_BYTES + 1),
        )

        assertTrue(valid.isAllowed())
        assertFalse(unsupported.isAllowed())
        assertFalse(oversized.isAllowed())
    }

    @Test
    fun senderRoleSeparatesTeacherRepliesFromParentAndStudentMessages() {
        val teacher = TeacherChatMessage("m1", "TEACHER", "تم استلام الواجب", "2026-12-12 10:00")
        val parent = TeacherChatMessage("m2", "PARENT", "شكرًا", "2026-12-12 10:01")
        val student = TeacherChatMessage("m3", "STUDENT", "عندي سؤال", "2026-12-12 10:02")

        assertTrue(teacher.isFromTeacher)
        assertFalse(parent.isFromTeacher)
        assertFalse(student.isFromTeacher)
    }

    @Test
    fun closedThreadsAreReadOnly() {
        val open = thread(status = "OPEN")
        val closed = thread(status = "closed")
        val archived = thread(status = "archived")

        assertTrue(open.isOpen)
        assertFalse(closed.isOpen)
        assertFalse(archived.isOpen)
    }

    private fun thread(status: String) = TeacherMessageThread(
        id = "thread-1",
        familyStudentId = "family-1",
        teacherStudentId = "student-record-1",
        studentName = "أحمد",
        subjectName = "الرياضيات",
        status = status,
        lastMessagePreview = "مرحبًا",
        lastMessageAt = "2026-12-12 10:00",
    )
}
