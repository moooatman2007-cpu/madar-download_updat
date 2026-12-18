package com.example.data.repository

import android.content.Context

object RepositoryProvider {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedPinManager: com.example.data.security.FinancialPrivacyPinManager? = null

    @Volatile
    private var cachedNetworkMonitor: com.example.data.sync.NetworkMonitor? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        cachedPinManager = com.example.data.security.FinancialPrivacyPinManager(context.applicationContext)
        cachedNetworkMonitor = com.example.data.sync.ConnectivityNetworkMonitor(context.applicationContext)
        com.example.data.local.DatabaseProvider.init(context)
        com.example.data.sync.OutboxSyncScheduler.init(context)
        com.example.data.chat.TeacherChatLocalStore.initialize(context)
        com.example.data.chat.TeacherChatSyncScheduler.initialize(context)
    }

    val networkMonitor: com.example.data.sync.NetworkMonitor?
        get() = cachedNetworkMonitor ?: appContext?.let { ctx ->
            synchronized(this) {
                cachedNetworkMonitor ?: com.example.data.sync.ConnectivityNetworkMonitor(ctx).also {
                    cachedNetworkMonitor = it
                }
            }
        }

    val financialPrivacyPinManager: com.example.data.security.FinancialPrivacyPinManager?
        get() = cachedPinManager ?: appContext?.let { ctx ->
            synchronized(this) {
                cachedPinManager ?: com.example.data.security.FinancialPrivacyPinManager(ctx).also {
                    cachedPinManager = it
                }
            }
        }

    val teacherRepository: TeacherRepository by lazy {
        val cache = appContext?.let { PersistentTeacherProfileCache(it) }
        SupabaseTeacherRepository(localCache = cache)
    }

    val gradeRepository: GradeRepository by lazy {
        SupabaseGradeRepository()
    }

    val studentRepository: StudentRepository by lazy {
        SupabaseStudentRepository()
    }

    val settingsRepository: SettingsRepository by lazy {
        try {
            val ctx = appContext ?: throw IllegalStateException("RepositoryProvider not initialized with Context.")
            DataStoreSettingsRepository(ctx)
        } catch (_: Throwable) {
            MockSettingsRepository()
        }
    }

    val attendanceRepository: AttendanceRepository by lazy {
        SupabaseAttendanceRepository()
    }

    val recitationRepository: RecitationRepository by lazy {
        SupabaseRecitationRepository()
    }

    val examRepository: ExamRepository by lazy {
        SupabaseExamRepository()
    }

    val monthlyReportRepository: MonthlyReportRepository by lazy {
        SupabaseMonthlyReportRepository(networkMonitor = networkMonitor)
    }

    val homeworkRepository: HomeworkRepository by lazy {
        SupabaseHomeworkRepository()
    }

    val groupRepository: GroupRepository by lazy {
        SupabaseGroupRepository(
            onStudentUpdated = { updatedStudent ->
                (studentRepository as? SupabaseStudentRepository)?.updateStudentInMemory(updatedStudent)
            }
        )
    }

    val paymentRepository: PaymentRepository by lazy {
        SupabasePaymentRepository()
    }

    val notificationEventRepository: NotificationEventRepository by lazy {
        SupabaseNotificationEventRepository()
    }

    val subscriptionRepository: SubscriptionRepository by lazy {
        SupabaseSubscriptionRepository()
    }

    fun clearAllSessionCaches() {
        (teacherRepository as? SupabaseTeacherRepository)?.clearCache()
        (gradeRepository as? SupabaseGradeRepository)?.clearCache()
        (studentRepository as? SupabaseStudentRepository)?.clearCache()
        (groupRepository as? SupabaseGroupRepository)?.clearCache()
        (attendanceRepository as? SupabaseAttendanceRepository)?.clearCache()
        (examRepository as? SupabaseExamRepository)?.clearCache()
        (recitationRepository as? SupabaseRecitationRepository)?.clearCache()
        (homeworkRepository as? SupabaseHomeworkRepository)?.clearCache()
        (paymentRepository as? SupabasePaymentRepository)?.clearCache()
        (monthlyReportRepository as? SupabaseMonthlyReportRepository)?.clearCache()
    }
}
