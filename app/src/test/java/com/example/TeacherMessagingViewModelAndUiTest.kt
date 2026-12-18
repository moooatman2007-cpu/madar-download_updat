package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Student
import com.example.core.model.SyncResult
import com.example.core.model.TeacherChatMessage
import com.example.core.model.TeacherMessageAttachment
import com.example.core.model.TeacherMessageThread
import com.example.core.model.TeacherStats
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherMessagingDataSource
import com.example.data.repository.ThemeMode
import com.example.ui.messaging.MessagingFilterMode
import com.example.ui.messaging.TeacherMessagingListScreen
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
class TeacherMessagingViewModelAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeMessagingDataSource(
        var inboxThreads: List<TeacherMessageThread> = emptyList(),
    ) : TeacherMessagingDataSource {
        val sentCalls = mutableListOf<Pair<String, String>>()
        val failingThreadIds = mutableSetOf<String>()
        var inboxCallCount = 0
        var blockReplyGate: CompletableDeferred<Unit>? = null

        override suspend fun getInbox(): Result<List<TeacherMessageThread>> {
            inboxCallCount++
            return Result.success(inboxThreads)
        }

        override suspend fun getThread(threadId: String): Result<TeacherMessageThread> {
            val found = inboxThreads.firstOrNull { it.id == threadId }
                ?: return Result.failure(IllegalStateException("missing"))
            return Result.success(found)
        }

        override suspend fun getThreadMessages(threadId: String): Result<List<TeacherChatMessage>> =
            Result.success(emptyList())

        override suspend fun toggleReaction(messageId: String, reaction: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun sendReply(
            threadId: String,
            body: String,
            attachment: TeacherMessageAttachment?,
        ): Result<String> {
            blockReplyGate?.await()
            sentCalls += threadId to body
            return if (threadId in failingThreadIds) {
                Result.failure(RuntimeException("network error"))
            } else {
                Result.success("msg-$threadId-${sentCalls.size}")
            }
        }

        override suspend fun createSignedAttachmentUrl(storagePath: String): Result<String> =
            Result.success("https://example.invalid/$storagePath")
    }

    private class FakeStudentRepository(initial: List<Student>) : StudentRepository {
        private val flow = MutableStateFlow(initial)
        override fun getStudents(): Flow<List<Student>> = flow
        override fun getStudentsByGrade(gradeId: String): Flow<List<Student>> =
            flow.map { list -> list.filter { it.gradeId == gradeId } }
        override suspend fun getStudentById(studentId: String): Student? =
            flow.value.firstOrNull { it.studentId == studentId }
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
        override fun searchStudents(query: String, gradeId: String?): Flow<List<Student>> = flow
        override fun getStats(): Flow<TeacherStats> = flowOf(TeacherStats())
    }

    private class FakeGradeRepository(initial: List<Grade>) : GradeRepository {
        private val flow = MutableStateFlow(initial)
        override fun getGrades(): Flow<List<Grade>> = flow
        override suspend fun getGradeById(id: String): Grade? = flow.value.firstOrNull { it.id == id }
        override suspend fun addGrade(grade: Grade): Boolean = false
        override suspend fun updateGrade(grade: Grade): Boolean = false
        override suspend fun deleteGrade(id: String): Boolean = false
    }

    private class FakeGroupRepository(initial: List<Group>) : GroupRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeGroups(teacherId: String): Flow<List<Group>> = flow
        override fun observeActiveGroups(teacherId: String): Flow<List<Group>> =
            flow.map { list -> list.filter { it.active } }
        override fun observeGroupsByGrade(teacherId: String, gradeId: String): Flow<List<Group>> =
            flow.map { list -> list.filter { it.gradeId == gradeId } }
        override suspend fun getGroupById(teacherId: String, groupId: String): Group? =
            flow.value.firstOrNull { it.id == groupId }
        override suspend fun createGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun updateGroup(group: Group): Result<Group> = Result.success(group)
        override suspend fun deleteGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun deactivateGroup(teacherId: String, groupId: String): Result<Unit> = Result.success(Unit)
        override suspend fun refreshGroups(teacherId: String): Result<Unit> = Result.success(Unit)
        override suspend fun assignStudentToGroup(teacherId: String, studentId: String, groupId: String?): Result<Unit> =
            Result.success(Unit)
        override fun observeGroupDays(teacherId: String, groupId: String): Flow<List<GroupDay>> =
            flowOf(emptyList())
        override fun observeAllGroupDays(teacherId: String): Flow<List<GroupDay>> = flowOf(emptyList())
        override suspend fun replaceGroupDays(teacherId: String, groupId: String, days: List<String>): Result<Unit> =
            Result.success(Unit)
    }

    private fun buildFixture(): Triple<FakeMessagingDataSource, TeacherMessagingViewModel, List<Grade>> {
        val grades = listOf(
            Grade(id = "g1", name = "الصف الأول", displayOrder = 1),
            Grade(id = "g2", name = "الصف الثاني", displayOrder = 2),
        )
        val groups = listOf(
            Group(id = "grp1", teacherId = "teacher-1", gradeId = "g1", name = "مجموعة السبت", startTime = "16:00", endTime = "17:00"),
            Group(id = "grp2", teacherId = "teacher-1", gradeId = "g2", name = "مجموعة الأحد", startTime = "18:00", endTime = "19:00"),
        )
        // 4 active local students in g1 (only 2 have open threads: s1 and s2; s3 is closed; s4 has no thread at all)
        val students = listOf(
            Student(studentId = "s1", fullName = "1 أحمد طارق", gradeId = "g1", groupId = "grp1"),
            Student(studentId = "s2", fullName = "سلمى محمود", gradeId = "g1", groupId = null),
            Student(studentId = "s3", fullName = "عمر عادل", gradeId = "g1", groupId = "grp1"),
            Student(studentId = "s4", fullName = "طالب بلا محادثة", gradeId = "g1", groupId = "grp1"),
            Student(studentId = "s5", fullName = "يوسف هاني", gradeId = "g2", groupId = "grp2"),
        )
        val threads = listOf(
            TeacherMessageThread(
                id = "th-1",
                familyStudentId = "f1",
                teacherStudentId = "s1",
                studentName = "1 أحمد طارق",
                subjectName = "اختبار مدار 2026",
                status = "open",
                lastMessagePreview = "مرحبًا يا أستاذ",
                lastMessageAt = "10:30 ص",
                parentParticipantId = "parent-1",
            ),
            TeacherMessageThread(
                id = "th-2",
                familyStudentId = "f2",
                teacherStudentId = "s2",
                studentName = "سلمى محمود",
                subjectName = "اختبار مدار 2026",
                status = "open",
                lastMessagePreview = "تم إرسال الواجب",
                lastMessageAt = "أمس",
                parentParticipantId = "parent-2",
            ),
            TeacherMessageThread(
                id = "th-3",
                familyStudentId = "f3",
                teacherStudentId = "s3",
                studentName = "عمر عادل",
                subjectName = "اختبار مدار 2026",
                status = "closed",
                lastMessagePreview = "محادثة قديمة",
                lastMessageAt = "الأحد",
                parentParticipantId = "parent-3",
            ),
            TeacherMessageThread(
                id = "th-4",
                familyStudentId = "f4",
                teacherStudentId = "s5",
                studentName = "يوسف هاني",
                subjectName = "اختبار مدار 2026",
                status = "open",
                lastMessagePreview = "استفسار عن الموعد",
                lastMessageAt = "11:00 ص",
                parentParticipantId = "parent-4",
            ),
            TeacherMessageThread(
                id = "th-unlinked",
                familyStudentId = "f-unlinked",
                teacherStudentId = "missing-local-student",
                studentName = "طالب غير متزامن",
                subjectName = "اختبار مدار 2026",
                status = "open",
                lastMessagePreview = "رسالة عامة",
                lastMessageAt = "09:00 ص",
                parentParticipantId = "parent-unlinked",
            ),
        )

        val repo = FakeMessagingDataSource(threads)
        val vm = TeacherMessagingViewModel(
            repository = repo,
            studentRepository = FakeStudentRepository(students),
            gradeRepository = FakeGradeRepository(grades),
            groupRepository = FakeGroupRepository(groups),
            teacherIdProvider = { "teacher-1" },
        )
        return Triple(repo, vm, grades)
    }

    private fun drainMain() {
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun viewModelLinksStudentsFiltersGroupsByGradePrunesHiddenAndSendsOnlyVisibleOpen() {
        val (repo, vm, _) = buildFixture()
        vm.loadInbox()
        drainMain()

        val initial = vm.uiState.value
        assertEquals(5, initial.visibleThreads.size)
        assertEquals("بدون مجموعة", initial.visibleThreads.first { it.id == "th-2" }.groupName)
        assertFalse(initial.visibleThreads.first { it.id == "th-unlinked" }.isLinkedToLocalStudent)

        // Select all in ALL -> selects 4 open threads (th-1, th-2, th-4, th-unlinked), excludes closed th-3
        vm.toggleSelectAllOpenThreads()
        assertEquals(setOf("th-1", "th-2", "th-4", "th-unlinked"), vm.uiState.value.selectedThreadIds)

        // Switch to GRADE filter -> auto-selects g1, unlinked and g2 hidden & pruned from selection!
        vm.onFilterModeSelected(MessagingFilterMode.GRADE)
        val g1State = vm.uiState.value
        assertEquals("g1", g1State.selectedGradeId)
        assertEquals(listOf("th-1", "th-2", "th-3"), g1State.visibleThreads.map { it.id })
        assertEquals(setOf("th-1", "th-2"), g1State.selectedThreadIds)
        assertEquals(4, g1State.activeFilterTotalStudents) // s1, s2, s3, s4 in g1

        // Search inside g1 -> narrows to th-2 and prunes th-1 from selection!
        vm.onSearchQueryChange("سلمى")
        assertEquals(listOf("th-2"), vm.uiState.value.visibleThreads.map { it.id })
        assertEquals(setOf("th-2"), vm.uiState.value.selectedThreadIds)

        // Clear search, switch to GROUP while g1 is active -> only grp1 shown (filtered by g1!)
        vm.onSearchQueryChange("")
        vm.onFilterModeSelected(MessagingFilterMode.GROUP)
        val grpState = vm.uiState.value
        assertEquals(listOf("grp1"), grpState.filteredGroups.map { it.id })
        assertEquals("grp1", grpState.selectedGroupId)
        assertEquals(listOf("th-1", "th-3"), grpState.visibleThreads.map { it.id })
        assertEquals(emptySet<String>(), grpState.selectedThreadIds) // th-2 was ungrouped so pruned!
        assertEquals(3, grpState.activeFilterTotalStudents) // s1, s3, s4 in grp1

        // Select all visible open in grp1 (only th-1) and send -> ONLY th-1 sent via fake repo
        vm.toggleSelectAllOpenThreads()
        assertEquals(setOf("th-1"), vm.uiState.value.selectedThreadIds)
        vm.sendBroadcast("تذكير مهم")
        drainMain()

        assertEquals(listOf("th-1" to "تذكير مهم"), repo.sentCalls)
        assertTrue(vm.uiState.value.selectedThreadIds.isEmpty())
    }

    @Test
    fun partialFailureKeepsFailedThreadSelectedAndPollingIsPausedDuringBroadcast() {
        val (repo, vm, _) = buildFixture()
        val gate = CompletableDeferred<Unit>()
        repo.blockReplyGate = gate
        repo.failingThreadIds += "th-2"

        vm.loadInbox()
        drainMain()
        val callsBeforeBroadcast = repo.inboxCallCount

        vm.onFilterModeSelected(MessagingFilterMode.GRADE)
        vm.toggleSelectAllOpenThreads() // selects th-1 and th-2 in g1
        assertEquals(setOf("th-1", "th-2"), vm.uiState.value.selectedThreadIds)

        vm.sendBroadcast("رسالة اختبار")
        drainMain()

        // While broadcast is active, loadInbox() must be ignored (polling paused)
        assertTrue(vm.uiState.value.isBroadcasting)
        vm.loadInbox()
        drainMain()
        assertEquals(callsBeforeBroadcast, repo.inboxCallCount)

        // Complete broadcast
        gate.complete(Unit)
        drainMain()

        assertFalse(vm.uiState.value.isBroadcasting)
        // th-2 failed so it remains selected and visible for retry; th-1 was cleared
        assertEquals(setOf("th-2"), vm.uiState.value.selectedThreadIds)
        assertTrue(vm.uiState.value.errorMessage != null)
        assertEquals(listOf("th-1" to "رسالة اختبار", "th-2" to "رسالة اختبار"), repo.sentCalls)
    }

    @Test
    fun uiRendersCompactRedesignOn320dpWithLargeFontShowsCoverageAndSendsSafely() {
        val (repo, vm, _) = buildFixture()

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides LayoutDirection.Rtl,
                LocalDensity provides Density(baseDensity.density, fontScale = 1.5f),
            ) {
                StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                    TeacherMessagingListScreen(
                        onOpenThread = {},
                        onBack = {},
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. Verify subjectName is completely removed from the inbox cards
        composeRule.onAllNodesWithText("اختبار مدار 2026").assertCountEquals(0)

        // 2. Verify bottom bulk bar is hidden when nothing is selected
        composeRule.onAllNodesWithTag("teacher_messages_bulk_bar").assertCountEquals(0)

        // 3. The 320dp / large-font layout shows a scrollable inbox; scroll to each card before
        // asserting its content so the test checks semantics rather than viewport placement.
        composeRule.onNodeWithTag("teacher_messages_list").performScrollToIndex(0)
        composeRule.onNodeWithTag("teacher_message_thread_th-1").assertIsDisplayed()
        composeRule.onNodeWithText("أ").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_messages_list").performScrollToIndex(1)
        composeRule.onNodeWithTag("teacher_message_thread_th-2").assertIsDisplayed()
        composeRule.onNodeWithText("الصف الأول • بدون مجموعة").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_messages_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("teacher_message_thread_th-3").assertIsDisplayed()
        composeRule.onNodeWithText("مغلقة").assertIsDisplayed()
        composeRule.onNodeWithText("تحديد الكل (4)").assertIsDisplayed()

        // 4. Filter by GRADE -> auto selects الصف الأول, shows 2 open threads -> "تحديد الكل (2)"
        composeRule.onNodeWithTag("teacher_messages_filter_grade").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("تحديد الكل (2)").assertIsDisplayed()

        // Unlinked student card is NOT visible under Grade filter
        composeRule.onAllNodesWithTag("teacher_message_thread_th-unlinked").assertCountEquals(0)

        // 5. Tap Select All -> bottom action bar appears with count + Cancel + Send
        composeRule.onNodeWithTag("teacher_messages_select_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_messages_bulk_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_messages_selected_count").assertTextContains("2", substring = true)
        composeRule.onNodeWithTag("teacher_messages_clear_selection").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_messages_broadcast").assertIsDisplayed().assertIsEnabled()

        // 6. Open ModalBottomSheet -> verify header, no Cancel button inside sheet, disabled send when blank, coverage warning & recipient summary
        composeRule.onNodeWithTag("teacher_messages_broadcast").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("رسالة جماعية").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_broadcast_close").assertIsDisplayed()
        composeRule.onAllNodes(
            hasAnyAncestor(hasTestTag("teacher_broadcast_sheet")) and hasText("إلغاء")
        ).assertCountEquals(0)

        composeRule.onNodeWithTag("teacher_broadcast_recipients_row")
            .assertIsDisplayed()
            .assertTextContains("إلى: الصف الأول · مستلمان", substring = true)
        composeRule.onNodeWithText("2 طالب هتوصلهم من أصل 4").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_broadcast_coverage_warning").assertIsDisplayed()

        // Send button is disabled while text is blank
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm")
            .assertIsDisplayed()
            .assertIsNotEnabled()

        // Expand recipients list -> shows names + grade/group -> collapse back
        composeRule.onNodeWithTag("teacher_broadcast_recipients_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_recipients_list").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_broadcast_recipients_row").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("teacher_broadcast_recipients_list").assertCountEquals(0)

        // 7. Quick reply chip fills draft when empty, then editing/custom typing triggers replace prompt on another chip
        composeRule.onNodeWithTag("teacher_broadcast_no_lesson_template").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_char_count", useUnmergedTree = true)
            .assertTextContains("حرف", substring = true)
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm").assertIsEnabled()

        // Add custom edit -> tapping homework chip must ask before replacing
        composeRule.onNodeWithTag("teacher_broadcast_draft").performScrollTo()
        composeRule.onNodeWithTag("teacher_broadcast_draft").performTextInput(" ")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_homework_template").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_replace_confirm_dialog").assertIsDisplayed()

        // Keep existing text first
        composeRule.onNodeWithTag("teacher_broadcast_replace_cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_draft").assertTextContains("لا توجد حصة اليوم", substring = true)

        // Now confirm replace with homework template
        composeRule.onNodeWithTag("teacher_broadcast_homework_template").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_replace_confirm").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_draft").assertTextContains("الواجب", substring = true)

        // 8. Close sheet via X and reopen -> draft must be preserved!
        composeRule.onNodeWithTag("teacher_broadcast_close").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("teacher_broadcast_sheet").assertCountEquals(0)

        composeRule.onNodeWithTag("teacher_messages_broadcast").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_draft").assertTextContains("الواجب", substring = true)

        // 9. Send targets ONLY th-1 and th-2, closes sheet and clears draft after send
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm").performClick()
        composeRule.waitForIdle()

        assertEquals(
            setOf("th-1", "th-2"),
            repo.sentCalls.map { it.first }.toSet(),
        )
        composeRule.onAllNodesWithTag("teacher_broadcast_sheet").assertCountEquals(0)

        // Select another open thread (under ALL) and reopen sheet -> draft was cleared after send
        composeRule.onNodeWithTag("teacher_messages_filter_all").performClick()
        composeRule.waitForIdle()
        // The inbox keeps its previous LazyColumn scroll position when the modal sheet closes.
        // Return to the first visible row before interacting with the first thread checkbox.
        composeRule.onNodeWithTag("teacher_messages_list").performScrollToIndex(0)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_message_select_th-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_messages_broadcast").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm").assertIsNotEnabled()
    }

    @Test
    fun broadcastBottomSheetShowsProgressIndicatorAndPreventsDoubleSend() {
        val (repo, vm, _) = buildFixture()
        val gate = CompletableDeferred<Unit>()
        repo.blockReplyGate = gate

        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                StudentManagerTheme(themeMode = ThemeMode.DARK) {
                    TeacherMessagingListScreen(
                        onOpenThread = {},
                        onBack = {},
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Select all open threads (4 recipients in ALL)
        composeRule.onNodeWithTag("teacher_messages_select_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_messages_broadcast").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("teacher_broadcast_recipients_row")
            .assertTextContains("إلى: كل المحادثات · 4 مستلمين", substring = true)
        composeRule.onAllNodesWithTag("teacher_broadcast_coverage_warning").assertCountEquals(0)
        composeRule.onNodeWithText("إرسال إلى 4").assertIsDisplayed()

        composeRule.onNodeWithTag("teacher_broadcast_draft").performTextInput("إشعار تجريبي")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm").performClick()
        composeRule.waitForIdle()

        // While blocked: loading indicator visible, send button disabled, close disabled
        composeRule.onNodeWithTag("teacher_broadcast_sending_indicator").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_broadcast_send_confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("teacher_broadcast_close").assertIsNotEnabled()

        gate.complete(Unit)
        composeRule.waitForIdle()

        assertEquals(4, repo.sentCalls.size)
        composeRule.onAllNodesWithTag("teacher_broadcast_sheet").assertCountEquals(0)
    }
}
