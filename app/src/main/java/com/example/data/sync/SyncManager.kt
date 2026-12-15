package com.example.data.sync

import com.example.data.auth.AccountSessionManager
import com.example.data.local.dao.OutboxDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

interface SyncManager {
    val syncStatus: StateFlow<SyncStatus>
    fun retrySync()
}

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultSyncManager(
    private val networkMonitor: NetworkMonitor,
    private val outboxDao: OutboxDao?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val teacherIdFlow: Flow<String?> = AccountSessionManager.sessionEpochFlow.map {
        AccountSessionManager.getActiveTeacherId()
    }
) : SyncManager {

    private val pendingCountFlow: Flow<Int> = teacherIdFlow.flatMapLatest { teacherId ->
        if (outboxDao != null && !teacherId.isNullOrBlank()) {
            outboxDao.observePendingCount(teacherId)
                .onStart { emit(0) }
                .catch { emit(0) }
        } else {
            flowOf(0)
        }
    }

    private val failedCountFlow: Flow<Int> = teacherIdFlow.flatMapLatest { teacherId ->
        if (outboxDao != null && !teacherId.isNullOrBlank()) {
            outboxDao.observeFailedCount(teacherId)
                .onStart { emit(0) }
                .catch { emit(0) }
        } else {
            flowOf(0)
        }
    }

    override val syncStatus: StateFlow<SyncStatus> = combine(
        networkMonitor.isOnline,
        pendingCountFlow,
        failedCountFlow
    ) { isOnline, pendingCount, failedCount ->
        val state = when {
            !isOnline -> SyncState.OFFLINE
            failedCount > 0 -> SyncState.FAILED
            pendingCount > 0 -> SyncState.SYNCING
            else -> SyncState.SYNCED
        }

        val message = when (state) {
            SyncState.OFFLINE -> "غير متصل — البيانات محفوظة محليًا"
            SyncState.FAILED -> "توجد $failedCount عمليات تحتاج المراجعة"
            SyncState.SYNCING -> "جارٍ مزامنة $pendingCount عمليات"
            SyncState.SYNCED -> "تمت المزامنة"
            SyncState.IDLE -> ""
        }

        SyncStatus(
            state = state,
            isOnline = isOnline,
            pendingCount = pendingCount,
            failedCount = failedCount,
            message = message
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SyncStatus(
            state = SyncState.IDLE,
            isOnline = true,
            pendingCount = 0,
            failedCount = 0,
            message = ""
        )
    )

    override fun retrySync() {
        OutboxSyncScheduler.scheduleSync()
    }
}
