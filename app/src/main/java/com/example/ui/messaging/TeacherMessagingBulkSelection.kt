package com.example.ui.messaging

import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Student
import com.example.core.model.TeacherMessageThread

enum class MessagingFilterMode {
    ALL,
    GRADE,
    GROUP,
}

/**
 * Pure filtering, local student enrichment, and selection helpers for the teacher's messaging inbox.
 * Closed threads and hidden threads are never eligible for broadcast selection.
 */
internal object TeacherMessagingBulkSelection {
    fun openThreadIds(threads: List<TeacherMessageThread>): Set<String> =
        threads.asSequence()
            .filter { it.canSendReply && !it.isStudentConversation }
            .map { it.id }
            .filter { it.isNotBlank() }
            .toSet()

    fun toggle(
        selectedIds: Set<String>,
        threadId: String,
        eligibleIds: Set<String>,
    ): Set<String> {
        if (threadId !in eligibleIds) return selectedIds
        return if (threadId in selectedIds) selectedIds - threadId else selectedIds + threadId
    }

    fun toggleAllOpen(
        selectedIds: Set<String>,
        eligibleIds: Set<String>,
    ): Set<String> {
        if (eligibleIds.isEmpty()) return emptySet()
        val allSelected = eligibleIds.all { it in selectedIds }
        return if (allSelected) selectedIds - eligibleIds else selectedIds + eligibleIds
    }

    fun pruneSelection(
        selectedIds: Set<String>,
        visibleThreads: List<TeacherMessageThread>,
    ): Set<String> = selectedIds.intersect(openThreadIds(visibleThreads))

    fun enrichThreads(
        threads: List<TeacherMessageThread>,
        students: List<Student>,
        grades: List<Grade>,
        groups: List<Group>,
    ): List<TeacherMessageThread> {
        val studentsById = students
            .asSequence()
            .filter { it.deletedAt.isNullOrBlank() && it.studentId.isNotBlank() }
            .associateBy { it.studentId }
        val gradesById = grades.associateBy { it.id }
        val groupsById = groups.associateBy { it.id }

        return threads.map { thread ->
            val student = studentsById[thread.teacherStudentId]
            if (student == null) {
                thread.copy(
                    gradeId = null,
                    gradeName = null,
                    groupId = null,
                    groupName = null,
                    isLinkedToLocalStudent = false,
                )
            } else {
                val gradeId = student.gradeId.ifBlank { null }
                val gradeName = gradeId?.let { gradesById[it]?.name?.takeIf(String::isNotBlank) }
                val rawGroupId = student.groupId?.takeIf { it.isNotBlank() }
                val resolvedGroup = rawGroupId?.let { groupsById[it] }
                val groupName = resolvedGroup?.name?.takeIf { it.isNotBlank() }
                    ?: TeacherMessageThread.UNGROUPED_LABEL

                thread.copy(
                    gradeId = gradeId,
                    gradeName = gradeName,
                    groupId = resolvedGroup?.id ?: rawGroupId,
                    groupName = groupName,
                    isLinkedToLocalStudent = true,
                )
            }
        }
    }

    fun filter(
        threads: List<TeacherMessageThread>,
        query: String,
    ): List<TeacherMessageThread> {
        val normalized = query.trim()
        if (normalized.isBlank()) return threads
        return threads.filter { thread ->
            thread.studentName.contains(normalized, ignoreCase = true) ||
                thread.subjectName.contains(normalized, ignoreCase = true) ||
                thread.lastMessagePreview.contains(normalized, ignoreCase = true) ||
                (thread.gradeName?.contains(normalized, ignoreCase = true) == true) ||
                (thread.groupName?.contains(normalized, ignoreCase = true) == true)
        }
    }

    fun filterThreads(
        threads: List<TeacherMessageThread>,
        filterMode: MessagingFilterMode,
        selectedGradeId: String?,
        selectedGroupId: String?,
        query: String,
    ): List<TeacherMessageThread> {
        val scoped = when (filterMode) {
            MessagingFilterMode.ALL -> threads
            MessagingFilterMode.GRADE -> {
                if (selectedGradeId.isNullOrBlank()) {
                    emptyList()
                } else {
                    threads.filter { thread ->
                        thread.isLinkedToLocalStudent && thread.gradeId == selectedGradeId
                    }
                }
            }
            MessagingFilterMode.GROUP -> {
                if (selectedGroupId.isNullOrBlank()) {
                    emptyList()
                } else {
                    threads.filter { thread ->
                        thread.isLinkedToLocalStudent && thread.groupId == selectedGroupId
                    }
                }
            }
        }

        val normalized = query.trim()
        if (normalized.isBlank()) return scoped
        return scoped.filter { thread ->
            thread.studentName.contains(normalized, ignoreCase = true) ||
                thread.lastMessagePreview.contains(normalized, ignoreCase = true) ||
                (thread.gradeName?.contains(normalized, ignoreCase = true) == true) ||
                (thread.groupName?.contains(normalized, ignoreCase = true) == true)
        }
    }

    fun avatarInitial(studentName: String): String {
        val firstLetter = studentName.trim().firstOrNull { it.isLetter() }
        return firstLetter?.uppercaseChar()?.toString() ?: "ط"
    }
}
