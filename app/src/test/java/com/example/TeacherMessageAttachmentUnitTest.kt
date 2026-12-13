package com.example

import com.example.core.model.TeacherMessageAttachment
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeacherMessageAttachmentUnitTest {
    @Test
    fun acceptsImagePdfVoiceAndVideoFormatsWithinTwentyFiveMegabytes() {
        assertTrue(TeacherMessageAttachment("photo.jpg", "image/jpeg", ByteArray(1)).isAllowed())
        assertTrue(TeacherMessageAttachment("notes.pdf", "application/pdf", ByteArray(1)).isAllowed())
        assertTrue(TeacherMessageAttachment("voice.m4a", "audio/mp4", ByteArray(1)).isAllowed())
        assertTrue(TeacherMessageAttachment("lesson.mp4", "video/mp4", ByteArray(1)).isAllowed())
        assertTrue(TeacherMessageAttachment("lesson.webm", "video/webm", ByteArray(1)).isAllowed())
        assertTrue(
            TeacherMessageAttachment(
                "boundary.mp4",
                "video/mp4",
                ByteArray(TeacherMessageAttachment.MAX_BYTES),
            ).isAllowed(),
        )
    }

    @Test
    fun rejectsUnsupportedOrOversizedMessageAttachments() {
        assertFalse(TeacherMessageAttachment("script.js", "text/javascript", ByteArray(100)).isAllowed())
        assertFalse(
            TeacherMessageAttachment(
                "large.mp4",
                "video/mp4",
                ByteArray(TeacherMessageAttachment.MAX_BYTES + 1),
            ).isAllowed(),
        )
        assertFalse(TeacherMessageAttachment("empty.mp4", "video/mp4", ByteArray(0)).isAllowed())
    }
}
