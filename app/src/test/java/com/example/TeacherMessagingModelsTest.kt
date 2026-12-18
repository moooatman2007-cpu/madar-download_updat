package com.example

import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageThread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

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
    fun recipientTypeIdentifiesTheIntendedConversationPartner() {
        val parent = thread(parentId = "parent-1")
        val student = thread(recipientType = "STUDENT", studentId = "student-1", allowStudentParticipation = true)
        assertEquals("محادثة ولي الأمر", parent.recipientLabel)
        assertEquals("محادثة الطالب", student.recipientLabel)
        assertTrue(parent.canSendReply)
        assertTrue(student.canSendReply)
    }

    @Test
    fun studentChatRequiresLinkedStudentButNotGuardianConsent() {
        val unlinked = thread(recipientType = "STUDENT")
        val linked = thread(recipientType = "STUDENT", studentId = "student-1", allowStudentParticipation = false)
        assertFalse(unlinked.canSendReply)
        assertEquals("لا يوجد حساب طالب مرتبط حتى الآن", unlinked.unavailableReason)
        assertTrue(linked.canSendReply)
        assertEquals(null, linked.unavailableReason)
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

    @Test
    fun displayBodyHidesPlaceholdersOnlyWhenAttachmentIsPresent() {
        val fileMsg = TeacherChatMessage("m1", "TEACHER", "مرفق", "10:00", attachmentName = "doc.pdf")
        val voiceMsg = TeacherChatMessage("m2", "TEACHER", "رسالة صوتية", "10:01", attachmentPath = "t/1.m4a")
        val captionedMsg = TeacherChatMessage("m3", "TEACHER", "ملخص الدرس", "10:02", attachmentName = "doc.pdf")
        val textOnlyAttachmentWord = TeacherChatMessage("m4", "TEACHER", "مرفق", "10:03")

        assertEquals("", fileMsg.displayBody)
        assertEquals("", voiceMsg.displayBody)
        assertEquals("ملخص الدرس", captionedMsg.displayBody)
        assertEquals("مرفق", textOnlyAttachmentWord.displayBody)
    }

    @Test
    fun timeFormatterConvertsUtcToDeviceZoneAndFormatsDateSeparators() {
        val epoch = TeacherChatTimeFormatter.parseEpochMillis("2026-12-14T10:30:00Z")
        val cairo = TeacherChatTimeFormatter.formatMessageTime(epoch, zoneId = ZoneId.of("Africa/Cairo"))
        val utc = TeacherChatTimeFormatter.formatMessageTime(epoch, zoneId = ZoneId.of("UTC"))
        assertTrue(cairo != utc)

        val today = LocalDate.of(2026, 12, 14)
        assertEquals("اليوم", TeacherChatTimeFormatter.formatDateSeparator(today, today))
        assertEquals("أمس", TeacherChatTimeFormatter.formatDateSeparator(today.minusDays(1), today))
        assertEquals("10 ديسمبر 2026", TeacherChatTimeFormatter.formatDateSeparator(today.minusDays(4), today))
    }

    @Test
    fun rawEpochMillisInPendingMessageConvertsToReadableCairoTime() {
        val rawEpoch = 1797581067967L
        val expected = TeacherChatTimeFormatter.formatMessageTime(rawEpoch, zoneId = TeacherChatTimeFormatter.CAIRO_ZONE)
        val pendingWithRawCreatedAt = TeacherChatMessage(
            id = "local-1",
            senderRole = "TEACHER",
            body = "رسالة معلقة",
            createdAt = rawEpoch.toString(),
            createdAtEpochMillis = rawEpoch,
            isPending = true,
        )

        assertFalse(expected.all { it.isDigit() })
        assertEquals(expected, pendingWithRawCreatedAt.displayTime)
        assertEquals(
            expected,
            TeacherChatTimeFormatter.formatMessageDisplayTime(rawEpoch.toString(), null),
        )
    }

    @Test
    fun resolvedDeliveryStatusCoversPendingSentDeliveredReadAndFailed() {
        val pending = TeacherChatMessage("1", "TEACHER", "أ", "10:00", isPending = true)
        val sent = TeacherChatMessage("2", "TEACHER", "ب", "10:01")
        val delivered = TeacherChatMessage("3", "TEACHER", "ج", "10:02", isDelivered = true)
        val read = TeacherChatMessage("4", "TEACHER", "د", "10:03", isDelivered = true, isRead = true)
        val failed = TeacherChatMessage("5", "TEACHER", "هـ", "10:04", isFailed = true)

        assertEquals(TeacherMessageDeliveryStatus.PENDING, pending.resolvedDeliveryStatus)
        assertEquals(TeacherMessageDeliveryStatus.SENT, sent.resolvedDeliveryStatus)
        assertEquals(TeacherMessageDeliveryStatus.DELIVERED, delivered.resolvedDeliveryStatus)
        assertEquals(TeacherMessageDeliveryStatus.READ, read.resolvedDeliveryStatus)
        assertEquals(TeacherMessageDeliveryStatus.FAILED, failed.resolvedDeliveryStatus)
    }

    @Test
    fun reactionEmojisMatchExactSixSet() {
        assertEquals(listOf("👍", "❤️", "😂", "😮", "😢", "👏"), TeacherChatMessage.REACTION_EMOJIS)
    }

    private fun thread(
        status: String = "open",
        recipientType: String = "PARENT",
        parentId: String? = null,
        studentId: String? = null,
        allowStudentParticipation: Boolean = false,
    ) = TeacherMessageThread(
        id = "thread-1",
        familyStudentId = "family-1",
        teacherStudentId = "student-record-1",
        studentName = "أحمد",
        subjectName = "الرياضيات",
        status = status,
        lastMessagePreview = "مرحبًا",
        lastMessageAt = "2026-12-12 10:00",
        recipientType = recipientType,
        parentParticipantId = parentId,
        studentParticipantId = studentId,
        allowStudentParticipation = allowStudentParticipation,
    )
}
