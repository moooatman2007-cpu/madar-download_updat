package com.example.ui.messaging

import com.example.core.model.TeacherMessageThread

/**
 * Pure selection helpers for the teacher's bulk messaging inbox.
 * Closed threads are never eligible for broadcast selection.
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

    fun filter(
        threads: List<TeacherMessageThread>,
        query: String,
    ): List<TeacherMessageThread> {
        val normalized = query.trim()
        if (normalized.isBlank()) return threads
        return threads.filter { thread ->
            thread.studentName.contains(normalized, ignoreCase = true) ||
                thread.subjectName.contains(normalized, ignoreCase = true) ||
                thread.lastMessagePreview.contains(normalized, ignoreCase = true)
        }
    }
}
