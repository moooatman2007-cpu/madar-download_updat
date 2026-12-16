package com.example.ui.students

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.OnlineLoadState
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicBoolean

data class StudentImportPreviewRow(
    val sourceRow: Int,
    val fullName: String,
    val gradeName: String,
    val parentPhone: String,
    val groupName: String?,
    val student: Student?,
    val error: String? = null,
    val duplicateReason: String? = null
) {
    val canImport: Boolean
        get() = student != null && error == null && duplicateReason == null
}

data class StudentImportPreview(
    val fileName: String,
    val rows: List<StudentImportPreviewRow>
) {
    val totalCount: Int get() = rows.size
    val validCount: Int get() = rows.count { it.canImport }
    val duplicateCount: Int get() = rows.count { it.duplicateReason != null }
    val errorCount: Int get() = rows.count { it.error != null }
}

data class StudentListUiState(
    val searchQuery: String = "",
    val selectedGradeId: String? = null,
    val grades: List<Grade> = emptyList(),
    val gradeMap: Map<String, String> = emptyMap(),
    val groups: List<Group> = emptyList(),
    val groupDays: List<GroupDay> = emptyList(),
    val studentCountsByGroup: Map<String, Int> = emptyMap(),
    val students: List<Student> = emptyList(),
    val allActiveStudents: List<Student> = emptyList(),
    val selectionGradeFilterId: String? = null,
    val selectionGroupFilterId: String? = null,
    val archivedStudents: List<Student> = emptyList(),
    val isArchiveMode: Boolean = false,
    val isImportDialogVisible: Boolean = false,
    val importPreview: StudentImportPreview? = null,
    val importErrorMessage: String? = null,
    val isBulkProcessing: Boolean = false,
    val bulkMessage: String? = null,
    val isBulkError: Boolean = false,
    val isLoading: Boolean = true,
    val totalCount: Int = 0,
    val loadState: OnlineLoadState<List<Student>> = OnlineLoadState.Loading,
    val isOfflineError: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class StudentListViewModel(
    savedStateHandle: SavedStateHandle? = null,
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val defaultDispatcher: kotlinx.coroutines.CoroutineDispatcher = com.example.util.AppDispatchers.default,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = com.example.util.AppDispatchers.io
) : ViewModel() {

    private val initialGradeId: String? = savedStateHandle?.get<String>("gradeId")

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedGradeId = MutableStateFlow(initialGradeId)
    val selectedGradeId: StateFlow<String?> = _selectedGradeId.asStateFlow()

    private val _uiState = MutableStateFlow(StudentListUiState(selectedGradeId = initialGradeId))
    val uiState: StateFlow<StudentListUiState> = _uiState.asStateFlow()

    @Volatile
    private var hasCompletedFetch = false

    @Volatile
    private var lastFetchSucceeded = false

    private val importReadInFlight = AtomicBoolean(false)
    private val confirmImportInFlight = AtomicBoolean(false)

    private companion object {
        const val IMPORT_TAG = "StudentImport"
        const val LOCAL_SNAPSHOT_TIMEOUT_MS = 12_000L
    }

    init {
        observeStreams()
        observeGroups()
        refresh()
    }

    fun retry() = refresh()

    fun refresh() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    loadState = OnlineLoadState.Loading,
                    isOfflineError = false,
                    errorMessage = null
                )
            }

            gradeRepository.refreshGrades()
            val result = studentRepository.refreshStudents()
            hasCompletedFetch = true

            if (result.isSuccess) {
                lastFetchSucceeded = true
                val confirmedList = result.getOrDefault(emptyList()).filter { it.deletedAt == null }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isOfflineError = false,
                        errorMessage = null,
                        loadState = OnlineLoadState.Success(confirmedList)
                    )
                }
            } else {
                lastFetchSucceeded = false
                val ex = result.exceptionOrNull()
                val offline = ex?.isOfflineOrNetworkError() ?: true
                val msg = ex?.toArabicErrorMessage() ?: "تعذر تحميل قائمة الطلاب من السيرفر."
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isOfflineError = offline,
                        errorMessage = msg,
                        loadState = if (offline) OnlineLoadState.Offline(msg) else OnlineLoadState.Error(msg)
                    )
                }
            }
        }
    }

    private fun observeGroups() {
        viewModelScope.launch {
            try {
                val teacher = teacherRepository.fetchCurrentTeacher()
                val teacherId = teacher?.id?.takeIf { it.isNotBlank() }
                    ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
                    ?: return@launch
                groupRepository.refreshGroups(teacherId)
                launch {
                    groupRepository.observeAllGroupDays(teacherId).collect { days ->
                        _uiState.update { it.copy(groupDays = days) }
                    }
                }
                groupRepository.observeGroups(teacherId).collect { groups ->
                    _uiState.update { it.copy(groups = groups) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w(IMPORT_TAG, "Failed to observe groups: ${t.javaClass.simpleName}", t)
            }
        }
    }

    private fun observeStreams() {
        viewModelScope.launch {
            combine(
                gradeRepository.getGrades(),
                studentRepository.getStudents()
            ) { gradesList, studentsList ->
                val activeStudents = studentsList.filter { it.deletedAt == null }
                val countsByGrade = activeStudents.groupBy { it.gradeId }.mapValues { it.value.size }
                val currentGradeMap = gradesList.associate { it.id to it.name }.toMutableMap()

                val missingGradeIds = activeStudents.map { it.gradeId }.toSet()
                    .filterNot { currentGradeMap.containsKey(it) }
                for (legacyGradeId in missingGradeIds) {
                    val legacyGrade = gradeRepository.getGradeById(legacyGradeId)
                    currentGradeMap[legacyGradeId] = legacyGrade?.let { "${it.name} — مرحلة سابقة" } ?: "مرحلة سابقة"
                }

                val sortedGrades = gradesList.map { grade ->
                    grade.copy(studentCount = countsByGrade[grade.id] ?: 0)
                }.sortedBy { it.displayOrder }
                val countsByGroup = activeStudents
                    .filter { !it.groupId.isNullOrBlank() }
                    .groupingBy { it.groupId!! }
                    .eachCount()

                Triple(sortedGrades, currentGradeMap, countsByGroup to activeStudents)
            }.collect { (updatedGrades, fullGradeMap, countsAndActive) ->
                val (countsByGroup, activeStudents) = countsAndActive
                _uiState.update {
                    it.copy(
                        grades = updatedGrades,
                        gradeMap = fullGradeMap,
                        studentCountsByGroup = countsByGroup,
                        allActiveStudents = activeStudents
                    )
                }
            }
        }

        val debouncedSearchQuery = _searchQuery.debounce { query ->
            if (query.isEmpty()) 0L else 100L
        }

        viewModelScope.launch {
            combine(
                debouncedSearchQuery,
                _selectedGradeId,
                studentRepository.getStudents()
            ) { query, gradeId, allStudents ->
                filterStudents(allStudents, query, gradeId, archived = false)
            }
                .flowOn(defaultDispatcher)
                .collect { studentsList ->
                    _uiState.update { current ->
                        val nextLoadState = when {
                            !hasCompletedFetch -> current.loadState
                            lastFetchSucceeded -> OnlineLoadState.Success(studentsList)
                            else -> current.loadState
                        }
                        current.copy(
                            students = studentsList,
                            totalCount = studentsList.size,
                            isLoading = if (hasCompletedFetch) false else current.isLoading,
                            loadState = nextLoadState
                        )
                    }
                }
        }

        viewModelScope.launch {
            combine(
                debouncedSearchQuery,
                _selectedGradeId,
                studentRepository.getArchivedStudents()
            ) { query, gradeId, archived ->
                filterStudents(archived, query, gradeId, archived = true)
            }
                .flowOn(defaultDispatcher)
                .collect { archivedList ->
                    _uiState.update { it.copy(archivedStudents = archivedList) }
                }
        }
    }

    private fun filterStudents(
        source: List<Student>,
        query: String,
        gradeId: String?,
        archived: Boolean
    ): List<Student> {
        val q = normalizeText(query)
        return source.filter { student ->
            if (archived != (student.deletedAt != null)) return@filter false
            val matchesGrade = gradeId == null || student.gradeId == gradeId
            val queryDigits = normalizeDigits(query)
            val matchesPhone = queryDigits.isNotEmpty() &&
                (normalizeDigits(student.parentPhone).contains(queryDigits) ||
                    normalizeDigits(student.alternativePhone.orEmpty()).contains(queryDigits))
            val matchesQuery = q.isEmpty() ||
                normalizeText(student.fullName).contains(q) ||
                normalizeText(student.studentCode).contains(q) ||
                matchesPhone
            matchesGrade && matchesQuery
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onGradeSelected(gradeId: String?) {
        _selectedGradeId.value = gradeId
        _uiState.update { it.copy(selectedGradeId = gradeId) }
    }

    fun onSelectionGradeFilterChanged(gradeId: String?) {
        _uiState.update { current ->
            val nextGroupFilter = StudentBulkSelectionFilter.resolveGroupFilterAfterGradeChange(
                groups = current.groups,
                newGradeFilterId = gradeId,
                currentGroupFilterId = current.selectionGroupFilterId
            )
            current.copy(
                selectionGradeFilterId = gradeId,
                selectionGroupFilterId = nextGroupFilter
            )
        }
    }

    fun onSelectionGroupFilterChanged(groupFilterId: String?) {
        _uiState.update { current ->
            current.copy(selectionGroupFilterId = groupFilterId)
        }
    }

    fun clearSelectionFilters() {
        _uiState.update { current ->
            current.copy(
                selectionGradeFilterId = null,
                selectionGroupFilterId = null
            )
        }
    }

    fun filterStudentsForSelection(
        source: List<Student> = _uiState.value.allActiveStudents,
        query: String = _uiState.value.searchQuery,
        gradeFilterId: String? = _uiState.value.selectionGradeFilterId,
        groupFilterId: String? = _uiState.value.selectionGroupFilterId
    ): List<Student> {
        return StudentBulkSelectionFilter.filterStudents(
            allStudents = source,
            query = query,
            gradeFilterId = gradeFilterId,
            groupFilterId = groupFilterId,
            normalizeText = ::normalizeText,
            normalizeDigits = ::normalizeDigits
        )
    }

    fun setInitialGradeId(gradeId: String?) {
        if (gradeId != _selectedGradeId.value) {
            _selectedGradeId.value = gradeId
            _uiState.update { it.copy(selectedGradeId = gradeId) }
        }
    }

    fun setArchiveMode(enabled: Boolean) {
        _uiState.update { it.copy(isArchiveMode = enabled, bulkMessage = null, isBulkError = false) }
    }

    fun clearBulkMessage() {
        _uiState.update { it.copy(bulkMessage = null, isBulkError = false, importErrorMessage = null) }
    }

    fun reportImportError(message: String) {
        _uiState.update {
            it.copy(
                isBulkProcessing = false,
                bulkMessage = null,
                isBulkError = true,
                importErrorMessage = message
            )
        }
    }

    fun dismissImportError() {
        _uiState.update {
            it.copy(
                isImportDialogVisible = false,
                importErrorMessage = null,
                bulkMessage = null,
                isBulkError = false
            )
        }
    }

    fun dismissImportPreview() {
        _uiState.update {
            it.copy(
                isImportDialogVisible = false,
                importPreview = null,
                importErrorMessage = null,
                bulkMessage = null,
                isBulkError = false
            )
        }
    }

    fun importFromUri(context: Context, uri: Uri) {
        if (_uiState.value.isBulkProcessing) {
            val message = "هناك عملية أخرى قيد التنفيذ. انتظر انتهاءها ثم اختر الملف مرة أخرى."
            _uiState.update {
                it.copy(
                    isImportDialogVisible = true,
                    isBulkError = true,
                    importErrorMessage = message,
                    bulkMessage = message
                )
            }
            return
        }
        if (!importReadInFlight.compareAndSet(false, true)) {
            val message = "جارٍ قراءة ملف آخر بالفعل. انتظر حتى تظهر معاينته."
            _uiState.update {
                it.copy(
                    isImportDialogVisible = true,
                    isBulkError = true,
                    importErrorMessage = message,
                    bulkMessage = message
                )
            }
            return
        }

        // Show the import screen before accessing the selected content URI.
        // A slow file provider must not keep the teacher on the students list.
        _uiState.update {
            it.copy(
                isImportDialogVisible = true,
                isBulkProcessing = true,
                importPreview = null,
                bulkMessage = "جارٍ قراءة الملف المحدد وتجهيز المعاينة...",
                isBulkError = false,
                importErrorMessage = null
            )
        }

        val appContext = context.applicationContext
        Log.i(IMPORT_TAG, "Picker returned a URI (scheme=${uri.scheme}, authority=${uri.authority})")
        viewModelScope.launch {
            try {
                Log.i(IMPORT_TAG, "Import started on ${Thread.currentThread().name}")
                val preview = withTimeout(60_000L) {
                    val (bytes, name) = withContext(ioDispatcher) {
                        StudentImportFileReader.read(appContext, uri) { stage ->
                            _uiState.update { current ->
                                if (current.isImportDialogVisible && current.isBulkProcessing) {
                                    current.copy(bulkMessage = stage)
                                } else current
                            }
                        }
                    }
                    Log.i(IMPORT_TAG, "File read completed (bytes=${bytes.size}, extension=${name.substringAfterLast('.', "unknown")})")
                    _uiState.update { current ->
                        current.copy(bulkMessage = "تم تحميل الملف. جارٍ تحليل البيانات وتجهيز المعاينة...")
                    }
                    withContext(defaultDispatcher) {
                        buildImportPreview(bytes, name)
                    }
                }
                Log.i(IMPORT_TAG, "Preview ready (rows=${preview.totalCount}, valid=${preview.validCount})")
                _uiState.update {
                    it.copy(
                        isImportDialogVisible = true,
                        importPreview = preview,
                        importErrorMessage = null,
                        isBulkProcessing = false,
                        bulkMessage = null,
                        isBulkError = false
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(IMPORT_TAG, "Import timed out after 60 seconds", e)
                val message = "استغرق فتح الملف أكثر من دقيقة. أعد اختيار الملف من «التنزيلات» أو احفظه على الجهاز ثم حاول مرة أخرى."
                _uiState.update {
                    it.copy(
                        isImportDialogVisible = true,
                        isBulkProcessing = false,
                        isBulkError = true,
                        bulkMessage = message,
                        importErrorMessage = message
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isBulkProcessing = false) }
                throw e
            } catch (e: Throwable) {
                Log.e(IMPORT_TAG, "Import failed (${e.javaClass.simpleName})", e)
                val message = e.toArabicImportErrorMessage(
                    "تعذر فتح الملف. استخدم ملف Excel بصيغة XLSX أو CSV وحاول مرة أخرى."
                )
                _uiState.update {
                    it.copy(
                        isImportDialogVisible = true,
                        isBulkProcessing = false,
                        isBulkError = true,
                        bulkMessage = message,
                        importErrorMessage = message
                    )
                }
            } finally {
                importReadInFlight.set(false)
            }
        }
    }

    fun previewImport(bytes: ByteArray, fileName: String = "ملف الطلاب") {
        if (_uiState.value.isBulkProcessing || !importReadInFlight.compareAndSet(false, true)) {
            val message = "هناك عملية استيراد أخرى قيد التنفيذ. انتظر انتهاءها ثم أعد المحاولة."
            _uiState.update {
                it.copy(
                    isImportDialogVisible = true,
                    isBulkError = true,
                    bulkMessage = message,
                    importErrorMessage = message
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isImportDialogVisible = true,
                isBulkProcessing = true,
                importPreview = null,
                bulkMessage = "جارٍ تجهيز معاينة الطلاب...",
                isBulkError = false,
                importErrorMessage = null
            )
        }
        viewModelScope.launch(defaultDispatcher) {
            try {
                val preview = buildImportPreview(bytes, fileName)
                _uiState.update {
                    it.copy(
                        isImportDialogVisible = true,
                        importPreview = preview,
                        importErrorMessage = null,
                        isBulkProcessing = false,
                        bulkMessage = null,
                        isBulkError = false
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isBulkProcessing = false) }
                throw e
            } catch (e: Throwable) {
                val message = e.toArabicImportErrorMessage(
                    "تعذر قراءة الملف. تأكد أنه CSV أو Excel بصيغة XLSX."
                )
                _uiState.update {
                    it.copy(
                        isImportDialogVisible = true,
                        isBulkProcessing = false,
                        isBulkError = true,
                        bulkMessage = message,
                        importErrorMessage = message
                    )
                }
            } finally {
                importReadInFlight.set(false)
            }
        }
    }

    private suspend fun buildImportPreview(bytes: ByteArray, fileName: String): StudentImportPreview {
        // Build the preview from the local Offline-First snapshot only.
        // Never wait for Supabase profile/grade/group requests before showing the selected file.
        _uiState.update { it.copy(bulkMessage = "جارٍ تحميل الصفوف المحفوظة على الجهاز...") }
        Log.d(IMPORT_TAG, "Waiting for local grades snapshot")
        val grades = firstLocalImportSnapshot("الصفوف الدراسية", gradeRepository.getGrades())
        Log.d(IMPORT_TAG, "Local grades snapshot received (count=${grades.size})")
        val activeSelectedGrade = _selectedGradeId.value?.let { selectedId ->
            grades.firstOrNull { it.id == selectedId }
        }
        _uiState.update { it.copy(bulkMessage = "جارٍ تحليل صفوف ملف الطلاب...") }
        Log.d(IMPORT_TAG, "Parsing selected file (bytes=${bytes.size})")
        val rawRows = StudentImportParser.parse(
            bytes = bytes,
            defaultGradeName = activeSelectedGrade?.name
        )
        require(rawRows.isNotEmpty()) { "الملف لا يحتوي على بيانات طلاب صالحة للاستيراد." }
        Log.d(IMPORT_TAG, "Parser completed (rows=${rawRows.size})")
        // Groups are observed from the local Room/session cache by observeGroups().
        // Refreshing them here used to block the preview on network I/O.
        val groups = _uiState.value.groups.filter { it.active }
        _uiState.update { it.copy(bulkMessage = "جارٍ مقارنة الطلاب الحاليين لمنع التكرار...") }
        Log.d(IMPORT_TAG, "Waiting for local active students snapshot")
        val activeStudents = firstLocalImportSnapshot("قائمة الطلاب الحالية", studentRepository.getStudents())
        Log.d(IMPORT_TAG, "Active students snapshot received (count=${activeStudents.size})")
        val archivedStudents = firstLocalImportSnapshot("أرشيف الطلاب", studentRepository.getArchivedStudents())
        Log.d(IMPORT_TAG, "Archived students snapshot received (count=${archivedStudents.size})")

        val previewRows = mutableListOf<StudentImportPreviewRow>()
        val seenKeys = mutableSetOf<String>()

        rawRows.forEach { raw ->
            val grade = findMatchingGrade(grades, raw.gradeName)
            val matchingGroups = raw.groupName?.let { requested ->
                groups.filter { it.active && normalizeText(it.name) == normalizeText(requested) }
            }.orEmpty()
            val group = matchingGroups.firstOrNull { it.gradeId == grade?.id }

            var error: String? = null
            if (raw.fullName.isBlank()) {
                error = "اسم الطالب فارغ."
            } else if (raw.gradeName.isBlank()) {
                error = "الصف الدراسي غير محدد."
            } else if (grade == null) {
                error = "الصف «${raw.gradeName}» غير موجود في حسابك."
            } else if (raw.groupName != null && matchingGroups.isEmpty()) {
                error = "المجموعة «${raw.groupName}» غير موجودة أو غير نشطة."
            } else if (raw.groupName != null && group == null) {
                error = "المجموعة «${raw.groupName}» موجودة، لكنها لا تتبع الصف «${raw.gradeName}»."
            }

            val normalizedName = normalizeText(raw.fullName)
            val nameGradeKey = "${normalizedName}|${grade?.id.orEmpty()}"
            val activeDuplicate = if (grade == null || normalizedName.isBlank()) null else
                activeStudents.firstOrNull {
                    normalizeText(it.fullName) == normalizedName && it.gradeId == grade.id
                }
            val archivedDuplicate = if (grade == null || normalizedName.isBlank()) null else
                archivedStudents.firstOrNull {
                    normalizeText(it.fullName) == normalizedName && it.gradeId == grade.id
                }
            val duplicateWithinFile = error == null && nameGradeKey in seenKeys
            if (
                error == null &&
                normalizedName.isNotBlank() &&
                grade != null &&
                activeDuplicate == null &&
                archivedDuplicate == null
            ) {
                seenKeys.add(nameGradeKey)
            }

            val duplicateReason = when {
                error != null -> null
                activeDuplicate != null -> "الطالب موجود بالفعل في القائمة النشطة."
                archivedDuplicate != null -> "الطالب موجود في الأرشيف؛ استرجعه بدل إنشاء نسخة جديدة."
                duplicateWithinFile -> "هذا الاسم والصف مكرران داخل الملف."
                else -> null
            }

            val student = if (error == null && grade != null) {
                Student(
                    fullName = raw.fullName.trim(),
                    gradeId = grade.id,
                    parentPhone = raw.parentPhone.trim(),
                    hasWhatsApp = raw.hasWhatsApp && raw.parentPhone.isNotBlank(),
                    alternativePhone = raw.alternativePhone,
                    groupId = group?.id
                )
            } else null

            previewRows.add(
                StudentImportPreviewRow(
                    sourceRow = raw.sourceRow,
                    fullName = raw.fullName,
                    gradeName = raw.gradeName,
                    parentPhone = raw.parentPhone,
                    groupName = raw.groupName,
                    student = student,
                    error = error,
                    duplicateReason = duplicateReason
                )
            )
        }

        return StudentImportPreview(fileName, previewRows)
    }

    private suspend fun <T> firstLocalImportSnapshot(stage: String, source: Flow<T>): T {
        return withTimeoutOrNull(LOCAL_SNAPSHOT_TIMEOUT_MS) {
            source.first()
        } ?: throw IllegalStateException(
            "تأخر تحميل $stage من قاعدة البيانات المحلية. تأكد أن البيانات المحلية تعمل ثم أعد المحاولة."
        )
    }

    fun confirmImport() {
        if (_uiState.value.isBulkProcessing || !confirmImportInFlight.compareAndSet(false, true)) return
        val preview = _uiState.value.importPreview
        if (preview == null) {
            confirmImportInFlight.set(false)
            return
        }
        val candidates = preview.rows.filter { it.canImport }.mapNotNull { it.student }
        if (candidates.isEmpty()) {
            confirmImportInFlight.set(false)
            _uiState.update { it.copy(bulkMessage = "لا توجد صفوف صالحة جديدة للاستيراد.", isBulkError = true) }
            return
        }
        viewModelScope.launch {
            try {
                _uiState.update {
                    it.copy(
                        isBulkProcessing = true,
                        bulkMessage = null,
                        isBulkError = false,
                        importErrorMessage = null
                    )
                }
                val result = studentRepository.addStudentsBulk(candidates)
                if (result.isSuccess) {
                    val count = result.getOrThrow()
                    _uiState.update { current ->
                        current.copy(
                            isImportDialogVisible = false,
                            isBulkProcessing = false,
                            importPreview = null,
                            importErrorMessage = null,
                            isBulkError = false,
                            bulkMessage = "تم حفظ $count طالب محليًا، وجارٍ مزامنتهم مع قاعدة البيانات عند توفر الإنترنت."
                        )
                    }
                    refresh()
                } else {
                    val errorMsg = result.exceptionOrNull()?.toArabicImportErrorMessage(
                        "تعذر حفظ الطلاب المستوردين."
                    ) ?: "تعذر حفظ الطلاب المستوردين."
                    _uiState.update { current ->
                        current.copy(
                            isBulkProcessing = false,
                            isBulkError = true,
                            bulkMessage = errorMsg
                        )
                    }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isBulkProcessing = false) }
                throw ce
            } catch (t: Throwable) {
                val errorMsg = t.toArabicImportErrorMessage("تعذر حفظ الطلاب المستوردين.")
                _uiState.update { current ->
                    current.copy(
                        isBulkProcessing = false,
                        isBulkError = true,
                        bulkMessage = errorMsg
                    )
                }
            } finally {
                confirmImportInFlight.set(false)
            }
        }
    }

    private fun Throwable.toArabicImportErrorMessage(fallback: String): String {
        val raw = message?.trim().orEmpty()
        if (raw.isNotEmpty() && raw.any { it in '\u0600'..'\u06FF' }) {
            return raw
        }
        val mapped = toArabicErrorMessage()
        if (mapped.any { it in '\u0600'..'\u06FF' }) {
            return mapped
        }
        return fallback
    }

    fun bulkChangeGrade(studentIds: Set<String>, newGradeId: String) {
        if (studentIds.isEmpty()) return
        val grade = _uiState.value.grades.firstOrNull { it.id == newGradeId } ?: return
        viewModelScope.launch {
            runBulkAction {
                val current = studentRepository.getStudents().first()
                val selected = current.filter { it.studentId in studentIds }
                val groupsById = _uiState.value.groups.associateBy { it.id }
                val updated = selected.map { student ->
                    val existingGroup = student.groupId?.let(groupsById::get)
                    student.copy(
                        gradeId = grade.id,
                        groupId = existingGroup?.takeIf { it.gradeId == grade.id }?.id
                    )
                }
                studentRepository.updateStudentsBulk(updated).map { "تم نقل $it طالب إلى ${grade.name}. وتم فك ارتباط أي مجموعة لا تتبع الصف الجديد." }
            }
        }
    }

    fun bulkAssignGroup(studentIds: Set<String>, groupId: String?) {
        if (studentIds.isEmpty()) return
        viewModelScope.launch {
            runBulkAction {
                val current = studentRepository.getStudents().first()
                val selected = current.filter { it.studentId in studentIds }
                val group = groupId?.let { id -> _uiState.value.groups.firstOrNull { it.id == id && it.active } }
                if (groupId != null && group == null) {
                    Result.failure(IllegalArgumentException("المجموعة المحددة غير متاحة."))
                } else if (group != null && selected.any { it.gradeId != group.gradeId }) {
                    Result.failure(IllegalArgumentException("لا يمكن ضم طلاب من صفوف مختلفة إلى هذه المجموعة. اختر طلاب الصف ${_uiState.value.grades.firstOrNull { it.id == group.gradeId }?.name ?: ""} فقط."))
                } else {
                    val updated = selected.map { it.copy(groupId = groupId) }
                    studentRepository.updateStudentsBulk(updated).map { count ->
                        if (group == null) "تم فك ارتباط المجموعة عن $count طالب."
                        else "تم ضم $count طالب إلى مجموعة «${group.name}»."
                    }
                }
            }
        }
    }

    fun archiveSelectedStudents(studentIds: Set<String>) {
        if (studentIds.isEmpty()) return
        viewModelScope.launch {
            runBulkAction {
                studentRepository.archiveStudentsBulk(studentIds.toList()).map { "تمت أرشفة $it طالب. يمكنك استرجاعهم من الأرشيف في أي وقت." }
            }
        }
    }

    fun restoreArchivedStudents(studentIds: Set<String>) {
        if (studentIds.isEmpty()) return
        viewModelScope.launch {
            runBulkAction {
                studentRepository.restoreStudentsBulk(studentIds.toList()).map {
                    "تم استرجاع $it طالب من الأرشيف."
                }
            }
        }
    }

    private suspend fun runBulkAction(action: suspend () -> Result<String>) {
        _uiState.update { it.copy(isBulkProcessing = true, bulkMessage = null, isBulkError = false) }
        val result = runCatching { action().getOrThrow() }
        _uiState.update {
            it.copy(
                isBulkProcessing = false,
                isBulkError = result.isFailure,
                bulkMessage = result.fold(
                    onSuccess = { message -> message },
                    onFailure = { error -> error.toArabicErrorMessage() }
                )
            )
        }
    }

    private fun findMatchingGrade(grades: List<Grade>, rawGradeName: String): Grade? {
        val rawNorm = normalizeText(rawGradeName)
        if (rawNorm.isBlank()) return null

        grades.firstOrNull { normalizeText(it.name) == rawNorm }?.let { return it }

        val canonicalRaw = canonicalizeGradeKey(rawGradeName)
        return grades.firstOrNull { canonicalizeGradeKey(it.name) == canonicalRaw }
    }

    private fun canonicalizeGradeKey(gradeName: String): String {
        val stripped = gradeName.trim()
            .removePrefix("الصف ")
            .removePrefix("صف ")
            .trim()
        val norm = normalizeText(normalizeDigitsPreservingLetters(stripped))
            .replace("الابتداييه", "ابتدايي")
            .replace("الابتدايي", "ابتدايي")
            .replace("ابتداييه", "ابتدايي")
            .replace("الاعدادييه", "اعدادي")
            .replace("الاعداديه", "اعدادي")
            .replace("الاعدادي", "اعدادي")
            .replace("اعدادييه", "اعدادي")
            .replace("اعداديه", "اعدادي")
            .replace("الثانوييه", "ثانوي")
            .replace("الثانويه", "ثانوي")
            .replace("الثانوي", "ثانوي")
            .replace("ثانوييه", "ثانوي")
            .replace("ثانويه", "ثانوي")
        return norm
            .replace(Regex("^(?:الاول|اولي|اول|1)(?=ابتدايي|اعدادي|ثانوي)"), "الاول")
            .replace(Regex("^(?:الثاني|ثانيه|تانيه|ثاني|تاني|2)(?=ابتدايي|اعدادي|ثانوي)"), "الثاني")
            .replace(Regex("^(?:الثالث|ثالثه|تالته|ثالث|تالت|3)(?=ابتدايي|اعدادي|ثانوي)"), "الثالث")
            .replace(Regex("^(?:الرابع|رابعه|رابع|4)(?=ابتدايي)"), "الرابع")
            .replace(Regex("^(?:الخامس|خامسه|خامس|5)(?=ابتدايي)"), "الخامس")
            .replace(Regex("^(?:السادس|سادسه|سادس|6)(?=ابتدايي)"), "السادس")
    }

    private fun normalizeDigitsPreservingLetters(value: String): String = value.map { char ->
        when (char) {
            in '٠'..'٩' -> ('0'.code + (char - '٠')).toChar()
            in '۰'..'۹' -> ('0'.code + (char - '۰')).toChar()
            else -> char
        }
    }.joinToString("")

    private fun normalizeText(value: String): String {
        val normalized = Normalizer.normalize(value.trim().lowercase(), Normalizer.Form.NFD)
        return normalized
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace("أ", "ا")
            .replace("إ", "ا")
            .replace("آ", "ا")
            .replace("ى", "ي")
            .replace("ة", "ه")
            .filter { it.isLetterOrDigit() }
    }

    private fun normalizeDigits(value: String): String = value.map { char ->
        when (char) {
            in '٠'..'٩' -> ('0'.code + (char - '٠')).toChar()
            in '۰'..'۹' -> ('0'.code + (char - '۰')).toChar()
            else -> char
        }
    }.filter { it.isDigit() }.joinToString("")
}
