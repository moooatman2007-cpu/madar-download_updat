package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.MonthlyReport
import com.example.core.model.StudentMonthlyPerformance
import com.example.core.model.SupabaseMonthlyReportDto
import com.example.core.model.Teacher
import com.example.data.auth.AccountSessionManager
import com.example.data.auth.LocalOfflineSessionStore
import com.example.data.local.AppDatabase
import com.example.data.repository.MonthlyReportRemoteDataSource
import com.example.data.repository.SupabaseMonthlyReportRepository
import com.example.data.repository.SupabaseTeacherRepository
import com.example.data.repository.TeacherProfileCache
import com.example.data.sync.NetworkMonitor
import com.example.data.sync.NetworkStatusSnapshot
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OfflineClosureVerificationTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var settings: InMemorySettings

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = InMemorySettings()
        LocalOfflineSessionStore.setSettingsForTesting(settings)
        AccountSessionManager.setActiveTeacherId(null)
    }

    @After
    fun tearDown() {
        db.close()
        AccountSessionManager.setActiveTeacherId(null)
        LocalOfflineSessionStore.clear()
        LocalOfflineSessionStore.setSettingsForTesting(null)
        Dispatchers.resetMain()
    }

    @Test
    fun durableSessionSave_survivesImmediateClose_andClearPreventsRestore() = runTest {
        val saved = LocalOfflineSessionStore.saveAuthenticatedSessionDurable(
            teacherId = "teacher-durable-1",
            email = "durable@madar.test",
            accountStatus = "active",
            verifiedAtMs = 1_700_000_555_000L
        )
        assertTrue(saved)

        // Simulate immediate process kill: keep underlying Settings, wipe in-memory state.
        LocalOfflineSessionStore.setSettingsForTesting(settings)
        AccountSessionManager.setActiveTeacherId(null)

        val restored = LocalOfflineSessionStore.loadRestorableSession()
        assertNotNull(restored)
        assertEquals("teacher-durable-1", restored?.teacherId)
        assertEquals("durable@madar.test", restored?.email)
        assertEquals("active", restored?.accountStatus)

        // Explicit logout clears durably so next launch cannot restore session.
        val cleared = LocalOfflineSessionStore.clearDurable()
        assertTrue(cleared)
        LocalOfflineSessionStore.setSettingsForTesting(settings)
        assertNull(LocalOfflineSessionStore.loadRestorableSession())
        assertFalse(AccountSessionManager.isSessionActive("teacher-durable-1"))
    }

    @Test
    fun teacherProfile_restoredOfflineFromCache_withoutSupabaseCurrentUser() = runTest {
        val fakeTeacher = Teacher(
            id = "teacher-offline-profile",
            email = "prof@madar.test",
            fullName = "أ. كريم عبد الله",
            educationalStage = "preparatory",
            accountStatus = "active"
        )
        val cache = InMemoryTeacherProfileCache().apply { save(fakeTeacher) }
        val offlineClient: SupabaseClient = createSupabaseClient(
            supabaseUrl = "https://example.invalid",
            supabaseKey = "test-anon-key"
        ) {
            install(Postgrest)
        }
        val repo = SupabaseTeacherRepository(
            client = offlineClient,
            teacherIdProvider = { "teacher-offline-profile" },
            sessionActiveChecker = { it == "teacher-offline-profile" },
            ioDispatcher = testDispatcher,
            localCache = cache
        )

        // Flow immediately emits cached teacher name & basic profile offline.
        val observed = repo.getCurrentTeacher().first()
        assertNotNull(observed)
        assertEquals("أ. كريم عبد الله", observed?.fullName)
        assertEquals("prof@madar.test", observed?.email)
        assertEquals("preparatory", observed?.educationalStage)
        assertEquals("active", observed?.accountStatus)
    }

    @Test
    fun monthlyReports_cachedInRoomOffline_andRefreshedOnlineWithoutDuplicates() = runTest {
        var online = true
        var serverReports = listOf(
            MonthlyReport(
                reportId = "rep-10",
                studentId = "stu-1",
                month = 10,
                year = 2026,
                teacherNote = "ملاحظة شهر أكتوبر"
            )
        )

        val remote = object : MonthlyReportRemoteDataSource {
            override suspend fun fetchReportsForStudent(teacherId: String, studentId: String): List<MonthlyReport> {
                if (!online) throw IOException("No internet connection")
                return serverReports
            }

            override suspend fun fetchMonthlyReport(
                teacherId: String,
                studentId: String,
                year: Int,
                month: Int
            ): SupabaseMonthlyReportDto? {
                if (!online) throw IOException("No internet connection")
                return serverReports.firstOrNull { it.studentId == studentId && it.year == year && it.month == month }?.let {
                    SupabaseMonthlyReportDto(
                        id = it.reportId,
                        teacherId = teacherId,
                        studentId = it.studentId,
                        year = it.year,
                        month = it.month,
                        teacherNote = it.teacherNote
                    )
                }
            }

            override suspend fun updateMonthlyReport(
                teacherId: String,
                reportId: String,
                dto: SupabaseMonthlyReportDto
            ): MonthlyReport = throw UnsupportedOperationException()

            override suspend fun insertMonthlyReport(dto: SupabaseMonthlyReportDto): MonthlyReport =
                throw UnsupportedOperationException()

            override suspend fun fetchStudentMonthlyPerformance(
                studentId: String,
                year: Int,
                month: Int
            ): StudentMonthlyPerformance? = null

            override suspend fun fetchGradeMonthlyPerformanceList(
                gradeId: String?,
                year: Int,
                month: Int
            ): List<StudentMonthlyPerformance> = emptyList()
        }

        val repo = SupabaseMonthlyReportRepository(
            remoteDataSource = remote,
            teacherIdProvider = { "teacher-rep-1" },
            sessionActiveChecker = { it == "teacher-rep-1" },
            ioDispatcher = testDispatcher,
            localDaoProvider = { db.monthlyReportDao() }
        )

        // 1. Online fetch persists to Room.
        val onlineList = repo.fetchReportsForStudentResult("stu-1")
        assertTrue(onlineList.isSuccess)
        assertEquals(1, onlineList.getOrNull()?.size)

        // 2. Offline read returns real cached report (no fake data).
        online = false
        val offlineList = repo.fetchReportsForStudentResult("stu-1")
        assertTrue(offlineList.isSuccess)
        assertEquals("ملاحظة شهر أكتوبر", offlineList.getOrNull()?.first()?.teacherNote)

        // A cached report is reusable only for the exact requested month.
        val offlineExact = repo.fetchMonthlyReportResult("stu-1", 2026, 10)
        assertTrue(offlineExact.isSuccess)
        assertEquals("rep-10", offlineExact.getOrNull()?.reportId)

        // December was never cached; do not silently show October as December.
        val offlineUncachedMonth = repo.fetchMonthlyReportResult("stu-1", 2026, 12)
        assertTrue(offlineUncachedMonth.isFailure)
        assertTrue(offlineUncachedMonth.getOrNull() == null)

        // 3. Uncached student offline returns failure (never fabricates demo report).
        val uncached = repo.fetchReportsForStudentResult("stu-never-cached")
        assertTrue(uncached.isFailure)

        // 4. Online resumes: updates existing row without duplicating (primary key teacher+student+year+month).
        online = true
        serverReports = listOf(
            MonthlyReport(
                reportId = "rep-10",
                studentId = "stu-1",
                month = 10,
                year = 2026,
                teacherNote = "ملاحظة محدثة بعد عودة الإنترنت"
            )
        )
        val refreshed = repo.fetchReportsForStudentResult("stu-1")
        assertTrue(refreshed.isSuccess)
        assertEquals(1, refreshed.getOrNull()?.size)
        val persisted = db.monthlyReportDao().getReportsForStudent("teacher-rep-1", "stu-1")
        assertEquals(1, persisted.size)
        assertEquals("ملاحظة محدثة بعد عودة الإنترنت", persisted.first().teacherNote)
    }

    @Test
    fun monthlyReport_saveOfflinePersistsLocallyAndQueuesSyncAtomically() = runTest {
        var remoteCalls = 0
        val remote = object : MonthlyReportRemoteDataSource {
            override suspend fun fetchMonthlyReport(
                teacherId: String,
                studentId: String,
                year: Int,
                month: Int
            ): SupabaseMonthlyReportDto? {
                remoteCalls++
                throw IOException("No internet connection")
            }

            override suspend fun updateMonthlyReport(
                teacherId: String,
                reportId: String,
                dto: SupabaseMonthlyReportDto
            ): MonthlyReport = throw IOException("No internet connection")

            override suspend fun insertMonthlyReport(dto: SupabaseMonthlyReportDto): MonthlyReport =
                throw IOException("No internet connection")

            override suspend fun fetchStudentMonthlyPerformance(
                studentId: String,
                year: Int,
                month: Int
            ): StudentMonthlyPerformance? = null

            override suspend fun fetchGradeMonthlyPerformanceList(
                gradeId: String?,
                year: Int,
                month: Int
            ): List<StudentMonthlyPerformance> = emptyList()
        }

        val repo = SupabaseMonthlyReportRepository(
            remoteDataSource = remote,
            teacherIdProvider = { "teacher-offline-report" },
            sessionActiveChecker = { it == "teacher-offline-report" },
            ioDispatcher = testDispatcher,
            localDaoProvider = { db.monthlyReportDao() },
            databaseProvider = { db },
            networkMonitor = object : NetworkMonitor {
                override val isOnline = flowOf(false)
                override fun currentSnapshot() = NetworkStatusSnapshot(
                    isNetworkAvailable = false,
                    isInternetValidated = false
                )
            }
        )

        val saved = repo.saveOrUpdateMonthlyReport(
            studentId = "student-offline-report",
            year = 2026,
            month = 12,
            teacherNote = "يحتاج إلى متابعة الحفظ"
        )

        assertTrue(saved.isSuccess)
        assertEquals("يحتاج إلى متابعة الحفظ", saved.getOrThrow().teacherNote)
        assertTrue(saved.getOrThrow().reportId.isNotBlank())
        assertEquals("Local save must not call Supabase while offline", 0, remoteCalls)

        val cached = db.monthlyReportDao().getReport(
            "teacher-offline-report",
            "student-offline-report",
            2026,
            12
        )
        assertNotNull(cached)
        assertEquals("يحتاج إلى متابعة الحفظ", cached?.teacherNote)
        assertEquals(saved.getOrThrow().reportId, cached?.reportId)

        val pending = db.outboxDao().getPendingOperationsForTeacher("teacher-offline-report")
        assertEquals(1, pending.size)
        assertEquals("MONTHLY_REPORT", pending.single().entityType)
        assertEquals("UPSERT", pending.single().operationType)
        assertEquals("student-offline-report::2026::12", pending.single().entityId)

        val exactOfflineRead = repo.fetchMonthlyReportResult("student-offline-report", 2026, 12)
        assertTrue(exactOfflineRead.isSuccess)
        assertEquals("يحتاج إلى متابعة الحفظ", exactOfflineRead.getOrThrow()?.teacherNote)
        assertEquals("Pending local report must not be overwritten by a server refresh", 0, remoteCalls)

        val allOfflineReports = repo.fetchReportsForStudentResult("student-offline-report")
        assertTrue(allOfflineReports.isSuccess)
        assertEquals(1, allOfflineReports.getOrThrow().size)
        assertEquals("يحتاج إلى متابعة الحفظ", allOfflineReports.getOrThrow().single().teacherNote)
    }

    private class InMemoryTeacherProfileCache : TeacherProfileCache {
        private val map = mutableMapOf<String, Teacher>()
        override fun get(teacherId: String): Teacher? = map[teacherId]
        override fun save(teacher: Teacher) { map[teacher.id] = teacher }
        override fun clear(teacherId: String) { map.remove(teacherId) }
    }

    private class InMemorySettings : Settings {
        private val store = mutableMapOf<String, Any>()
        override val keys: Set<String> get() = store.keys.toSet()
        override val size: Int get() = store.size
        override fun clear() = store.clear()
        override fun remove(key: String) { store.remove(key) }
        override fun hasKey(key: String): Boolean = store.containsKey(key)
        override fun putInt(key: String, value: Int) { store[key] = value }
        override fun getInt(key: String, defaultValue: Int): Int = store[key] as? Int ?: defaultValue
        override fun getIntOrNull(key: String): Int? = store[key] as? Int
        override fun putLong(key: String, value: Long) { store[key] = value }
        override fun getLong(key: String, defaultValue: Long): Long = store[key] as? Long ?: defaultValue
        override fun getLongOrNull(key: String): Long? = store[key] as? Long
        override fun putString(key: String, value: String) { store[key] = value }
        override fun getString(key: String, defaultValue: String): String = store[key] as? String ?: defaultValue
        override fun getStringOrNull(key: String): String? = store[key] as? String
        override fun putFloat(key: String, value: Float) { store[key] = value }
        override fun getFloat(key: String, defaultValue: Float): Float = store[key] as? Float ?: defaultValue
        override fun getFloatOrNull(key: String): Float? = store[key] as? Float
        override fun putDouble(key: String, value: Double) { store[key] = value }
        override fun getDouble(key: String, defaultValue: Double): Double = store[key] as? Double ?: defaultValue
        override fun getDoubleOrNull(key: String): Double? = store[key] as? Double
        override fun putBoolean(key: String, value: Boolean) { store[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = store[key] as? Boolean ?: defaultValue
        override fun getBooleanOrNull(key: String): Boolean? = store[key] as? Boolean
    }
}
