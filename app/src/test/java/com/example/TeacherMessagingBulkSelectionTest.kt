package com.example

import com.example.core.model.TeacherMessageThread
import com.example.ui.messaging.TeacherMessagingBulkSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeacherMessagingBulkSelectionTest {

    @Test
    fun selectAllOnlyIncludesOpenThreadsAndCanBeCleared() {
        val threads = listOf(
            thread("open-1", "OPEN", parentId = "parent-1"),
            thread("open-2", "open", parentId = "parent-2"),
            thread("student-chat", "open", recipientType = "STUDENT", studentId = "student-1", allowStudentParticipation = true),
            thread("closed-1", "closed"),
            thread("archived-1", "archived"),
        )
        val eligible = TeacherMessagingBulkSelection.openThreadIds(threads)

        assertEquals(setOf("open-1", "open-2"), eligible)
        val selected = TeacherMessagingBulkSelection.toggleAllOpen(emptySet(), eligible)
        assertEquals(eligible, selected)
        assertEquals(emptySet<String>(), TeacherMessagingBulkSelection.toggleAllOpen(selected, eligible))
    }

    @Test
    fun individualSelectionCannotAddClosedConversation() {
        val eligible = setOf("thread-open")
        val selected = TeacherMessagingBulkSelection.toggle(emptySet(), "thread-closed", eligible)

        assertTrue(selected.isEmpty())
        assertEquals(
            setOf("thread-open"),
            TeacherMessagingBulkSelection.toggle(selected, "thread-open", eligible)
        )
    }

    @Test
    fun searchMatchesStudentSubjectAndLastMessage() {
        val threads = listOf(
            thread("1", "open", name = "سالم أحمد", subject = "الرياضيات", preview = "موعد الحصة"),
            thread("2", "open", name = "مريم", subject = "العلوم", preview = "لا توجد حصة اليوم"),
        )

        assertEquals(listOf("1"), TeacherMessagingBulkSelection.filter(threads, "سالم").map { it.id })
        assertEquals(listOf("1"), TeacherMessagingBulkSelection.filter(threads, "الرياضيات").map { it.id })
        assertEquals(listOf("2"), TeacherMessagingBulkSelection.filter(threads, "حصة اليوم").map { it.id })
    }

    private fun thread(
        id: String,
        status: String,
        name: String = "طالب $id",
        subject: String = "الرياضيات",
        preview: String = "مرحبًا",
        parentId: String? = null,
        recipientType: String = "PARENT",
        studentId: String? = null,
        allowStudentParticipation: Boolean = false,
    ) = TeacherMessageThread(
        id = id,
        familyStudentId = "family-$id",
        teacherStudentId = "student-$id",
        studentName = name,
        subjectName = subject,
        status = status,
        lastMessagePreview = preview,
        lastMessageAt = "",
        recipientType = recipientType,
        parentParticipantId = parentId,
        studentParticipantId = studentId,
        allowStudentParticipation = allowStudentParticipation,
    )
}
