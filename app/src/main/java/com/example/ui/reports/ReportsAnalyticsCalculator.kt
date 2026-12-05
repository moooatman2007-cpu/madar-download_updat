package com.example.ui.reports

import com.example.core.model.*
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

internal data class ReportsSnapshotInput(
    val tab: ReportsTab,
    val isMonthlyReportMode: Boolean,
    val quickActionScope: QuickActionScope,
    val selectedDate: LocalDate,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val selectedMonth: Int,
    val selectedYear: Int,
    val monthlyGradeFilterId: String?,
    val monthlyGroupFilterId: String?,
    val selectedStudentId: String?,
    val selectedGradeId: String?,
    val selectedGroupId: String?,
    val groupReportMode: GroupReportMode,
    val topStudentsMode: TopStudentsMode,
    val teacherId: String,
    val students: List<Student>,
    val grades: List<Grade>,
    val groups: List<Group>,
    val attendance: List<Attendance>,
    val recitations: List<Recitation>,
    val exams: List<Exam>,
    val homework: List<Homework>
)

internal object ReportsAnalyticsCalculator {

    private data class DailyStatusInfo(
        val effectiveGroupId: String?,
        val status: DailyAttendanceStatus,
        val note: String?,
        val attendance: Attendance?
    )

    fun buildUiState(input: ReportsSnapshotInput): ReportsUiState {
        val teacherId = input.teacherId
        val selectedDate = input.selectedDate
        val dateStr = selectedDate.toString()

        val filteredStudents = input.students.filter {
            it.deletedAt == null && (teacherId.isEmpty() || it.teacherId == null || it.teacherId == teacherId)
        }
        val filteredGrades = input.grades.filter {
            teacherId.isEmpty() || it.teacherId == null || it.teacherId == teacherId
        }.sortedBy { it.displayOrder }
        val filteredGroups = input.groups.filter {
            teacherId.isEmpty() || it.teacherId == teacherId
        }

        val groupId = input.selectedGroupId ?: filteredGroups.firstOrNull()?.id
        val gradeId = input.selectedGradeId ?: filteredGrades.firstOrNull()?.id
        val studentId = input.selectedStudentId

        val studentById = filteredStudents.associateBy { it.studentId }
        val groupById = filteredGroups.associateBy { it.id }

        val dateAttendance = input.attendance.filter { it.date == dateStr }
        val dateAttendanceByStudent = dateAttendance.associateBy { it.studentId }

        val studentDailyMap = filteredStudents.associateWith { student ->
            val att = dateAttendanceByStudent[student.studentId]
            val effectiveGroupId = att?.groupId ?: student.groupId
            val status = if (att != null) {
                if (att.status == AttendanceStatus.PRESENT || att.status == AttendanceStatus.LATE) {
                    DailyAttendanceStatus.PRESENT
                } else {
                    DailyAttendanceStatus.ABSENT
                }
            } else {
                DailyAttendanceStatus.NO_RECORD
            }
            DailyStatusInfo(effectiveGroupId, status, att?.note, att)
        }

        val unexcusedAbsentCount = studentDailyMap.count { (_, info) ->
            info.attendance != null && info.attendance.status == AttendanceStatus.ABSENT
        }
        val excusedCount = studentDailyMap.count { (_, info) ->
            info.attendance != null && info.attendance.status == AttendanceStatus.EXCUSED
        }
        val presentCount = studentDailyMap.count { (_, info) ->
            info.status == DailyAttendanceStatus.PRESENT
        }
        val noRecordCount = studentDailyMap.count { (_, info) ->
            info.status == DailyAttendanceStatus.NO_RECORD
        }

        val dashboardSummary = DashboardSummaryData(
            date = selectedDate,
            totalStudents = filteredStudents.size,
            totalGroups = filteredGroups.size,
            totalGrades = filteredGrades.size,
            presentCount = presentCount,
            absentCount = unexcusedAbsentCount,
            excusedCount = excusedCount,
            noRecordCount = noRecordCount
        )

        val quickActionsData = buildQuickActionsData(
            selectedDate = selectedDate,
            scope = input.quickActionScope,
            studentById = studentById,
            studentDailyMap = studentDailyMap,
            groupById = groupById,
            allRecitations = input.recitations,
            allExams = input.exams,
            allHomework = input.homework
        )

        val group = groupId?.let { id -> filteredGroups.find { it.id == id } }
        val groupDailyReport = group?.let { grp ->
            buildGroupDailyReport(grp, filteredGrades, selectedDate, filteredStudents, studentDailyMap, input.recitations, input.exams)
        }

        val startStr = input.startDate.toString()
        val endStr = input.endDate.toString()
        val groupPeriodReport = group?.let { grp ->
            buildGroupPeriodReport(grp, filteredGrades, filteredGroups, input.startDate, input.endDate, filteredStudents, input.attendance)
        }

        val gradeDailyReport = gradeId?.let { id ->
            filteredGrades.find { it.id == id }?.let { grade ->
                buildGradeDailyReport(grade, filteredGroups, filteredStudents, selectedDate, studentDailyMap, input.recitations, input.exams)
            }
        }

        val teacherDailyReport = buildTeacherDailyReport(
            selectedDate = selectedDate,
            filteredStudents = filteredStudents,
            filteredGrades = filteredGrades,
            filteredGroups = filteredGroups,
            studentDailyMap = studentDailyMap
        )

        val studentReport = studentId?.let { id ->
            studentById[id]?.let { student ->
                buildStudentReport(student, startStr, endStr, input.attendance, input.recitations, input.exams, input.homework)
            }
        }

        val monthlyFilteredStudents = filteredStudents.filter { s ->
            val matchGrade = input.monthlyGradeFilterId == null || s.gradeId == input.monthlyGradeFilterId
            val matchGroup = input.monthlyGroupFilterId == null || s.groupId == input.monthlyGroupFilterId
            matchGrade && matchGroup
        }.sortedBy { it.fullName }

        val ym = YearMonth.of(input.selectedYear, input.selectedMonth.coerceIn(1, 12))
        val monthStart = ym.atDay(1).toString()
        val monthEnd = ym.atEndOfMonth().toString()
        val monthlyStudentReport = studentId?.let { id ->
            studentById[id]?.let { student ->
                buildStudentReport(student, monthStart, monthEnd, input.attendance, input.recitations, input.exams, input.homework)
            }
        }

        val groupReport = gradeId?.let { id ->
            filteredGrades.find { it.id == id }?.let { grade ->
                buildGroupMetricReport(grade, filteredStudents, startStr, endStr, input.attendance, input.recitations, input.exams, input.homework)
            }
        }

        val topStudentsReport = if (input.tab == ReportsTab.TOP_STUDENTS && !input.isMonthlyReportMode) {
            calculateTopStudents(
                allStudents = filteredStudents,
                allRecitations = input.recitations,
                allExams = input.exams,
                allHomework = input.homework,
                allAttendance = input.attendance,
                gradeId = gradeId,
                groupId = groupId,
                mode = input.topStudentsMode,
                allGrades = filteredGrades,
                allGroups = filteredGroups,
                startDateStr = startStr,
                endDateStr = endStr
            )
        } else null

        return ReportsUiState(
            selectedTab = input.tab,
            isMonthlyReportMode = input.isMonthlyReportMode,
            quickActionScope = input.quickActionScope,
            selectedDate = selectedDate,
            startDate = input.startDate,
            endDate = input.endDate,
            selectedMonth = input.selectedMonth.coerceIn(1, 12),
            selectedYear = input.selectedYear,
            monthlyGradeFilterId = input.monthlyGradeFilterId,
            monthlyGroupFilterId = input.monthlyGroupFilterId,
            students = filteredStudents,
            monthlyFilteredStudents = monthlyFilteredStudents,
            grades = filteredGrades,
            groups = filteredGroups,
            selectedStudentId = studentId,
            selectedGradeId = gradeId,
            selectedGroupId = groupId,
            groupReportMode = input.groupReportMode,
            dashboardSummary = dashboardSummary,
            quickActionsData = quickActionsData,
            groupPeriodReport = groupPeriodReport,
            groupDailyReport = groupDailyReport,
            gradeDailyReport = gradeDailyReport,
            teacherDailyReport = teacherDailyReport,
            studentReport = studentReport,
            monthlyStudentReport = monthlyStudentReport,
            groupReport = groupReport,
            topStudentsReport = topStudentsReport,
            topStudentsMode = input.topStudentsMode
        )
    }

    private fun buildQuickActionsData(
        selectedDate: LocalDate,
        scope: QuickActionScope,
        studentById: Map<String, Student>,
        studentDailyMap: Map<Student, DailyStatusInfo>,
        groupById: Map<String, Group>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>,
        allHomework: List<Homework>
    ): QuickActionsData {
        val dateStr = selectedDate.toString()
        val sevenDaysAgoStr = selectedDate.minusDays(6).toString()

        val absentCases = studentDailyMap.entries
            .filter { (_, info) ->
                info.attendance != null &&
                    info.attendance.status == AttendanceStatus.ABSENT &&
                    info.attendance.attendanceId.isNotBlank()
            }
            .map { (student, info) ->
                val grpName = info.effectiveGroupId?.let { groupById[it]?.name } ?: "بدون مجموعة"
                StudentDailyAttendance(
                    student = student,
                    status = DailyAttendanceStatus.ABSENT,
                    note = info.note ?: grpName,
                    attendance = info.attendance
                )
            }
            .sortedBy { it.student.fullName }

        fun matchesScope(recordDate: String): Boolean = when (scope) {
            QuickActionScope.SELECTED_DATE -> recordDate == dateStr
            QuickActionScope.LAST_7_DAYS -> recordDate in sevenDaysAgoStr..dateStr
            QuickActionScope.ALL -> true
        }

        val allValidRecitations = allRecitations.mapNotNull { rec ->
            val s = studentById[rec.studentId] ?: return@mapNotNull null
            if (rec.recitationId.isBlank()) return@mapNotNull null
            StudentDailyRecitation(student = s, recitation = rec)
        }
        val scopedRecitations = allValidRecitations
            .filter { matchesScope(it.recitation.date) }
            .sortedWith(compareByDescending<StudentDailyRecitation> { it.recitation.date }.thenBy { it.student.fullName })

        val allValidExams = allExams.mapNotNull { exam ->
            val s = studentById[exam.studentId] ?: return@mapNotNull null
            if (exam.examId.isBlank()) return@mapNotNull null
            StudentDailyExam(student = s, exam = exam)
        }
        val scopedExams = allValidExams
            .filter { matchesScope(it.exam.date) }
            .sortedWith(compareByDescending<StudentDailyExam> { it.exam.date }.thenBy { it.student.fullName })

        // Strictly HomeworkStatus.NOT_COMPLETED with persisted non-blank homeworkId
        val allIncompleteHomework = allHomework.mapNotNull { hw ->
            if (hw.status != HomeworkStatus.NOT_COMPLETED || hw.homeworkId.isBlank()) return@mapNotNull null
            val s = studentById[hw.studentId] ?: return@mapNotNull null
            StudentDailyHomework(student = s, homework = hw)
        }
        val scopedIncompleteHomework = allIncompleteHomework
            .filter { matchesScope(it.homework.date) }
            .sortedWith(compareByDescending<StudentDailyHomework> { it.homework.date }.thenBy { it.student.fullName })

        return QuickActionsData(
            absentCases = absentCases,
            recitationCases = scopedRecitations,
            examCases = scopedExams,
            incompleteHomeworkCases = scopedIncompleteHomework,
            todayRecitationCount = allValidRecitations.count { it.recitation.date == dateStr },
            allRecitationCount = allValidRecitations.size,
            todayExamCount = allValidExams.count { it.exam.date == dateStr },
            allExamCount = allValidExams.size,
            todayIncompleteHomeworkCount = allIncompleteHomework.count { it.homework.date == dateStr },
            allIncompleteHomeworkCount = allIncompleteHomework.size
        )
    }

    private fun buildGroupDailyReport(
        group: Group,
        filteredGrades: List<Grade>,
        selectedDate: LocalDate,
        filteredStudents: List<Student>,
        studentDailyMap: Map<Student, DailyStatusInfo>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>
    ): GroupDailyReportData {
        val dateStr = selectedDate.toString()
        val gradeName = filteredGrades.find { it.id == group.gradeId }?.name ?: ""
        val groupStudentsWithStatus = studentDailyMap.filter { (_, info) ->
            info.effectiveGroupId == group.id
        }.map { (s, info) ->
            StudentDailyAttendance(s, info.status, info.note, info.attendance)
        }.sortedBy { it.student.fullName }

        val groupStudentMap = groupStudentsWithStatus.associateBy { it.student.studentId }
        val groupDailyRecitations = allRecitations.filter { it.date == dateStr }.mapNotNull { rec ->
            val s = groupStudentMap[rec.studentId]?.student ?: filteredStudents.find { it.studentId == rec.studentId && it.groupId == group.id }
            s?.let { StudentDailyRecitation(it, rec) }
        }.sortedBy { it.student.fullName }

        val groupDailyExams = allExams.filter { it.date == dateStr }.mapNotNull { exam ->
            val s = groupStudentMap[exam.studentId]?.student ?: filteredStudents.find { it.studentId == exam.studentId && it.groupId == group.id }
            s?.let { StudentDailyExam(it, exam) }
        }.sortedBy { it.student.fullName }

        return GroupDailyReportData(
            group = group,
            gradeName = gradeName,
            date = selectedDate,
            totalStudents = groupStudentsWithStatus.size,
            presentCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.PRESENT },
            absentCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.ABSENT },
            noRecordCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.NO_RECORD },
            studentList = groupStudentsWithStatus,
            dailyRecitations = groupDailyRecitations,
            dailyExams = groupDailyExams
        )
    }

    private fun buildGroupPeriodReport(
        group: Group,
        filteredGrades: List<Grade>,
        filteredGroups: List<Group>,
        startDate: LocalDate,
        endDate: LocalDate,
        filteredStudents: List<Student>,
        allAttendance: List<Attendance>
    ): GroupPeriodReportData {
        val startStr = startDate.toString()
        val endStr = endDate.toString()
        val gradeName = filteredGrades.find { it.id == group.gradeId }?.name ?: ""
        val groupAttendanceInRange = allAttendance.filter { it.groupId == group.id && it.date in startStr..endStr }
        val totalSessionsHeld = groupAttendanceInRange.map { it.date }.distinct().size
        val baseStudents = filteredStudents.filter { it.groupId == group.id }
        val guestIds = groupAttendanceInRange.map { it.studentId }.toSet() - baseStudents.map { it.studentId }.toSet()
        val allReporting = (baseStudents + filteredStudents.filter { it.studentId in guestIds }).distinctBy { it.studentId }

        val stats = allReporting.map { student ->
            val records = groupAttendanceInRange.filter { it.studentId == student.studentId }
            val present = records.count { it.status == AttendanceStatus.PRESENT }
            val absent = records.count { it.status == AttendanceStatus.ABSENT }
            val late = records.count { it.status == AttendanceStatus.LATE }
            val excused = records.count { it.status == AttendanceStatus.EXCUSED }
            val total = records.size
            val rate = if (total > 0) ((present + late).toFloat() / total) * 100f else 0f
            val primaryGroupName = filteredGroups.find { it.id == student.groupId }?.name ?: "بدون مجموعة"
            StudentGroupPeriodAttendance(student, primaryGroupName, present, absent, late, excused, total, rate, student.groupId != group.id)
        }.sortedWith(compareBy({ it.isGuest }, { it.student.fullName }))

        val avgRate = if (stats.isNotEmpty()) stats.map { it.attendanceRate }.average().toFloat() else 0f
        return GroupPeriodReportData(group, gradeName, startDate, endDate, totalSessionsHeld, stats.size, avgRate, stats)
    }

    private fun buildGradeDailyReport(
        grade: Grade,
        filteredGroups: List<Group>,
        filteredStudents: List<Student>,
        selectedDate: LocalDate,
        studentDailyMap: Map<Student, DailyStatusInfo>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>
    ): GradeDailyReportData {
        val dateStr = selectedDate.toString()
        val gradeGroups = filteredGroups.filter { it.gradeId == grade.id }
        val breakdowns = gradeGroups.map { g ->
            val gStudents = studentDailyMap.filter { (_, info) -> info.effectiveGroupId == g.id }
            GroupBreakdown(
                group = g,
                totalStudents = gStudents.size,
                presentCount = gStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                absentCount = gStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                noRecordCount = gStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD }
            )
        }
        val gradeStudents = studentDailyMap.filter { (s, info) ->
            val g = filteredGroups.find { it.id == info.effectiveGroupId }
            g?.gradeId == grade.id || (info.effectiveGroupId == null && s.gradeId == grade.id)
        }
        val dailyList = gradeStudents.map { (s, info) ->
            StudentDailyAttendance(s, info.status, info.note, info.attendance)
        }.sortedBy { it.student.fullName }

        val gradeStudentMap = dailyList.associateBy { it.student.studentId }
        val dailyRecs = allRecitations.filter { it.date == dateStr }.mapNotNull { rec ->
            val s = gradeStudentMap[rec.studentId]?.student ?: filteredStudents.find { it.studentId == rec.studentId && it.gradeId == grade.id }
            s?.let { StudentDailyRecitation(it, rec) }
        }.sortedBy { it.student.fullName }

        val dailyExams = allExams.filter { it.date == dateStr }.mapNotNull { exam ->
            val s = gradeStudentMap[exam.studentId]?.student ?: filteredStudents.find { it.studentId == exam.studentId && it.gradeId == grade.id }
            s?.let { StudentDailyExam(it, exam) }
        }.sortedBy { it.student.fullName }

        return GradeDailyReportData(
            grade = grade,
            date = selectedDate,
            totalStudents = gradeStudents.size,
            totalGroups = gradeGroups.size,
            presentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
            absentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
            noRecordCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD },
            groupBreakdowns = breakdowns,
            studentList = dailyList,
            dailyRecitations = dailyRecs,
            dailyExams = dailyExams
        )
    }

    private fun buildTeacherDailyReport(
        selectedDate: LocalDate,
        filteredStudents: List<Student>,
        filteredGrades: List<Grade>,
        filteredGroups: List<Group>,
        studentDailyMap: Map<Student, DailyStatusInfo>
    ): TeacherDailyReportData {
        val activeGrades = filteredGrades.count { grade ->
            filteredGroups.any { it.gradeId == grade.id } || filteredStudents.any { it.gradeId == grade.id }
        }
        val stageBreakdowns = EducationalStages.ALL_STAGES.mapNotNull { stageName ->
            val stageGrades = filteredGrades.filter { EducationalStages.isGradeMatchingStage(it.name, stageName) }
            if (stageGrades.isEmpty()) return@mapNotNull null
            val gradeReports = stageGrades.map { grade ->
                val gradeGroups = filteredGroups.filter { it.gradeId == grade.id }
                val breakdowns = gradeGroups.map { g ->
                    val gStudents = studentDailyMap.filter { (_, info) -> info.effectiveGroupId == g.id }
                    GroupBreakdown(
                        group = g,
                        totalStudents = gStudents.size,
                        presentCount = gStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                        absentCount = gStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                        noRecordCount = gStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD }
                    )
                }
                val gradeStudents = studentDailyMap.filter { (s, info) ->
                    val g = filteredGroups.find { it.id == info.effectiveGroupId }
                    g?.gradeId == grade.id || (info.effectiveGroupId == null && s.gradeId == grade.id)
                }
                GradeDailyReportData(
                    grade = grade,
                    date = selectedDate,
                    totalStudents = gradeStudents.size,
                    totalGroups = gradeGroups.size,
                    presentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                    absentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                    noRecordCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD },
                    groupBreakdowns = breakdowns
                )
            }
            StageDailyReport(
                stageName = stageName,
                totalStudents = gradeReports.sumOf { it.totalStudents },
                totalGroups = gradeReports.sumOf { it.totalGroups },
                presentCount = gradeReports.sumOf { it.presentCount },
                absentCount = gradeReports.sumOf { it.absentCount },
                noRecordCount = gradeReports.sumOf { it.noRecordCount },
                gradeBreakdowns = gradeReports
            )
        }
        return TeacherDailyReportData(
            date = selectedDate,
            totalStudents = filteredStudents.size,
            totalGroups = filteredGroups.size,
            totalGradesWithGroups = activeGrades,
            presentCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.PRESENT },
            absentCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.ABSENT },
            noRecordCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.NO_RECORD },
            stageBreakdowns = stageBreakdowns
        )
    }

    private fun buildStudentReport(
        student: Student,
        startStr: String,
        endStr: String,
        allAttendance: List<Attendance>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>,
        allHomework: List<Homework>
    ): StudentReportData {
        val sAtt = allAttendance.filter { it.studentId == student.studentId && it.date in startStr..endStr }
        val sRec = allRecitations.filter { it.studentId == student.studentId && it.date in startStr..endStr }
        val sEx = allExams.filter { it.studentId == student.studentId && it.date in startStr..endStr }
        val sHw = allHomework.filter { it.studentId == student.studentId && it.date in startStr..endStr }

        val attPresent = sAtt.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
        val attPercent = if (sAtt.isNotEmpty()) (attPresent.toFloat() / sAtt.size) * 100f else 0f
        val recAvg = if (sRec.isNotEmpty()) sRec.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f
        val hwDone = sHw.count { it.status == HomeworkStatus.COMPLETED }
        val hwPercent = if (sHw.isNotEmpty()) (hwDone.toFloat() / sHw.size) * 100f else 0f
        val exAvg = if (sEx.isNotEmpty()) sEx.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f

        return StudentReportData(
            student = student,
            attendancePercent = attPercent,
            presentCount = attPresent,
            absentCount = sAtt.count { it.status == AttendanceStatus.ABSENT },
            recitationAvg = recAvg,
            recitationCount = sRec.size,
            homeworkPercent = hwPercent,
            homeworkCompletedCount = hwDone,
            homeworkIncompleteCount = sHw.count { it.status == HomeworkStatus.NOT_COMPLETED },
            examAvg = exAvg,
            examCount = sEx.size,
            attendanceDetails = sAtt.sortedByDescending { it.date },
            recitationDetails = sRec.sortedByDescending { it.date },
            homeworkDetails = sHw.sortedByDescending { it.date },
            examDetails = sEx.sortedByDescending { it.date }
        )
    }

    private fun buildGroupMetricReport(
        grade: Grade,
        filteredStudents: List<Student>,
        startStr: String,
        endStr: String,
        allAttendance: List<Attendance>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>,
        allHomework: List<Homework>
    ): GroupReportData {
        val gradeStudents = filteredStudents.filter { it.gradeId == grade.id }
        val studentIds = gradeStudents.map { it.studentId }.toSet()
        val gAtt = allAttendance.filter { it.studentId in studentIds && it.date in startStr..endStr }
        val gRec = allRecitations.filter { it.studentId in studentIds && it.date in startStr..endStr }
        val gEx = allExams.filter { it.studentId in studentIds && it.date in startStr..endStr }
        val gHw = allHomework.filter { it.studentId in studentIds && it.date in startStr..endStr }

        val stats = gradeStudents.map { s ->
            val sAtt = gAtt.filter { it.studentId == s.studentId }
            val sRec = gRec.filter { it.studentId == s.studentId }
            val sEx = gEx.filter { it.studentId == s.studentId }
            val sAttRate = if (sAtt.isNotEmpty()) (sAtt.count { it.status == AttendanceStatus.PRESENT }.toFloat() / sAtt.size) * 100f else 0f
            val sRecRate = if (sRec.isNotEmpty()) sRec.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f
            val sExRate = if (sEx.isNotEmpty()) sEx.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f
            StudentGroupMetric(s, sAttRate, sRecRate, sExRate)
        }
        val avgAtt = if (gAtt.isNotEmpty()) (gAtt.count { it.status == AttendanceStatus.PRESENT }.toFloat() / gAtt.size) * 100f else 0f
        val avgEx = if (gEx.isNotEmpty()) gEx.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f
        return GroupReportData(
            grade = grade,
            totalStudents = gradeStudents.size,
            avgAttendance = avgAtt,
            totalRecitations = gRec.size,
            homeworkCompleted = gHw.count { it.status == HomeworkStatus.COMPLETED },
            homeworkIncomplete = gHw.count { it.status == HomeworkStatus.NOT_COMPLETED },
            totalExams = gEx.size,
            avgExamScore = avgEx,
            studentStats = stats
        )
    }

    fun calculateTopStudents(
        allStudents: List<Student>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>,
        allHomework: List<Homework>,
        allAttendance: List<Attendance>,
        gradeId: String?,
        groupId: String?,
        mode: TopStudentsMode,
        allGrades: List<Grade>,
        allGroups: List<Group>,
        startDateStr: String? = null,
        endDateStr: String? = null
    ): TopStudentsReportData {
        val studentsInScope = when (mode) {
            TopStudentsMode.CLASS -> if (gradeId != null) allStudents.filter { it.gradeId == gradeId } else allStudents
            TopStudentsMode.GROUP -> if (groupId != null) allStudents.filter { it.groupId == groupId } else allStudents
        }
        val studentIdsInScope = studentsInScope.map { it.studentId }.toSet()
        val recsInScope = (if (startDateStr != null && endDateStr != null) allRecitations.filter { it.date in startDateStr..endDateStr } else allRecitations)
            .filter { it.studentId in studentIdsInScope }
        val examsInScope = (if (startDateStr != null && endDateStr != null) allExams.filter { it.date in startDateStr..endDateStr } else allExams)
            .filter { it.studentId in studentIdsInScope }
        val hwInScope = (if (startDateStr != null && endDateStr != null) allHomework.filter { it.date in startDateStr..endDateStr } else allHomework)
            .filter { it.studentId in studentIdsInScope }

        val minRec = ReportsViewModel.MIN_RECITATIONS_REQUIRED
        val minEx = ReportsViewModel.MIN_EXAMS_REQUIRED
        val minHw = ReportsViewModel.MIN_HOMEWORK_REQUIRED

        val evaluated = studentsInScope.map { s ->
            val sRec = recsInScope.filter { it.studentId == s.studentId && it.maxScore > 0.0 }
            val sEx = examsInScope.filter { it.studentId == s.studentId && it.maxScore > 0.0 }
            val sHw = hwInScope.filter { it.studentId == s.studentId }
            val sAtt = allAttendance.filter {
                it.studentId == s.studentId && it.date in (startDateStr ?: "0000-00-00")..(endDateStr ?: "9999-99-99")
            }

            val recAvg = if (sRec.size >= minRec) sRec.map { (it.score / it.maxScore) * 100.0 }.average().toFloat() else null
            val exAvg = if (sEx.size >= minEx) sEx.map { (it.score / it.maxScore) * 100.0 }.average().toFloat() else null
            val completedHw = sHw.count { it.status == HomeworkStatus.COMPLETED }
            val hwPct = if (sHw.size >= minHw) (completedHw.toDouble() / sHw.size.toDouble() * 100.0).toFloat() else null
            val presentCount = sAtt.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
            val absentCount = sAtt.count { it.status == AttendanceStatus.ABSENT }
            val attPct = if (sAtt.size >= 3) (presentCount.toDouble() / sAtt.size.toDouble() * 100.0).toFloat() else null

            val isQualified = recAvg != null && exAvg != null && hwPct != null && attPct != null
            val overallScore = if (isQualified) (recAvg!!.toDouble() + exAvg!!.toDouble() + hwPct!!.toDouble() + attPct!!.toDouble()) / 4.0 else null

            val reasons = buildList {
                if (sRec.size < minRec) add("تسميعات: ${sRec.size}/$minRec")
                if (sEx.size < minEx) add("امتحانات: ${sEx.size}/$minEx")
                if (sHw.size < minHw) add("واجبات: ${sHw.size}/$minHw")
                if (sAtt.size < 3) add("الحضور: ${sAtt.size}/3")
            }

            TopStudent(
                student = s,
                overallScore = overallScore,
                isQualified = isQualified,
                recitationCount = sRec.size,
                recitationAvg = recAvg,
                examCount = sEx.size,
                examAvg = exAvg,
                homeworkCount = sHw.size,
                completedHomeworkCount = completedHw,
                homeworkPercent = hwPct,
                attendanceCount = sAtt.size,
                presentCount = presentCount,
                absentCount = absentCount,
                attendancePercent = attPct,
                unqualifiedReason = if (!isQualified) "ينقص: ${reasons.joinToString(" • ")}" else null
            )
        }

        val qualifiedSorted = evaluated.filter { it.isQualified && it.overallScore != null }.sortedByDescending { it.overallScore!! }
        val unqualified = evaluated.filter { !it.isQualified }.sortedBy { it.student.fullName }

        val rankedQualified = mutableListOf<TopStudent>()
        var currentRank = 1
        for (i in qualifiedSorted.indices) {
            val curr = qualifiedSorted[i]
            if (i > 0 && abs(curr.overallScore!! - qualifiedSorted[i - 1].overallScore!!) < 0.001) {
                rankedQualified.add(curr.copy(rank = rankedQualified[i - 1].rank, isTied = true))
                if (!rankedQualified[i - 1].isTied) {
                    rankedQualified[i - 1] = rankedQualified[i - 1].copy(isTied = true)
                }
            } else {
                currentRank = i + 1
                rankedQualified.add(curr.copy(rank = currentRank, isTied = false))
            }
        }

        val gradeName = allGrades.find { it.id == gradeId }?.name
        val groupName = allGroups.find { it.id == groupId }?.name
        val isDataSufficient = rankedQualified.isNotEmpty()
        return TopStudentsReportData(
            title = if (mode == TopStudentsMode.CLASS) "أوائل الصف ${gradeName ?: ""}" else "أوائل المجموعة ${groupName ?: ""}",
            students = rankedQualified,
            unqualifiedStudents = unqualified,
            selectedGradeName = gradeName,
            selectedGroupName = groupName,
            minRecitationsRequired = minRec,
            minExamsRequired = minEx,
            minHomeworkRequired = minHw,
            totalRecitationsCount = recsInScope.size,
            totalExamsCount = examsInScope.size,
            totalHomeworkCount = hwInScope.size,
            isDataSufficient = isDataSufficient,
            sufficientDataMessage = if (!isDataSufficient) "لا توجد بيانات كافية لإعداد ترتيب موثوق للأوائل حاليًا. نحتاج إلى تسجيل المزيد من التسميعات والامتحانات والواجبات." else null
        )
    }
}
