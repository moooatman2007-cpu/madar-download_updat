package com.example

import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.auth.LocalOfflineSessionStore
import com.example.data.auth.LocalOfflineSessionStoreContract
import com.example.data.auth.LocalSessionSnapshot
import com.example.data.repository.TeacherRepository
import com.example.ui.auth.AuthGateway
import com.example.ui.auth.AuthState
import com.example.ui.auth.AuthViewModel
import com.example.ui.auth.SignUpMetadata
import com.russhwolf.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
class OfflineStartupPersistentLoginTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeSettings: InMemorySettings

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeSettings = InMemorySettings()
        LocalOfflineSessionStore.setSettingsForTesting(fakeSettings)
        SupabaseClientProvider.mockTeacherId = null
        AccountSessionManager.setActiveTeacherId(null)
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        SupabaseClientProvider.mockTeacherId = null
        LocalOfflineSessionStore.clear()
        LocalOfflineSessionStore.setSettingsForTesting(null)
        Dispatchers.resetMain()
    }

    @Test
    fun offlineColdStart_restoresActiveLocalSession_withoutWaitingForSupabase() = runTest {
        val store = FakeOfflineSessionStore().apply {
            saveAuthenticatedSession(
                teacherId = "teacher-offline-1",
                email = "teacher@madar.test",
                accountStatus = "active",
                verifiedAtMs = 1_700_000_000_000L
            )
        }
        val boundTeachers = mutableListOf<String>()
        val vm = AuthViewModel(
            teacherRepository = FakeTeacherRepository { throw IOException("Unable to resolve host") },
            authGateway = FakeAuthGateway(sessionExists = false, userId = null),
            onActiveTeacherBound = { boundTeachers += it },
            onSignOutSession = { store.clear(); Result.success(Unit) },
            checkSessionOnInit = false,
            offlineSessionStore = store
        )

        vm.checkSession()
        advanceUntilIdle()

        val state = vm.authState.value
        assertTrue("Expected LoggedIn state offline, got $state", state is AuthState.LoggedIn)
        assertEquals("teacher-offline-1", (state as AuthState.LoggedIn).userId)
        assertEquals("teacher@madar.test", state.email)
        assertEquals(listOf("teacher-offline-1"), boundTeachers)
        assertNotNull(store.loadRestorableSession())
    }

    @Test
    fun forceStopSimulation_freshViewModelReadsPersistedEncryptedSnapshot() = runTest {
        // Persist as if previous process completed an online login.
        LocalOfflineSessionStore.saveAuthenticatedSession(
            teacherId = "teacher-reboot-1",
            email = "reboot@madar.test",
            accountStatus = "active",
            verifiedAtMs = 1_700_000_123_000L
        )
        // Simulate RAM reset (Force Stop / device reboot).
        AccountSessionManager.setActiveTeacherId(null)

        val vmAfterRestart = AuthViewModel(
            teacherRepository = FakeTeacherRepository { throw IOException("Network is unreachable") },
            authGateway = FakeAuthGateway(sessionExists = false, userId = null),
            onActiveTeacherBound = { AccountSessionManager.setActiveTeacherId(it) },
            onSignOutSession = { AccountSessionManager.logout() },
            checkSessionOnInit = false,
            offlineSessionStore = LocalOfflineSessionStore
        )

        vmAfterRestart.checkSession()
        advanceUntilIdle()

        val state = vmAfterRestart.authState.value
        assertTrue("Expected LoggedIn after simulated Force Stop, got $state", state is AuthState.LoggedIn)
        assertEquals("teacher-reboot-1", (state as AuthState.LoggedIn).userId)
        assertEquals("teacher-reboot-1", AccountSessionManager.getActiveTeacherId())
        assertTrue(AccountSessionManager.isSessionActive("teacher-reboot-1"))
        assertFalse(AccountSessionManager.isSessionActive("other-teacher"))
    }

    @Test
    fun newUserWithNoLocalSnapshot_showsLoggedOut() = runTest {
        val store = FakeOfflineSessionStore()
        val vm = AuthViewModel(
            teacherRepository = FakeTeacherRepository { null },
            authGateway = FakeAuthGateway(sessionExists = false, userId = null),
            onActiveTeacherBound = {},
            onSignOutSession = { Result.success(Unit) },
            checkSessionOnInit = false,
            offlineSessionStore = store
        )

        vm.checkSession()
        advanceUntilIdle()

        assertEquals(AuthState.LoggedOut, vm.authState.value)
        assertNull(store.loadRestorableSession())
    }

    @Test
    fun serverRevocation401_clearsLocalSnapshotAndLogsOut() = runTest {
        val store = FakeOfflineSessionStore().apply {
            saveAuthenticatedSession(
                teacherId = "teacher-revoked",
                email = "revoked@madar.test",
                accountStatus = "active"
            )
        }
        val vm = AuthViewModel(
            teacherRepository = FakeTeacherRepository { throw RuntimeException("HTTP 401 Unauthorized: invalid JWT") },
            authGateway = FakeAuthGateway(sessionExists = true, userId = "teacher-revoked", email = "revoked@madar.test"),
            onActiveTeacherBound = {},
            onSignOutSession = { Result.success(Unit) },
            checkSessionOnInit = false,
            offlineSessionStore = store
        )

        vm.checkSession()
        advanceUntilIdle()

        assertEquals(AuthState.LoggedOut, vm.authState.value)
        assertNull(store.loadRestorableSession())
    }

    @Test
    fun restrictedAccount_staysRestrictedOfflineAndRejectsActiveSessionGate() = runTest {
        LocalOfflineSessionStore.saveAuthenticatedSession(
            teacherId = "teacher-suspended",
            email = "suspended@madar.test",
            accountStatus = "suspended"
        )
        AccountSessionManager.setActiveTeacherId(null)

        assertFalse(AccountSessionManager.isSessionActive("teacher-suspended"))

        val vm = AuthViewModel(
            teacherRepository = FakeTeacherRepository { throw IOException("timeout") },
            authGateway = FakeAuthGateway(sessionExists = false, userId = null),
            onActiveTeacherBound = {},
            onSignOutSession = { Result.success(Unit) },
            checkSessionOnInit = false,
            offlineSessionStore = LocalOfflineSessionStore
        )

        vm.checkSession()
        advanceUntilIdle()

        val state = vm.authState.value
        assertTrue(state is AuthState.AccountRestricted)
        assertEquals("suspended", (state as AuthState.AccountRestricted).status)
    }

    @Test
    fun signInOnline_persistsVerifiedLocalSessionSnapshot() = runTest {
        val store = FakeOfflineSessionStore()
        val vm = AuthViewModel(
            teacherRepository = FakeTeacherRepository {
                Teacher(
                    id = "teacher-online-9",
                    fullName = "أ. محمود",
                    accountStatus = "active"
                )
            },
            authGateway = FakeAuthGateway(
                sessionExists = true,
                userId = "teacher-online-9",
                email = "mahmoud@madar.test"
            ),
            onActiveTeacherBound = {},
            onSignOutSession = { Result.success(Unit) },
            checkSessionOnInit = false,
            offlineSessionStore = store
        )

        var loginOk: Boolean? = null
        vm.signIn("mahmoud@madar.test", "StrongPass123!") { loginOk = it }
        advanceUntilIdle()

        assertEquals(true, loginOk)
        val saved = store.loadRestorableSession()
        assertNotNull(saved)
        assertEquals("teacher-online-9", saved?.teacherId)
        assertEquals("mahmoud@madar.test", saved?.email)
        assertEquals("active", saved?.accountStatus)
    }

    @Test
    fun explicitTeardown_clearsLocalOfflineSnapshot() = runTest {
        LocalOfflineSessionStore.saveAuthenticatedSession(
            teacherId = "teacher-logout-1",
            email = "logout@madar.test",
            accountStatus = "active"
        )
        assertTrue(AccountSessionManager.isSessionActive("teacher-logout-1"))

        AccountSessionManager.onSessionTerminated()

        assertNull(LocalOfflineSessionStore.loadRestorableSession())
        assertNull(AccountSessionManager.getRestorableLocalSession())
        assertFalse(AccountSessionManager.isSessionActive("teacher-logout-1"))
    }

    private class FakeOfflineSessionStore : LocalOfflineSessionStoreContract {
        private var snapshot: LocalSessionSnapshot? = null

        override fun saveAuthenticatedSession(
            teacherId: String,
            email: String?,
            accountStatus: String,
            verifiedAtMs: Long
        ) {
            snapshot = LocalSessionSnapshot(
                teacherId = teacherId,
                email = email,
                accountStatus = accountStatus,
                lastVerifiedAtMs = verifiedAtMs,
                isExplicitlyLoggedOut = false
            )
        }

        override fun updateAccountStatus(
            teacherId: String,
            accountStatus: String,
            verifiedAtMs: Long
        ) {
            val base = snapshot?.takeIf { it.teacherId == teacherId } ?: LocalSessionSnapshot(teacherId = teacherId)
            snapshot = base.copy(accountStatus = accountStatus, lastVerifiedAtMs = verifiedAtMs)
        }

        override fun loadRestorableSession(): LocalSessionSnapshot? =
            snapshot?.takeIf { !it.isExplicitlyLoggedOut && it.teacherId.isNotBlank() }

        override fun clear() {
            snapshot = null
        }
    }

    private class FakeAuthGateway(
        private val sessionExists: Boolean,
        private val userId: String?,
        private val email: String? = null
    ) : AuthGateway {
        override suspend fun awaitInitialization(timeoutMs: Long) = Unit
        override fun currentSessionExists(): Boolean = sessionExists
        override fun currentUserId(): String? = userId
        override fun currentUserEmail(): String? = email
        override suspend fun signInWithEmail(email: String, password: String) = Unit
        override suspend fun signInWithPhone(phone: String, password: String) = Unit
        override suspend fun signUpWithEmail(
            email: String,
            password: String,
            metadata: SignUpMetadata,
            redirectUrl: String
        ) = Unit
        override suspend fun signOut() = Unit
        override suspend fun resetPasswordForEmail(email: String, redirectUrl: String) = Unit
    }

    private class FakeTeacherRepository(
        private val fetcher: suspend () -> Teacher?
    ) : TeacherRepository {
        override fun getCurrentTeacher(): Flow<Teacher?> = flowOf(null)
        override suspend fun fetchCurrentTeacher(): Teacher? = fetcher()
        override suspend fun updateTeacherProfile(
            fullName: String,
            phoneNumber: String?,
            subject: String?,
            centerName: String?,
            educationalStage: String?,
            avatarUrl: String?
        ): Result<Teacher> = Result.failure(UnsupportedOperationException())
        override suspend fun uploadAvatar(bytes: ByteArray, fileName: String, mimeType: String): Result<String> =
            Result.failure(UnsupportedOperationException())
        override suspend fun deleteAvatar(): Result<Unit> =
            Result.failure(UnsupportedOperationException())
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
