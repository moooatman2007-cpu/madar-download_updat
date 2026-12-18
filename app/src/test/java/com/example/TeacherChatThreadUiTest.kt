package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Student
import com.example.core.model.SyncResult
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherChatTimeFormatter
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageDeliveryStatus
import com.example.core.model.TeacherMessageThread
import com.example.core.model.TeacherStats
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherMessagingDataSource
import com.example.data.repository.ThemeMode
import com.example.ui.messaging.TeacherMessageThreadScreen
import com.example.ui.messaging.TeacherMessagingViewModel
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
class TeacherChatThreadUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeThreadDataSource(
        var thread: TeacherMessageThread,
    ) : TeacherMessagingDataSource {
        var failNextSend = false
        var replyGate: CompletableDeferred<Unit>? = null
        val sentBodies = mutableListOf<String>()

        override suspend fun getInbox(): Result<List<TeacherMessageThread>> = Result.success(listOf(thread))

        override suspend fun getThread(threadId: String): Result<TeacherMessageThread> =
            if (thread.id == threadId) Result.success(thread) else Result.failure(IllegalStateException("missing"))

        override suspend fun getThreadMessages(threadId: String): Result<List<TeacherChatMessage>> =
            Result.success(thread.messages)

        override suspend fun toggleReaction(messageId: String, reaction: String): Result<Unit> = Result.success(Unit)

        override suspend fun sendReply(
            threadId: String,
            body: String,
            attachment: TeacherMessageAttachment?,
        ): Result<String> {
            replyGate?.await()
            sentBodies += body
            return if (failNextSend) {
                Result.failure(RuntimeException("فشل الاتصال بالشبكة"))
            } else {
                val id = "srv-${sentBodies.size}"
                thread = thread.copy(
                    messages = thread.messages + TeacherChatMessage(
                        id = id,
                        senderRole = "TEACHER",
                        body = body,
                        createdAt = TeacherChatTimeFormatter.formatMessageTime(System.currentTimeMillis()),
                        createdAtEpochMillis = System.currentTimeMillis(),
                    )
                )
                Result.success(id)
            }
        }

        override suspend fun createSignedAttachmentUrl(storagePath: String): Result<String> =
            Result.success("https://example.invalid/$storagePath")
    }

    private class EmptyStudentRepository : StudentRepository {
        override fun getStudents(): Flow<List<Student>> = flowOf(emptyList())
        override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> = flowOf(emptyList())
        override suspend fun getStudentById(studentId: String): Student? = null
        override suspend fun getStudentByCode(studentCode: String): Student? = null
        override suspend fun addStudent(
            fullName: String,
            gradeId: String,
            parentPhone: String,
            hasWhatsApp: Boolean,
            alternativePhone: String?,
        ): Result<SyncResult<Student>> = Result.failure(UnsupportedOperationException())
        override suspend fun updateStudent(student: Student): Result<Student> = Result.success(student)
        override suspend fun deleteStudent(studentId: String): Result<SyncResult<Unit>> =
            Result.failure(UnsupportedOperationException())
        override fun searchStudents(query: String, gradeId: String?): Flow<List<Student>> = flowOf(emptyList())
        override fun getStats(): Flow<TeacherStats> = flowOf(TeacherStats())
    }

    private class EmptyGradeRepository : GradeRepository {
        override fun getGrades(): Flow<List<Grade>> = flowOf(emptyList())
        override suspend fun getGradeById(id: String): Grade? = null
        override suspend fun addGrade(grade: Grade): Boolean = false
        override suspend fun updateGrade(grade: Grade): Boolean = false
        override suspend fun deleteGrade(id: String): Boolean = false
    }

    private class EmptyGroupRepository : GroupRepository {
        private val flow = MutableStateFlow<List<Group>>(emptyList())
        override fun observeGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeActiveGroups(teacherId: String): Flow<List<Group>> = flow.map { it }
        override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> = flow.map { it }
        override suspend fun getGroupById(teacherId: String, groupId: String): Group? = null
        override suspend fun createGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun updateGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun deleteGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun deactivateGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun refreshGroups(teacherId: String): Result<Unit> = Result.success(Unit)
        override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?): Result<Unit> =
            Result.success(Unit)
        override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>): Result<Unit> =
            Result.success(Unit)
    }

    private fun makeViewModel(dataSource: FakeThreadDataSource): TeacherMessagingViewModel =
        TeacherMessagingViewModel(
            repository = dataSource,
            studentRepository = EmptyStudentRepository(),
            gradeRepository = EmptyGradeRepository(),
            groupRepository = EmptyGroupRepository(),
            teacherIdProvider = { "teacher-1" },
        )

    private fun baseThread(
        messages: List<TeacherChatMessage> = emptyList(),
        recipientType: String = "PARENT",
    ) = TeacherMessageThread(
        id = "th-chat-1",
        familyStudentId = "fam-1",
        teacherStudentId = "stu-1",
        studentName = "أحمد طارق",
        subjectName = "الرياضيات",
        status = "open",
        lastMessagePreview = "",
        lastMessageAt = "",
        messages = messages,
        recipientType = recipientType,
        parentParticipantId = "parent-1",
        studentParticipantId = if (recipientType == "STUDENT") "student-user-1" else null,
    )

    @Test
    fun emptyThreadShowsQuickSuggestionsAndTogglesMicToSend() {
        val repo = FakeThreadDataSource(baseThread())
        val vm = makeViewModel(repo)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                    TeacherMessageThreadScreen(
                        threadId = "th-chat-1",
                        onBack = {},
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Empty state + header + Mic button visible while draft is empty
        composeRule.onNodeWithTag("teacher_chat_header").assertIsDisplayed()
        composeRule.onNodeWithText("أحمد طارق").assertIsDisplayed()
        composeRule.onNodeWithText("التواصل مع الأسرة").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_chat_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("ابدأ المحادثة مع ولي الأمر").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_message_voice").assertIsDisplayed()
        composeRule.onAllNodesWithTag("teacher_message_send").assertCountEquals(0)

        // Tap a quick suggestion -> populates input and swaps Mic to Send
        composeRule.onNodeWithText("السلام عليكم").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_message_send").assertIsDisplayed()
        composeRule.onAllNodesWithTag("teacher_message_voice").assertCountEquals(0)

        // Send reply -> transitions out of empty state
        composeRule.onNodeWithTag("teacher_message_send").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("السلام عليكم"), repo.sentBodies)
        composeRule.onAllNodesWithTag("teacher_chat_empty_state").assertCountEquals(0)
        composeRule.onNodeWithText("السلام عليكم").assertIsDisplayed()
    }

    @Test
    fun pendingRawEpochTimeDeliveryIconsAndRetryFlowWorkProperly() {
        val rawEpoch = 1797581067967L
        val expectedCairoTime = TeacherChatTimeFormatter.formatMessageTime(rawEpoch)
        val initialMessages = listOf(
            TeacherChatMessage(
                id = "m-parent",
                senderRole = "PARENT",
                body = "مرحبًا يا أستاذ",
                createdAt = "10:15 ص",
                createdAtEpochMillis = rawEpoch - 60_000L,
            ),
            TeacherChatMessage(
                id = "m-sent",
                senderRole = "TEACHER",
                body = "أهلاً بك",
                createdAt = "10:16 ص",
                createdAtEpochMillis = rawEpoch - 50_000L,
                deliveryState = TeacherMessageDeliveryStatus.SENT,
            ),
            TeacherChatMessage(
                id = "m-delivered",
                senderRole = "TEACHER",
                body = "وصل التقرير",
                createdAt = "10:17 ص",
                createdAtEpochMillis = rawEpoch - 40_000L,
                isDelivered = true,
            ),
            TeacherChatMessage(
                id = "m-read",
                senderRole = "TEACHER",
                body = "تمت المراجعة",
                createdAt = "10:18 ص",
                createdAtEpochMillis = rawEpoch - 30_000L,
                isDelivered = true,
                isRead = true,
            ),
            TeacherChatMessage(
                id = "local-pending-1",
                senderRole = "TEACHER",
                body = "رسالة قيد الإرسال",
                createdAt = rawEpoch.toString(),
                createdAtEpochMillis = rawEpoch,
                isPending = true,
            ),
        )

        val repo = FakeThreadDataSource(baseThread(messages = initialMessages))
        repo.failNextSend = true
        val vm = makeViewModel(repo)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                    TeacherMessageThreadScreen(
                        threadId = "th-chat-1",
                        onBack = {},
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Pending raw epoch string must NOT appear; Cairo formatted time must appear
        composeRule.onNodeWithTag("teacher_message_bubble_local-pending-1").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_message_time_local-pending-1", useUnmergedTree = true).assertIsDisplayed()
        assertFalse(expectedCairoTime.all { it.isDigit() })
        composeRule.onNodeWithText(expectedCairoTime).assertIsDisplayed()

        // Delivery status icons content descriptions
        composeRule.onNodeWithContentDescription("قيد الإرسال").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("تم الإرسال").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("تم التسليم").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("تمت القراءة").assertIsDisplayed()

        // Trigger a failed message send
        composeRule.onNodeWithTag("teacher_message_draft").performTextInput("اختبار فشل")
        composeRule.onNodeWithTag("teacher_message_send").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("فشل الإرسال").assertIsDisplayed()
        composeRule.onNodeWithText("إعادة المحاولة").assertIsDisplayed()

        // Clear failure and tap retry
        repo.failNextSend = false
        composeRule.onNodeWithText("إعادة المحاولة").performClick()
        composeRule.waitForIdle()

        assertTrue(repo.sentBodies.contains("اختبار فشل"))
        composeRule.onAllNodesWithTag("teacher_message_retry_", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(0, composeRule.onAllNodes(androidx.compose.ui.test.hasText("إعادة المحاولة")).fetchSemanticsNodes().size)
    }

    @Test
    fun longThreadSupportsStickyDateHeadersScrollToBottomLongPressCopyAndDarkMode() {
        val zone = ZoneId.of("Africa/Cairo")
        val todayNoon = LocalDate.now(zone).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val olderDateNoon = LocalDate.now(zone).minusDays(3).atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        val messages = buildList {
            add(
                TeacherChatMessage(
                    id = "m-old-1",
                    senderRole = "PARENT",
                    body = "رسالة قديمة لليوم السابق",
                    createdAt = "11:00 ص",
                    createdAtEpochMillis = olderDateNoon,
                )
            )
            repeat(20) { index ->
                add(
                    TeacherChatMessage(
                        id = "m-today-$index",
                        senderRole = if (index % 2 == 0) "TEACHER" else "PARENT",
                        body = "رسالة طويلة رقم $index لمتابعة مستوى الطالب خلال الأسبوع الدراسي",
                        createdAt = "12:${(10 + index).coerceAtMost(59)} م",
                        createdAtEpochMillis = todayNoon + index * 30_000L,
                        isDelivered = index % 2 == 0,
                        isRead = index % 4 == 0,
                    )
                )
            }
        }

        val repo = FakeThreadDataSource(baseThread(messages = messages))
        val vm = makeViewModel(repo)

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                StudentManagerTheme(themeMode = ThemeMode.DARK) {
                    TeacherMessageThreadScreen(
                        threadId = "th-chat-1",
                        onBack = {},
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Today's sticky date header uses "اليوم" (not "النهارده")
        composeRule.onNodeWithTag("teacher_chat_sticky_date_اليوم").assertIsDisplayed()

        // Scroll up to top -> floating scroll-to-bottom button appears; tap it -> scrolls back down
        composeRule.onNodeWithTag("teacher_chat_messages_list").performScrollToIndex(0)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_chat_scroll_to_bottom").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("teacher_chat_scroll_to_bottom").assertCountEquals(0)

        // Long press latest message opens reactions + copy button
        val latestTag = "teacher_message_bubble_m-today-19"
        composeRule.onNodeWithTag(latestTag).performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_reaction_picker_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_message_copy_action").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_message_copy_action").performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("teacher_reaction_picker_bar").assertCountEquals(0)
    }
}
