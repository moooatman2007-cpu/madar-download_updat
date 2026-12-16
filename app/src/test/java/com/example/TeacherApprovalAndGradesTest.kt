package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.Student
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.Teacher
import com.example.core.model.UpdateStudentOnlineDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.auth.KeystoreEncryptedSettings
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.PersistentTeacherProfileCache
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.SupabaseGradeRepository
import com.example.data.repository.SupabaseStudentRepository
import com.example.data.repository.SupabaseTeacherRepository
import com.example.ui.grades.GradesViewModel
import com.sun.net.httpserver.HttpServer
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TeacherApprovalAndGradesTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var remote: FakeGradeRemoteDataSource
    private var activeTeacherId: String? = "teacher-1"

    private val cacheKeyProvider = KeystoreEncryptedSettings.SecretKeyProvider {
        SecretKeySpec(ByteArray(32) { index -> (index * 7 + 11).toByte() }, "AES")
    }

    private fun newTeacherCache() = PersistentTeacherProfileCache(context, cacheKeyProvider)

    private class FakeGradeRemoteDataSource : GradeRemoteDataSource {
        val teachers = mutableMapOf<String, Teacher>()
        val gradesByTeacher = mutableMapOf<String, MutableList<Grade>>()
        var failFetch: Throwable? = null
        var failInsert: Throwable? = null
        var failUpdateName: Throwable? = null
        val fetchGradesCalls = AtomicInteger(0)
        val insertGradeCalls = AtomicInteger(0)
        val updateGradeNameCalls = mutableListOf<String>()

        override suspend fun fetchTeacherProfile(teacherId: String): Teacher? {
            failFetch?.let { throw it }
            return teachers[teacherId]
        }

        override suspend fun fetchGrades(teacherId: String): List<Grade> {
            fetchGradesCalls.incrementAndGet()
            failFetch?.let { throw it }
            return gradesByTeacher[teacherId].orEmpty().sortedBy { it.displayOrder }
        }

        override suspend fun fetchGradeById(teacherId: String, gradeId: String): Grade? {
            failFetch?.let { throw it }
            return gradesByTeacher[teacherId].orEmpty().firstOrNull { it.id == gradeId }
        }

        override suspend fun insertGrade(teacherId: String, id: String, name: String, displayOrder: Int): Grade {
            insertGradeCalls.incrementAndGet()
            failInsert?.let { throw it }
            val created = Grade(id = id, name = name, displayOrder = displayOrder, teacherId = teacherId)
            val list = gradesByTeacher.getOrPut(teacherId) { mutableListOf() }
            list.removeAll { it.id == id }
            list.add(created)
            return created
        }

        override suspend fun updateGrade(teacherId: String, id: String, name: String, displayOrder: Int): Grade {
            val updated = Grade(id = id, name = name, displayOrder = displayOrder, teacherId = teacherId)
            val list = gradesByTeacher.getOrPut(teacherId) { mutableListOf() }
            list.removeAll { it.id == id }
            list.add(updated)
            return updated
        }

        override suspend fun updateGradeName(teacherId: String, id: String, name: String) {
            updateGradeNameCalls.add(id)
            failUpdateName?.let { throw it }
            val list = gradesByTeacher[teacherId] ?: return
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) {
                list[idx] = list[idx].copy(name = name)
            }
        }

        override suspend fun hasStudentsInGrade(teacherId: String, gradeId: String): Boolean = false
        override suspend fun hasGroupsInGrade(teacherId: String, gradeId: String): Boolean = false
        override suspend fun deleteGrade(teacherId: String, id: String) {
            gradesByTeacher[teacherId]?.removeAll { it.id == id }
        }
    }

    private fun buildOfflineStudentRepo(): SupabaseStudentRepository {
        val offlineStudentRemote = object : StudentRemoteDataSource {
            override suspend fun fetchStudents(teacherId: String): List<Student> = emptyList()
            override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? = null
            override suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student? = null
            override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student = throw UnknownHostException("offline")
            override suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto): Student =
                throw UnknownHostException("offline")
            override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {}
        }
        return SupabaseStudentRepository(
            remoteDataSource = offlineStudentRemote,
            teacherIdProvider = { activeTeacherId },
            sessionActiveChecker = { id -> activeTeacherId == id },
            ioDispatcher = testDispatcher
        )
    }

    private fun buildGradeRepo(): SupabaseGradeRepository {
        return SupabaseGradeRepository(
            remoteDataSource = remote,
            teacherIdProvider = { activeTeacherId },
            teacherStageMetadataProvider = { null },
            sessionActiveChecker = { id -> activeTeacherId == id },
            ioDispatcher = testDispatcher
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("madar_teacher_profile_fallback", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("madar_teacher_profile_enc", Context.MODE_PRIVATE).edit().clear().commit()

        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)

        activeTeacherId = "teacher-1"
        SupabaseClientProvider.mockTeacherId = "teacher-1"
        AccountSessionManager.setActiveTeacherId("teacher-1")
        remote = FakeGradeRemoteDataSource()
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        SupabaseClientProvider.mockTeacherId = null
        db.close()
        DatabaseProvider.resetForTesting()
        Dispatchers.resetMain()
    }

    @Test
    fun `application init configures single Room AppDatabase instance`() {
        DatabaseProvider.resetForTesting()
        DatabaseProvider.init(context)
        val first = DatabaseProvider.getDatabase()
        val second = DatabaseProvider.getDatabase()
        assertSame(first, second)
        first.close()
    }

    @Test
    fun `pending teacher approval refresh transitions to active, persists cache, and restores offline after cold restart`() = runBlocking {
        val teacherId = "teacher-approval-1"
        SupabaseClientProvider.mockTeacherId = null
        activeTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        var serverStatus = "pending"
        var serverErrorCode: Int? = null

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/v1/teachers") { exchange ->
            val err = serverErrorCode
            if (err != null) {
                val errBody = """{"code":"42501","message":"Unauthorized JWT"}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(err, errBody.size.toLong())
                exchange.responseBody.use { it.write(errBody) }
                return@createContext
            }
            val payload = """
                [{
                  "id":"$teacherId",
                  "email":"new.teacher@madar.app",
                  "full_name":"أ. سارة محمود",
                  "educational_stage":"الإعدادية",
                  "account_status":"$serverStatus",
                  "plan_id":"dfb4325b-33b8-4930-9250-8c5a2a389352",
                  "subscription_status":"active"
                }]
            """.trimIndent().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()

        fun createClient(baseUrl: String) = createSupabaseClient(
            supabaseUrl = baseUrl,
            supabaseKey = "test-publishable-key"
        ) {
            install(Auth) {
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
            }
            install(Postgrest)
            defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true; isLenient = true })
        }

        val liveClient = createClient("http://127.0.0.1:${server.address.port}")
        val offlineClient = createClient("http://127.0.0.1:1")

        try {
            val cacheSession1 = newTeacherCache()
            val repoOnline = SupabaseTeacherRepository(
                client = liveClient,
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { id -> id == teacherId },
                ioDispatcher = Dispatchers.IO,
                localCache = cacheSession1
            )

            // 1. Register -> pending stays on StatusScreen
            val pendingProfile = repoOnline.fetchCurrentTeacher()
            assertNotNull(pendingProfile)
            assertEquals("pending", pendingProfile?.accountStatus)
            assertEquals("pending", cacheSession1.get(teacherId)?.accountStatus)

            // 2. Admin approves manually -> user clicks "التحقق من حالة الحساب" -> active without logout
            serverStatus = "active"
            val activeProfile = repoOnline.fetchCurrentTeacher()
            assertNotNull(activeProfile)
            assertEquals("active", activeProfile?.accountStatus)
            assertEquals("الإعدادية", activeProfile?.educationalStage)
            assertEquals("active", cacheSession1.get(teacherId)?.accountStatus)

            // 3. Cold app restart with internet disconnected (fresh repo + empty RAM + offline client)
            val cacheAfterRestart = newTeacherCache()
            val repoOfflineRestart = SupabaseTeacherRepository(
                client = offlineClient,
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { id -> id == teacherId },
                ioDispatcher = Dispatchers.IO,
                localCache = cacheAfterRestart
            )
            val restoredOffline = repoOfflineRestart.fetchCurrentTeacher()
            assertNotNull(restoredOffline)
            assertEquals("active", restoredOffline?.accountStatus)
            assertEquals("الإعدادية", restoredOffline?.educationalStage)
        } finally {
            liveClient.close()
            offlineClient.close()
            server.stop(0)
        }
    }

    @Test
    fun `offline startup without any prior verified cache never assumes active`() = runBlocking {
        val teacherId = "teacher-never-verified"
        SupabaseClientProvider.mockTeacherId = null
        activeTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        val offlineClient = createSupabaseClient(
            supabaseUrl = "http://127.0.0.1:1",
            supabaseKey = "test-publishable-key"
        ) {
            install(Auth) {
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
            }
            install(Postgrest)
            defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true; isLenient = true })
        }

        try {
            val freshCache = newTeacherCache()
            assertNull(freshCache.get(teacherId))
            val repo = SupabaseTeacherRepository(
                client = offlineClient,
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { id -> id == teacherId },
                ioDispatcher = Dispatchers.IO,
                localCache = freshCache
            )

            val result = repo.fetchCurrentTeacher()
            assertNotNull(result)
            assertEquals("pending", result?.accountStatus)
            assertNull("Unverified offline fallback must never be saved to persistent cache", freshCache.get(teacherId))
        } finally {
            offlineClient.close()
        }
    }

    @Test
    fun `auth or 403 error on fetchCurrentTeacher clears persistent cache and throws`() = runBlocking {
        val teacherId = "teacher-revoked-1"
        SupabaseClientProvider.mockTeacherId = null
        activeTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        val cache = newTeacherCache()
        cache.save(Teacher(id = teacherId, email = "revoked@madar.app", accountStatus = "active"))
        assertEquals("active", cache.get(teacherId)?.accountStatus)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/v1/teachers") { exchange ->
            val err = """{"message":"401 Unauthorized JWT expired"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(401, err.size.toLong())
            exchange.responseBody.use { it.write(err) }
        }
        server.start()

        val client = createSupabaseClient(
            supabaseUrl = "http://127.0.0.1:${server.address.port}",
            supabaseKey = "test-publishable-key"
        ) {
            install(Auth) {
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
            }
            install(Postgrest)
            defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true; isLenient = true })
        }

        try {
            val repo = SupabaseTeacherRepository(
                client = client,
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { id -> id == teacherId },
                ioDispatcher = Dispatchers.IO,
                localCache = cache
            )
            var thrown: Throwable? = null
            try {
                repo.fetchCurrentTeacher()
            } catch (t: Throwable) {
                thrown = t
            }
            assertNotNull(thrown)
            assertNull("401/403 must wipe persisted profile cache", cache.get(teacherId))
        } finally {
            client.close()
            server.stop(0)
        }
    }

    @Test
    fun `end to end grades sync saves public grades to Room, displays in GradesViewModel, and survives cold offline restart without creating groups`() = runTest(testDispatcher) {
        val teacherId = "teacher-e2e-1"
        activeTeacherId = teacherId
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        val verifiedTeacher = Teacher(
            id = teacherId,
            email = "e2e@madar.app",
            fullName = "أ. محمود",
            educationalStage = EducationalStages.PREPARATORY,
            accountStatus = "active"
        )
        remote.teachers[teacherId] = verifiedTeacher
        remote.gradesByTeacher[teacherId] = mutableListOf(
            Grade(id = "g-1", name = "الصف الأول الإعدادي", displayOrder = 1, teacherId = null),
            Grade(id = "g-2", name = "الصف الثاني الإعدادي", displayOrder = 2, teacherId = null),
            Grade(id = "g-3", name = "الصف الثالث الإعدادي", displayOrder = 3, teacherId = null)
        )

        val gradeRepo1 = buildGradeRepo()
        val refreshRes = gradeRepo1.refreshGradesResult(EducationalStages.PREPARATORY)
        assertTrue(refreshRes.isSuccess)

        // Verify saved to Room with proper non-null teacherId
        val roomRows = db.gradeDao().getAllGradesSync(teacherId)
        assertEquals(3, roomRows.size)
        assertEquals(listOf("الأول الإعدادي", "الثاني الإعدادي", "الثالث الإعدادي"), roomRows.map { it.name })
        assertTrue(roomRows.all { it.teacherId == teacherId })

        // Verify NO groups were auto-created at any step
        assertTrue(db.groupDao().observeGroupsByTeacher(teacherId).first().isEmpty())

        // Simulate full cold restart with internet completely disconnected
        remote.failFetch = UnknownHostException("Unable to resolve host")
        val gradeRepoAfterRestart = buildGradeRepo()
        val teacherRepoAfterRestart = object : com.example.data.repository.TeacherRepository {
            private val state = kotlinx.coroutines.flow.MutableStateFlow<Teacher?>(verifiedTeacher)
            override fun getCurrentTeacher() = state
            override suspend fun fetchCurrentTeacher() = verifiedTeacher
            override suspend fun updateTeacherProfile(
                fullName: String,
                phoneNumber: String?,
                subject: String?,
                centerName: String?,
                educationalStage: String?,
                avatarUrl: String?
            ) = Result.success(verifiedTeacher)
            override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String) = Result.success("")
            override suspend fun deleteAvatar() = Result.success(Unit)
        }

        val viewModel = GradesViewModel(
            gradeRepository = gradeRepoAfterRestart,
            studentRepository = buildOfflineStudentRepo(),
            teacherRepository = teacherRepoAfterRestart
        )
        advanceUntilIdle()

        val uiState = viewModel.uiState.value
        assertEquals(3, uiState.grades.size)
        assertEquals(listOf("الأول الإعدادي", "الثاني الإعدادي", "الثالث الإعدادي"), uiState.grades.map { it.name })
        assertTrue("Offline refresh failure should set isOfflineError banner while keeping Room grades visible", uiState.isOfflineError)
        assertTrue(db.groupDao().observeGroupsByTeacher(teacherId).first().isEmpty())
    }

    @Test
    fun `repeated grade refresh does not create duplicates in Room and ignores unique conflict`() = runTest(testDispatcher) {
        val teacherId = "teacher-nodup"
        activeTeacherId = teacherId
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        remote.teachers[teacherId] = Teacher(id = teacherId, educationalStage = EducationalStages.PREPARATORY, accountStatus = "active")
        remote.gradesByTeacher[teacherId] = mutableListOf(
            Grade(id = "g-p1", name = "الأول الإعدادي", displayOrder = 1, teacherId = teacherId),
            Grade(id = "g-p2", name = "الثاني الإعدادي", displayOrder = 2, teacherId = teacherId),
            Grade(id = "g-p3", name = "الثالث الإعدادي", displayOrder = 3, teacherId = teacherId)
        )

        val repo = buildGradeRepo()
        assertTrue(repo.refreshGradesResult(EducationalStages.PREPARATORY).isSuccess)
        assertTrue(repo.refreshGradesResult(EducationalStages.PREPARATORY).isSuccess)
        assertTrue(repo.refreshGradesResult(EducationalStages.PREPARATORY).isSuccess)

        val stored = db.gradeDao().getAllGradesSync(teacherId)
        assertEquals(3, stored.size)
        assertEquals(3, stored.map { it.id }.distinct().size)

        // Missing grade triggering unique 23505 race condition is handled idempotently
        remote.gradesByTeacher[teacherId]!!.removeAt(2)
        remote.failInsert = IllegalStateException("duplicate key value violates unique constraint (23505)")
        val conflictRes = repo.refreshGradesResult(EducationalStages.PREPARATORY)
        assertTrue(conflictRes.isSuccess)
    }

    @Test
    fun `RLS or network error during ensureStageGrades returns Result failure instead of fake empty success`() = runTest(testDispatcher) {
        val teacherId = "teacher-rls-fail"
        activeTeacherId = teacherId
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        remote.teachers[teacherId] = Teacher(id = teacherId, educationalStage = EducationalStages.PREPARATORY, accountStatus = "active")
        remote.gradesByTeacher[teacherId] = mutableListOf() // Empty remote triggers ensureStageGrades insert
        remote.failInsert = IllegalStateException("new row violates row-level security policy for table grades (42501)")

        val repo = buildGradeRepo()
        val result = repo.refreshGradesResult(EducationalStages.PREPARATORY)
        assertTrue("RLS insert failure must propagate Result.failure, never empty success", result.isFailure)
        assertTrue(db.gradeDao().getAllGradesSync(teacherId).isEmpty())
    }

    @Test
    fun `refreshGradesResult skips normalizing grades with pending Outbox operations and preserves local edit`() = runTest(testDispatcher) {
        val teacherId = "teacher-outbox-pres"
        activeTeacherId = teacherId
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        val localEditedGrade = Grade(
            id = "g-local-edit",
            name = "الصف الأول الإعدادي - معدل محلياً",
            displayOrder = 1,
            teacherId = teacherId
        )
        remote.teachers[teacherId] = Teacher(id = teacherId, educationalStage = EducationalStages.PREPARATORY, accountStatus = "active")
        remote.gradesByTeacher[teacherId] = mutableListOf(
            Grade(id = "g-local-edit", name = "الصف الأول الإعدادي", displayOrder = 1, teacherId = teacherId),
            Grade(id = "g-sync-2", name = "الصف الثاني الإعدادي", displayOrder = 2, teacherId = teacherId),
            Grade(id = "g-sync-3", name = "الصف الثالث الإعدادي", displayOrder = 3, teacherId = teacherId)
        )

        val repo = buildGradeRepo()
        db.gradeDao().upsertGrade(
            com.example.data.local.entity.GradeEntity(
                id = localEditedGrade.id,
                teacherId = teacherId,
                name = localEditedGrade.name,
                displayOrder = 1,
                studentCount = 0
            )
        )
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "GRADE_UPDATE_${teacherId}_${localEditedGrade.id}",
                operationType = "UPDATE",
                entityType = "GRADE",
                entityId = localEditedGrade.id,
                payload = "{}",
                createdAt = System.currentTimeMillis(),
                status = "PENDING",
                teacherId = teacherId
            )
        )

        val result = repo.refreshGradesResult(EducationalStages.PREPARATORY)
        assertTrue(result.isSuccess)

        // Pending grade must NOT trigger remote updateGradeName or overwrite local Room edit
        assertFalse(remote.updateGradeNameCalls.contains("g-local-edit"))
        assertEquals("الصف الأول الإعدادي - معدل محلياً", db.gradeDao().getGradeByIdSync(teacherId, "g-local-edit")?.name)
        assertEquals("الثاني الإعدادي", db.gradeDao().getGradeByIdSync(teacherId, "g-sync-2")?.name)
    }

    @Test
    fun `updateTeacherProfile preserves verified active accountStatus in PersistentTeacherProfileCache`() = runBlocking {
        val teacherId = "teacher-profile-preserve"
        SupabaseClientProvider.mockTeacherId = null
        activeTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/v1/teachers") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/json")
            if (exchange.requestMethod == "GET") {
                val payload = """
                    [{
                      "id":"$teacherId",
                      "email":"active@madar.app",
                      "full_name":"أ. خالد",
                      "educational_stage":"الإعدادية",
                      "account_status":"active",
                      "plan_id":"free-plan-1",
                      "subscription_status":"active"
                    }]
                """.trimIndent().toByteArray()
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            } else {
                val emptyArr = "[]".toByteArray()
                exchange.sendResponseHeaders(200, emptyArr.size.toLong())
                exchange.responseBody.use { it.write(emptyArr) }
            }
        }
        server.start()

        val client = createSupabaseClient(
            supabaseUrl = "http://127.0.0.1:${server.address.port}",
            supabaseKey = "test-publishable-key"
        ) {
            install(Auth) {
                sessionManager = MemorySessionManager()
                codeVerifierCache = MemoryCodeVerifierCache()
            }
            install(Postgrest)
            defaultSerializer = KotlinXSerializer(Json { ignoreUnknownKeys = true; isLenient = true })
        }

        try {
            val cache = newTeacherCache()
            val repo = SupabaseTeacherRepository(
                client = client,
                teacherIdProvider = { teacherId },
                sessionActiveChecker = { id -> id == teacherId },
                ioDispatcher = Dispatchers.IO,
                localCache = cache
            )

            val fetched = repo.fetchCurrentTeacher()
            assertEquals("active", fetched?.accountStatus)

            val updateRes = repo.updateTeacherProfile(
                fullName = "أ. خالد المعدل",
                phoneNumber = "01011223344",
                subject = "الرياضيات",
                centerName = "سنتر النور",
                educationalStage = "الثانوية",
                avatarUrl = null
            )
            assertTrue(updateRes.isSuccess)
            val updated = updateRes.getOrThrow()
            assertEquals("active", updated.accountStatus)
            assertEquals("free-plan-1", updated.planId)
            assertEquals("active", cache.get(teacherId)?.accountStatus)
            assertEquals("الثانوية", cache.get(teacherId)?.educationalStage)
        } finally {
            client.close()
            server.stop(0)
        }
    }
}
