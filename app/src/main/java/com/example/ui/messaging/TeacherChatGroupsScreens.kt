package com.example.ui.messaging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.Group
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.TeacherChatGroupRealtimeObserver
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherChatGroupDto
import com.example.data.repository.TeacherChatGroupMessageDto
import com.example.data.repository.TeacherChatGroupsRepository
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherChatGroupsScreen(
    onOpenGroup: (String) -> Unit,
    onBack: () -> Unit,
) {
    val repository = remember { TeacherChatGroupsRepository() }
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<TeacherChatGroupDto>>(emptyList()) }
    var students by remember { mutableStateOf<List<Student>>(emptyList()) }
    var academicGroups by remember { mutableStateOf<List<Group>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isCreating by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            isLoading = true
            error = null
            runCatching {
                val uid = SupabaseClientProvider.client.auth.currentUserOrNull()?.id
                    ?: throw IllegalStateException("يجب تسجيل الدخول أولاً.")
                val loadedGroups = repository.getGroups()
                val loadedStudents = RepositoryProvider.studentRepository.getStudents().first()
                val loadedAcademicGroups = RepositoryProvider.groupRepository.observeGroups(uid).first()
                Triple(loadedGroups, loadedStudents, loadedAcademicGroups)
            }.onSuccess { result ->
                groups = result.first
                students = result.second.filter { it.deletedAt == null }
                academicGroups = result.third.filter { it.active }
            }.onFailure {
                error = it.message ?: "تعذر تحميل مجموعات المحادثة."
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("مجموعات مدار", fontWeight = FontWeight.Bold)
                        Text(
                            "محادثات مشتركة لطلابك",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = ::refresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                    }
                },
            )
        },
        floatingActionButton = {
            Button(
                onClick = { showCreateDialog = true },
                enabled = !isCreating && students.isNotEmpty(),
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("إنشاء مجموعة")
            }
        },
        modifier = Modifier.testTag("teacher_chat_groups_screen"),
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("مجموعة واحدة • محادثة واحدة", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            "الرسالة تُحفظ مرة واحدة وتصل لكل طالب مشترك في مجموعته.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
            }

            when {
                isLoading && groups.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                groups.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(76.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(36.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("ابدأ أول مجموعة تعليمية", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "سمّ المجموعة، اختر الطلاب، وحدد من يستطيع إرسال الرسائل. ستظهر المجموعة تلقائيًا في حسابات الطلاب المرتبطين.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { showCreateDialog = true }, enabled = students.isNotEmpty()) { Text("إنشاء أول مجموعة") }
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Text(
                            "مجموعاتك (" + groups.size + ")",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    items(groups, key = { it.groupId }) { group ->
                        TeacherChatGroupCard(group = group, onClick = { onOpenGroup(group.groupId) })
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateTeacherChatGroupDialog(
            students = students,
            academicGroups = academicGroups,
            isSaving = isCreating,
            onDismiss = { if (!isCreating) showCreateDialog = false },
            onCreate = { name, description, selectedIds, sourceGroupId, teacherOnly ->
                scope.launch {
                    isCreating = true
                    error = null
                    runCatching { repository.createGroup(name, description, selectedIds, sourceGroupId, teacherOnly) }
                        .onSuccess {
                            showCreateDialog = false
                            refresh()
                        }
                        .onFailure { error = it.message ?: "تعذر إنشاء المجموعة." }
                    isCreating = false
                }
            },
        )
    }
}

@Composable
private fun TeacherChatGroupCard(group: TeacherChatGroupDto, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(26.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(group.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    group.lastMessagePreview?.takeIf { it.isNotBlank() } ?: group.description ?: "ابدأ المحادثة بإرسال أول رسالة",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    group.memberCount.toString() + " طالب • " + if (group.postingPolicy == "TEACHER_ONLY") "إعلانات المدرس" else "محادثة مفتوحة",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CreateTeacherChatGroupDialog(
    students: List<Student>,
    academicGroups: List<Group>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String, List<String>, String?, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var selectedSourceGroup by remember { mutableStateOf<String?>(null) }
    var teacherOnly by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    val visibleStudents = students.filter { it.fullName.contains(search, ignoreCase = true) || it.studentCode.contains(search, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إنشاء مجموعة جديدة", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("اسم المجموعة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(500) }, label = { Text("وصف المجموعة (اختياري)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Text("اختيار الطلاب", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedSourceGroup == null,
                        onClick = { selectedSourceGroup = null; selected.clear() },
                        label = { Text("اختيار يدوي") },
                    )
                    academicGroups.take(3).forEach { group ->
                        FilterChip(
                            selected = selectedSourceGroup == group.id,
                            onClick = {
                                selectedSourceGroup = group.id
                                selected.clear()
                                students.filter { it.groupId == group.id }.forEach { selected.add(it.studentId) }
                            },
                            label = { Text(group.name, maxLines = 1) },
                        )
                    }
                }
                OutlinedTextField(search, { search = it }, label = { Text("بحث باسم الطالب أو الكود") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("تم اختيار " + selected.size + " طالب", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Column(Modifier.heightIn(max = 210.dp)) {
                    visibleStudents.forEach { student ->
                        val checked = student.studentId in selected
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (checked) selected.remove(student.studentId) else selected.add(student.studentId)
                            }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = checked,
                                onCheckedChange = { value ->
                                    if (value) { if (student.studentId !in selected) selected.add(student.studentId) }
                                    else selected.remove(student.studentId)
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(student.fullName, fontWeight = FontWeight.Medium)
                                Text("كود " + student.studentCode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Divider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("وضع الإعلانات فقط", fontWeight = FontWeight.SemiBold)
                        Text("عند تفعيله، المدرس فقط يستطيع إرسال الرسائل.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = teacherOnly, onCheckedChange = { teacherOnly = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, selected.toList(), selectedSourceGroup, teacherOnly) },
                enabled = !isSaving && name.trim().length >= 2 && selected.isNotEmpty(),
            ) {
                if (isSaving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("إنشاء المجموعة")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isSaving) { Text("إلغاء") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherChatGroupThreadScreen(
    groupId: String,
    onBack: () -> Unit,
) {
    val repository = remember { TeacherChatGroupsRepository() }
    val scope = rememberCoroutineScope()
    var messages by remember(groupId) { mutableStateOf<List<TeacherChatGroupMessageDto>>(emptyList()) }
    var draft by remember(groupId) { mutableStateOf("") }
    var isLoading by remember(groupId) { mutableStateOf(true) }
    var isSending by remember(groupId) { mutableStateOf(false) }
    var error by remember(groupId) { mutableStateOf<String?>(null) }
    var showGroupManagement by remember(groupId) { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            runCatching { repository.getMessages(groupId) }
                .onSuccess { messages = it; error = null }
                .onFailure { error = it.message ?: "تعذر تحميل رسائل المجموعة." }
            isLoading = false
        }
    }

    LaunchedEffect(groupId) {
        refresh()
        runCatching { repository.markRead(groupId) }
        val observer = TeacherChatGroupRealtimeObserver.observe(
            client = SupabaseClientProvider.client,
            scope = this,
            onChanged = { refresh() },
        )
        try {
            while (true) {
                delay(20_000)
                refresh()
            }
        } finally {
            observer.cancel()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Column { Text("محادثة المجموعة", fontWeight = FontWeight.Bold); Text("رسائل مشتركة لكل الأعضاء", style = MaterialTheme.typography.labelSmall) } },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
                actions = {
                    IconButton(onClick = { showGroupManagement = true }) {
                        Icon(Icons.Default.Info, contentDescription = "معلومات وإدارة المجموعة")
                    }
                },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                Row(
                    Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(4000) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("اكتب رسالة للمجموعة...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                    )
                    IconButton(
                        onClick = {
                            if (!isSending && draft.isNotBlank()) {
                                val body = draft.trim()
                                isSending = true
                                scope.launch {
                                    runCatching { repository.sendMessage(groupId, body) }
                                        .onSuccess { draft = ""; refresh() }
                                        .onFailure { error = it.message ?: "تعذر إرسال الرسالة." }
                                    isSending = false
                                }
                            }
                        },
                        enabled = !isSending && draft.isNotBlank(),
                    ) {
                        if (isSending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        modifier = Modifier.testTag("teacher_chat_group_thread"),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
            if (isLoading && messages.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (messages.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("لا توجد رسائل حتى الآن. ابدأ الحديث مع طلاب المجموعة.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    reverseLayout = false,
                ) {
                    items(messages, key = { it.messageId }) { message ->
                        val mine = message.senderRole == "TEACHER"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                            Column(
                                Modifier.fillMaxWidth(0.86f),
                                horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                            ) {
                                if (!mine) Text(message.senderName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Surface(
                                    color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        Text(message.body, color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            message.createdAt.replace("T", " ").take(16),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.align(Alignment.End),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGroupManagement) {
        TeacherChatGroupManagementSheet(
            groupId = groupId,
            repository = repository,
            onDismiss = { showGroupManagement = false },
        )
    }
}
