package com.example

import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Student
import com.example.core.model.TeacherMessageThread
import com.example.ui.messaging.MessagingFilterMode
import com.example.ui.messaging.TeacherMessagingBulkSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun enrichThreadsLinksStudentsGradesGroupsAndUngroupedLabel() {
        val grades = listOf(Grade(id = "g1", name = "الصف الأول"))
        val groups = listOf(
            Group(
                id = "grp1",
                teacherId = "t1",
                gradeId = "g1",
                name = "مجموعة السبت",
                startTime = "16:00",
                endTime = "17:00",
            )
        )
        val students = listOf(
            Student(studentId = "stu-1", fullName = "سالم أحمد", gradeId = "g1", groupId = "grp1"),
            Student(studentId = "stu-2", fullName = "مريم علي", gradeId = "g1", groupId = null),
            Student(studentId = "stu-deleted", fullName = "محذوف", gradeId = "g1", groupId = "grp1", deletedAt = "2026-01-01"),
        )
        val threads = listOf(
            thread("th-1", "open", teacherStudentId = "stu-1", name = "سالم أحمد"),
            thread("th-2", "open", teacherStudentId = "stu-2", name = "مريم علي"),
            thread("th-3", "open", teacherStudentId = "stu-missing", name = "طالب خارجي"),
            thread("th-4", "open", teacherStudentId = "stu-deleted", name = "محذوف"),
        )

        val enriched = TeacherMessagingBulkSelection.enrichThreads(threads, students, grades, groups)

        val t1 = enriched[0]
        assertTrue(t1.isLinkedToLocalStudent)
        assertEquals("g1", t1.gradeId)
        assertEquals("الصف الأول", t1.gradeName)
        assertEquals("grp1", t1.groupId)
        assertEquals("مجموعة السبت", t1.groupName)

        val t2 = enriched[1]
        assertTrue(t2.isLinkedToLocalStudent)
        assertEquals("g1", t2.gradeId)
        assertEquals("الصف الأول", t2.gradeName)
        assertNull(t2.groupId)
        assertEquals(TeacherMessageThread.UNGROUPED_LABEL, t2.groupName)

        val t3 = enriched[2]
        assertFalse(t3.isLinkedToLocalStudent)
        assertNull(t3.gradeId)
        assertNull(t3.groupId)

        val t4 = enriched[3]
        assertFalse(t4.isLinkedToLocalStudent)
    }

    @Test
    fun filterThreadsScopesGradeGroupAndUnlinkedCorrectlyAndPrunesHiddenSelection() {
        val enriched = listOf(
            thread(
                id = "th-1",
                status = "open",
                name = "سالم أحمد",
                preview = "أهلاً",
                parentId = "p-1",
            ).copy(gradeId = "g1", gradeName = "أولى", groupId = "grp1", groupName = "السبت", isLinkedToLocalStudent = true),
            thread(
                id = "th-2",
                status = "open",
                name = "مريم علي",
                preview = "موعدنا",
                parentId = "p-2",
            ).copy(gradeId = "g1", gradeName = "أولى", groupId = null, groupName = "بدون مجموعة", isLinkedToLocalStudent = true),
            thread(
                id = "th-3",
                status = "open",
                name = "يوسف حسن",
                preview = "شكرًا",
                parentId = "p-3",
            ).copy(gradeId = "g2", gradeName = "تانية", groupId = "grp2", groupName = "الأحد", isLinkedToLocalStudent = true),
            thread(
                id = "th-unlinked",
                status = "open",
                name = "طالب غير متزامن",
                preview = "مرحبا",
                parentId = "p-unlinked",
            ).copy(isLinkedToLocalStudent = false),
        )

        // ALL shows all 4 (including unlinked)
        val allVisible = TeacherMessagingBulkSelection.filterThreads(
            enriched, MessagingFilterMode.ALL, null, null, ""
        )
        assertEquals(listOf("th-1", "th-2", "th-3", "th-unlinked"), allVisible.map { it.id })

        // GRADE shows only students linked to g1 (unlinked excluded)
        val g1Visible = TeacherMessagingBulkSelection.filterThreads(
            enriched, MessagingFilterMode.GRADE, "g1", null, ""
        )
        assertEquals(listOf("th-1", "th-2"), g1Visible.map { it.id })

        // GRADE + search by "بدون مجموعة"
        val g1UngroupedSearch = TeacherMessagingBulkSelection.filterThreads(
            enriched, MessagingFilterMode.GRADE, "g1", null, "بدون مجموعة"
        )
        assertEquals(listOf("th-2"), g1UngroupedSearch.map { it.id })

        // GROUP shows only grp1
        val grp1Visible = TeacherMessagingBulkSelection.filterThreads(
            enriched, MessagingFilterMode.GROUP, "g1", "grp1", ""
        )
        assertEquals(listOf("th-1"), grp1Visible.map { it.id })

        // Prune hidden selections when switching from ALL to grp1
        val pruned = TeacherMessagingBulkSelection.pruneSelection(
            selectedIds = setOf("th-1", "th-2", "th-unlinked"),
            visibleThreads = grp1Visible,
        )
        assertEquals(setOf("th-1"), pruned)
    }

    @Test
    fun avatarInitialAlwaysReturnsLetterNeverDigit() {
        assertEquals("س", TeacherMessagingBulkSelection.avatarInitial("سالم أحمد"))
        assertEquals("أ", TeacherMessagingBulkSelection.avatarInitial("  123 أحمد"))
        assertEquals("A", TeacherMessagingBulkSelection.avatarInitial("a12"))
        assertEquals("ط", TeacherMessagingBulkSelection.avatarInitial("12345"))
        assertEquals("ط", TeacherMessagingBulkSelection.avatarInitial("   "))
    }

    private fun thread(
        id: String,
        status: String,
        teacherStudentId: String = "student-$id",
        name: String = "طالب $id",
        subject: String = "الرياضيات",
        preview: String = "مرحبًا",
        parentId: String? = "parent-$id",
        recipientType: String = "PARENT",
        studentId: String? = null,
        allowStudentParticipation: Boolean = false,
    ) = TeacherMessageThread(
        id = id,
        familyStudentId = "family-$id",
        teacherStudentId = teacherStudentId,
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
