package com.example.ui.home

import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonPayment
import com.example.core.model.LessonSession
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Recitation
import com.example.core.model.Student
import java.time.LocalDate
import java.time.LocalTime
import java.util.Calendar

data class FollowUpStudent(
    val studentId: String,
    val studentName: String,
    val reason: String,
    val isCritical: Boolean = false
)

enum class TodayGroupAttendanceStatus {
    NOT_STARTED,
    IN_PROGRESS,
    COMPLETED,
    NO_STUDENTS
}

data class TodayGroup(
    val id: String,
    val name: String,
    val gradeName: String,
    val startTime: String,
    val endTime: String,
    val location: String?,
    val studentCount: Int,
    val recordedCount: Int = 0,
    val attendanceStatus: TodayGroupAttendanceStatus = TodayGroupAttendanceStatus.NOT_STARTED,
    val isDueNowOrPast: Boolean = false,
    val sessionStatus: String = LessonSession.STATUS_SCHEDULED
)

enum class DailyTaskPriority(val rank: Int) {
    CRITICAL(0),
    HIGH(1),
    MEDIUM(2),
    COMPLETED(3)
}

enum class DailyTaskStatusStyle {
    CRITICAL,
    WARNING,
    SUCCESS,
    NEUTRAL
}

enum class DailyTaskCategory {
    SYSTEM_SYNC_ALERT,
    GROUP_ATTENDANCE,
    PENDING_RECITATION,
    HOMEWORK_REVIEW,
    FOLLOW_UP_STUDENTS,
    MONTHLY_PAYMENTS
}

sealed interface HomeTaskDestination {
    data class FastAttendance(val groupId: String?) : HomeTaskDestination
    data class StudentDetail(val studentId: String) : HomeTaskDestination
    data object Students : HomeTaskDestination
    data object Payments : HomeTaskDestination
    data object RetrySyncAndAlerts : HomeTaskDestination
}

data class DailyTaskItem(
    val id: String,
    val category: DailyTaskCategory,
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val count: Int,
    val priority: DailyTaskPriority,
    val statusStyle: DailyTaskStatusStyle,
    val isCompleted: Boolean,
    val actionLabel: String,
    val destination: HomeTaskDestination
)

data class DailyTasksSummary(
    val tasks: List<DailyTaskItem> = emptyList(),
    val pendingTasksCount: Int = 0,
    val completedStepsCount: Int = 0,
    val totalStepsCount: Int = 0,
    val completionProgress: Float = 0f
) {
    val hasAnyTasks: Boolean get() = tasks.isNotEmpty()
    val hasProgressToShow: Boolean get() = totalStepsCount > 0
}

enum class ConnectivityBadgeState {
    ONLINE_SYNCED,
    SYNCING,
    UNSYNCED_FAILED,
    OFFLINE
}

data class FollowUpCalculationResult(
    val totalCount: Int,
    val displayedStudents: List<FollowUpStudent>
)

data class DailyTasksInput(
    val todayGroups: List<TodayGroup>,
    val followUpResult: FollowUpCalculationResult,
    val pendingRecitations: List<PendingRecitationNotificationDto>,
    val homework: List<Homework>,
    val activeStudentIds: Set<String>,
    val studentNamesById: Map<String, String>,
    val monthlyPayments: List<LessonPayment>,
    val isFinancialPinConfigured: Boolean,
    val openSystemAlertsCount: Int,
    val failedOutboxCount: Int,
    val isOnline: Boolean
)

object DailyTaskEngine {

    fun greetingForHour(hour: Int): String {
        return when {
            hour in 4..11 -> "صباح الخير"
            else -> "مساء الخير"
        }
    }

    fun calculateFollowUpStudents(
        students: List<Student>,
        attendance: List<Attendance>,
        recitations: List<Recitation>,
        exams: List<Exam>,
        homework: List<Homework>,
        today: LocalDate,
        displayLimit: Int = 5
    ): FollowUpCalculationResult {
        val activeStudents = students
            .filter { it.deletedAt == null }
            .distinctBy { it.studentId }

        val thirtyDaysAgo = today.minusDays(30).toString()
        val fourteenDaysAgo = today.minusDays(14).toString()

        val attendanceByStudent = attendance.groupBy { it.studentId }
        val recitationsByStudent = recitations.groupBy { it.studentId }
        val examsByStudent = exams.groupBy { it.studentId }
        val homeworkByStudent = homework.groupBy { it.studentId }

        val followUpList = mutableListOf<FollowUpStudent>()

        for (student in activeStudents) {
            val studentAttendance = (attendanceByStudent[student.studentId] ?: emptyList())
                .sortedByDescending { it.date }
            val studentRecitations = recitationsByStudent[student.studentId] ?: emptyList()
            val studentExams = (examsByStudent[student.studentId] ?: emptyList())
                .sortedByDescending { it.date }
            val studentHomework = homeworkByStudent[student.studentId] ?: emptyList()

            // Rule A: 3+ absences in last 30 days
            val absencesInLast30Days = studentAttendance.count {
                it.status == AttendanceStatus.ABSENT && it.date >= thirtyDaysAgo
            }
            if (absencesInLast30Days >= 3) {
                followUpList.add(
                    FollowUpStudent(
                        studentId = student.studentId,
                        studentName = student.fullName,
                        reason = "غياب متكرر — $absencesInLast30Days مرات خلال آخر 30 يوم",
                        isCritical = true
                    )
                )
                continue
            }

            // Rule B: Absent in last 2 recorded sessions
            if (studentAttendance.size >= 2) {
                val lastTwo = studentAttendance.take(2)
                if (lastTwo.all { it.status == AttendanceStatus.ABSENT }) {
                    followUpList.add(
                        FollowUpStudent(
                            studentId = student.studentId,
                            studentName = student.fullName,
                            reason = "غياب في آخر حصتين",
                            isCritical = true
                        )
                    )
                    continue
                }
            }

            // Rule C: 2+ incomplete homework in last 30 days
            val incompleteHomeworkLast30 = studentHomework.count {
                it.status == HomeworkStatus.NOT_COMPLETED && it.date >= thirtyDaysAgo
            }
            if (incompleteHomeworkLast30 >= 2) {
                followUpList.add(
                    FollowUpStudent(
                        studentId = student.studentId,
                        studentName = student.fullName,
                        reason = "واجبان غير مكتملين أو أكثر",
                        isCritical = false
                    )
                )
                continue
            }

            // Rule D: Last recorded recitation was 14+ days ago (does not penalize empty records)
            if (studentRecitations.isNotEmpty()) {
                val lastRecitationDate = studentRecitations.maxOf { it.date }
                if (lastRecitationDate < fourteenDaysAgo) {
                    followUpList.add(
                        FollowUpStudent(
                            studentId = student.studentId,
                            studentName = student.fullName,
                            reason = "لم يسجل تسميع منذ 14 يوم",
                            isCritical = false
                        )
                    )
                    continue
                }
            }

            // Rule E: Average of last 3 exams < 50% (does not penalize empty records)
            val validExams = studentExams.filter { it.maxScore > 0.0 }
            if (validExams.isNotEmpty()) {
                val lastThreeExams = validExams.take(3)
                val avgPct = lastThreeExams.map { (it.score / it.maxScore) * 100.0 }.average()
                if (avgPct < 50.0) {
                    followUpList.add(
                        FollowUpStudent(
                            studentId = student.studentId,
                            studentName = student.fullName,
                            reason = "درجات منخفضة في آخر الاختبارات",
                            isCritical = true
                        )
                    )
                    continue
                }
            }
        }

        val sorted = followUpList.sortedByDescending { it.isCritical }
        return FollowUpCalculationResult(
            totalCount = sorted.size,
            displayedStudents = sorted.take(displayLimit)
        )
    }

    fun buildTodayGroups(
        teacherId: String?,
        groups: List<Group>,
        groupDays: List<GroupDay>,
        lessonSessions: List<LessonSession>,
        students: List<Student>,
        attendance: List<Attendance>,
        grades: List<Grade>,
        today: LocalDate,
        nowTime: LocalTime
    ): List<TodayGroup> {
        val todayStr = today.toString()
        val calendarDay = LessonCalendarEngine.dayOffsetForCalendar(today)
        val activeStudents = students.filter { it.deletedAt == null }.distinctBy { it.studentId }
        val studentsByGroup = activeStudents.filter { !it.groupId.isNullOrBlank() }.groupBy { it.groupId!! }
        val gradeNames = grades.associate { it.id to it.name }
        val activeGroups = groups.filter { it.active && (teacherId.isNullOrBlank() || it.teacherId == teacherId) }
        val activeGroupById = activeGroups.associateBy { it.id }

        val todaySavedSessionsByGroup = lessonSessions
            .filter {
                it.sessionDate == todayStr &&
                    (teacherId.isNullOrBlank() || it.teacherId == teacherId)
            }
            .associateBy { it.groupId }

        val regularTodayGroups = activeGroups.filter { g ->
            groupDays.any { gd ->
                gd.groupId == g.id && GroupDayMapper.matchesCalendarDay(gd.dayOfWeek, calendarDay)
            }
        }.filter { g ->
            val savedStatus = todaySavedSessionsByGroup[g.id]?.status
            savedStatus != LessonSession.STATUS_CANCELLED &&
                savedStatus != LessonSession.STATUS_POSTPONED
        }

        val extraTodayGroups = lessonSessions
            .filter {
                it.sessionDate == todayStr &&
                    it.status != LessonSession.STATUS_CANCELLED &&
                    it.status != LessonSession.STATUS_POSTPONED &&
                    (teacherId.isNullOrBlank() || it.teacherId == teacherId)
            }
            .mapNotNull { session -> activeGroupById[session.groupId] }

        val allScheduledTodayGroups = (regularTodayGroups + extraTodayGroups).distinctBy { it.id }

        return allScheduledTodayGroups.map { g ->
            val savedSession = todaySavedSessionsByGroup[g.id]
            val startTime = savedSession?.startTime?.takeIf { it.isNotBlank() } ?: g.startTime
            val endTime = savedSession?.endTime?.takeIf { it.isNotBlank() } ?: g.endTime
            val sessionStatus = savedSession?.status ?: LessonSession.STATUS_SCHEDULED

            val groupStudents = studentsByGroup[g.id].orEmpty()
            val expectedIds = groupStudents.map { it.studentId }.toSet()
            val recordedCount = if (expectedIds.isEmpty()) {
                0
            } else {
                attendance.asSequence()
                    .filter { rec ->
                        rec.date == todayStr &&
                            rec.studentId in expectedIds &&
                            (rec.groupId == g.id || rec.groupId.isNullOrBlank())
                    }
                    .map { it.studentId }
                    .distinct()
                    .count()
            }

            val attendanceStatus = when {
                expectedIds.isEmpty() -> {
                    if (sessionStatus == LessonSession.STATUS_COMPLETED) {
                        TodayGroupAttendanceStatus.COMPLETED
                    } else {
                        TodayGroupAttendanceStatus.NO_STUDENTS
                    }
                }
                sessionStatus == LessonSession.STATUS_COMPLETED || recordedCount >= expectedIds.size ->
                    TodayGroupAttendanceStatus.COMPLETED
                recordedCount > 0 ->
                    TodayGroupAttendanceStatus.IN_PROGRESS
                else ->
                    TodayGroupAttendanceStatus.NOT_STARTED
            }

            val parsedStart = LessonCalendarEngine.normalizeTime(startTime)
            val isDueNowOrPast = parsedStart != null && !nowTime.isBefore(parsedStart.minusMinutes(15))

            TodayGroup(
                id = g.id,
                name = g.name,
                gradeName = gradeNames[g.gradeId].orEmpty(),
                startTime = startTime,
                endTime = endTime,
                location = g.location,
                studentCount = expectedIds.size,
                recordedCount = recordedCount,
                attendanceStatus = attendanceStatus,
                isDueNowOrPast = isDueNowOrPast,
                sessionStatus = sessionStatus
            )
        }.sortedWith(
            compareBy<TodayGroup> { groupSortBucket(it) }
                .thenBy { LessonCalendarEngine.normalizeTime(it.startTime) ?: LocalTime.MAX }
                .thenBy { it.startTime }
        )
    }

    private fun groupSortBucket(group: TodayGroup): Int = when {
        group.attendanceStatus == TodayGroupAttendanceStatus.COMPLETED -> 3
        group.attendanceStatus == TodayGroupAttendanceStatus.NO_STUDENTS -> 2
        group.isDueNowOrPast -> 0
        else -> 1
    }

    fun buildDailyTasks(input: DailyTasksInput): DailyTasksSummary {
        val tasks = mutableListOf<DailyTaskItem>()
        var pendingSteps = 0
        var completedSteps = 0

        // 1. Critical System Alerts / Outbox Sync Failures
        val criticalAlertCount = input.openSystemAlertsCount + input.failedOutboxCount
        if (criticalAlertCount > 0) {
            pendingSteps += 1
            val subtitle = buildString {
                if (input.openSystemAlertsCount > 0) {
                    append("${input.openSystemAlertsCount} تنبيه نظام أو واتساب مفتوح")
                }
                if (input.failedOutboxCount > 0) {
                    if (isNotEmpty()) append(" • ")
                    append("${input.failedOutboxCount} عملية متوقفة عن المزامنة")
                }
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_system_sync_alert",
                    category = DailyTaskCategory.SYSTEM_SYNC_ALERT,
                    title = "تنبيهات النظام والمزامنة",
                    subtitle = subtitle,
                    badgeText = "حرج • $criticalAlertCount",
                    count = criticalAlertCount,
                    priority = DailyTaskPriority.CRITICAL,
                    statusStyle = DailyTaskStatusStyle.CRITICAL,
                    isCompleted = false,
                    actionLabel = "إعادة المحاولة",
                    destination = HomeTaskDestination.RetrySyncAndAlerts
                )
            )
        }

        // 2. Today's Group Attendance (only groups with active students)
        val groupsWithStudents = input.todayGroups.filter { it.studentCount > 0 }
        val incompleteGroups = groupsWithStudents.filter {
            it.attendanceStatus == TodayGroupAttendanceStatus.NOT_STARTED ||
                it.attendanceStatus == TodayGroupAttendanceStatus.IN_PROGRESS
        }
        val completedGroups = groupsWithStudents.filter {
            it.attendanceStatus == TodayGroupAttendanceStatus.COMPLETED
        }

        if (groupsWithStudents.isNotEmpty()) {
            completedSteps += completedGroups.size
            pendingSteps += incompleteGroups.size
        }

        if (incompleteGroups.isNotEmpty()) {
            val priorityGroup = incompleteGroups.firstOrNull { it.isDueNowOrPast } ?: incompleteGroups.first()
            val anyDueNow = incompleteGroups.any { it.isDueNowOrPast }
            val remainingStudents = (priorityGroup.studentCount - priorityGroup.recordedCount).coerceAtLeast(0)
            val subtitle = if (incompleteGroups.size == 1) {
                if (priorityGroup.attendanceStatus == TodayGroupAttendanceStatus.IN_PROGRESS) {
                    "${priorityGroup.name} • متبقي $remainingStudents من ${priorityGroup.studentCount} طالب"
                } else {
                    "${priorityGroup.name} • ${priorityGroup.studentCount} طالب بانتظار التحضير"
                }
            } else {
                "ابدأ بـ «${priorityGroup.name}» (${incompleteGroups.size} مجموعات متبقية)"
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_group_attendance",
                    category = DailyTaskCategory.GROUP_ATTENDANCE,
                    title = "حضور مجموعات اليوم",
                    subtitle = subtitle,
                    badgeText = if (anyDueNow) "مستحق الآن" else "${incompleteGroups.size} مجدولة",
                    count = incompleteGroups.size,
                    priority = if (anyDueNow) DailyTaskPriority.CRITICAL else DailyTaskPriority.HIGH,
                    statusStyle = if (anyDueNow) DailyTaskStatusStyle.CRITICAL else DailyTaskStatusStyle.WARNING,
                    isCompleted = false,
                    actionLabel = "تحضير",
                    destination = HomeTaskDestination.FastAttendance(priorityGroup.id)
                )
            )
        } else if (completedGroups.isNotEmpty()) {
            tasks.add(
                DailyTaskItem(
                    id = "task_group_attendance_done",
                    category = DailyTaskCategory.GROUP_ATTENDANCE,
                    title = "اكتمل تسجيل حضور حصص اليوم",
                    subtitle = "تم تحضير ${completedGroups.size} من ${groupsWithStudents.size} مجموعات بنجاح",
                    badgeText = "مكتمل",
                    count = completedGroups.size,
                    priority = DailyTaskPriority.COMPLETED,
                    statusStyle = DailyTaskStatusStyle.SUCCESS,
                    isCompleted = true,
                    actionLabel = "تم",
                    destination = HomeTaskDestination.FastAttendance(completedGroups.first().id)
                )
            )
        }

        // 3. Pending Recitations Awaiting Teacher Approval
        val unapprovedRecitations = input.pendingRecitations.filter { !it.teacherApproved }
        if (unapprovedRecitations.isNotEmpty()) {
            pendingSteps += 1
            val firstPending = unapprovedRecitations.first()
            val studentName = firstPending.studentName?.takeIf { it.isNotBlank() }
                ?: input.studentNamesById[firstPending.studentId]
                ?: "طالب"
            val subtitle = if (unapprovedRecitations.size == 1) {
                "$studentName • بانتظار اعتمادك قبل إرسال إشعار ولي الأمر"
            } else {
                "${unapprovedRecitations.size} تسجيلات بانتظار الاعتماد (منها $studentName)"
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_pending_recitations",
                    category = DailyTaskCategory.PENDING_RECITATION,
                    title = "اعتماد إشعارات التسميع",
                    subtitle = subtitle,
                    badgeText = "${unapprovedRecitations.size} بانتظارك",
                    count = unapprovedRecitations.size,
                    priority = DailyTaskPriority.HIGH,
                    statusStyle = DailyTaskStatusStyle.WARNING,
                    isCompleted = false,
                    actionLabel = "مراجعة",
                    destination = HomeTaskDestination.StudentDetail(firstPending.studentId)
                )
            )
        }

        // 4. Pending Homework Reviews (ONLY HomeworkStatus.PENDING, distinct from NOT_COMPLETED)
        val pendingHomeworks = input.homework.filter {
            it.status == HomeworkStatus.PENDING && it.studentId in input.activeStudentIds
        }.sortedByDescending { it.date }
        if (pendingHomeworks.isNotEmpty()) {
            pendingSteps += 1
            val firstHw = pendingHomeworks.first()
            val studentName = input.studentNamesById[firstHw.studentId] ?: "طالب"
            val distinctStudents = pendingHomeworks.map { it.studentId }.distinct().size
            val subtitle = if (distinctStudents == 1) {
                "$studentName • ${firstHw.title}"
            } else {
                "${pendingHomeworks.size} واجب لـ $distinctStudents طلاب بحالة «قيد الانتظار»"
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_homework_review",
                    category = DailyTaskCategory.HOMEWORK_REVIEW,
                    title = "مراجعة الواجبات المعلقة",
                    subtitle = subtitle,
                    badgeText = "${pendingHomeworks.size} واجب",
                    count = pendingHomeworks.size,
                    priority = DailyTaskPriority.MEDIUM,
                    statusStyle = DailyTaskStatusStyle.NEUTRAL,
                    isCompleted = false,
                    actionLabel = "مراجعة",
                    destination = HomeTaskDestination.StudentDetail(firstHw.studentId)
                )
            )
        }

        // 5. Follow-up Students
        if (input.followUpResult.totalCount > 0 && input.followUpResult.displayedStudents.isNotEmpty()) {
            pendingSteps += 1
            val topStudent = input.followUpResult.displayedStudents.first()
            val anyCritical = input.followUpResult.displayedStudents.any { it.isCritical }
            val subtitle = if (input.followUpResult.totalCount == 1) {
                "${topStudent.studentName} — ${topStudent.reason}"
            } else {
                "${input.followUpResult.totalCount} طلاب يحتاجون متابعة (أولهم: ${topStudent.studentName})"
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_follow_up_students",
                    category = DailyTaskCategory.FOLLOW_UP_STUDENTS,
                    title = "طلاب يحتاجون متابعة",
                    subtitle = subtitle,
                    badgeText = "${input.followUpResult.totalCount} طلاب",
                    count = input.followUpResult.totalCount,
                    priority = if (anyCritical) DailyTaskPriority.HIGH else DailyTaskPriority.MEDIUM,
                    statusStyle = DailyTaskStatusStyle.WARNING,
                    isCompleted = false,
                    actionLabel = "متابعة",
                    destination = if (input.followUpResult.totalCount == 1) {
                        HomeTaskDestination.StudentDetail(topStudent.studentId)
                    } else {
                        HomeTaskDestination.Students
                    }
                )
            )
        }

        // 6. Monthly Payments Due (Privacy-safe: never exposes EGP currency values on Home)
        val owingPayments = input.monthlyPayments.filter {
            it.studentId in input.activeStudentIds &&
                it.amount > 0.0 &&
                it.remainingAmount > 0.0001
        }
        if (owingPayments.isNotEmpty()) {
            pendingSteps += 1
            val unpaidCount = owingPayments.count { it.paidAmount <= 0.0 }
            val partialCount = owingPayments.count { it.isPartiallyPaid }
            val subtitle = when {
                input.isFinancialPinConfigured ->
                    "يوجد ${owingPayments.size} طلاب لديهم مستحقات هذا الشهر (محمي برمز الخصوصية)"
                unpaidCount > 0 && partialCount > 0 ->
                    "$unpaidCount غير مسدد • $partialCount سداد جزئي"
                unpaidCount > 0 ->
                    "$unpaidCount طلاب لم يسددوا اشتراك الشهر"
                else ->
                    "$partialCount طلاب بسداد جزئي متبقٍ"
            }
            tasks.add(
                DailyTaskItem(
                    id = "task_monthly_payments",
                    category = DailyTaskCategory.MONTHLY_PAYMENTS,
                    title = "متابعة التحصيلات",
                    subtitle = subtitle,
                    badgeText = "${owingPayments.size} مستحق",
                    count = owingPayments.size,
                    priority = DailyTaskPriority.MEDIUM,
                    statusStyle = DailyTaskStatusStyle.NEUTRAL,
                    isCompleted = false,
                    actionLabel = "التحصيلات",
                    destination = HomeTaskDestination.Payments
                )
            )
        }

        val sortedTasks = tasks.sortedWith(
            compareBy<DailyTaskItem> { it.priority.rank }.thenByDescending { it.count }
        )
        val totalSteps = pendingSteps + completedSteps
        val progress = if (totalSteps > 0) {
            (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val activePendingTaskItems = sortedTasks.count { !it.isCompleted }

        return DailyTasksSummary(
            tasks = sortedTasks,
            pendingTasksCount = activePendingTaskItems,
            completedStepsCount = completedSteps,
            totalStepsCount = totalSteps,
            completionProgress = progress
        )
    }

    fun resolveConnectivityBadgeState(
        isOnline: Boolean,
        pendingOutboxCount: Int,
        failedOutboxCount: Int
    ): ConnectivityBadgeState = when {
        !isOnline -> ConnectivityBadgeState.OFFLINE
        failedOutboxCount > 0 -> ConnectivityBadgeState.UNSYNCED_FAILED
        pendingOutboxCount > 0 -> ConnectivityBadgeState.SYNCING
        else -> ConnectivityBadgeState.ONLINE_SYNCED
    }

    fun calendarDayFor(date: LocalDate): Int = LessonCalendarEngine.dayOffsetForCalendar(date)
}
