package com.example.ui.messaging

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherChatGroupDto
import com.example.data.repository.TeacherChatGroupMemberDto
import com.example.data.repository.TeacherChatGroupsRepository
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeacherChatGroupManagementSheet(
    groupId: String,
    repository: TeacherChatGroupsRepository,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var group by remember(groupId) { mutableStateOf<TeacherChatGroupDto?>(null) }
    var members by remember(groupId) { mutableStateOf<List<TeacherChatGroupMemberDto>>(emptyList()) }
    var students by remember(groupId) { mutableStateOf<List<Student>>(emptyList()) }
    var isLoading by remember(groupId) { mutableStateOf(true) }
    var isSavingSettings by remember(groupId) { mutableStateOf(false) }
    var isAddingMembers by remember(groupId) { mutableStateOf(false) }
    var isRemovingMember by remember(groupId) { mutableStateOf(false) }
    var search by remember(groupId) { mutableStateOf("") }
    var name by remember(groupId) { mutableStateOf("") }
    var description by remember(groupId) { mutableStateOf("") }
    var teacherOnly by remember(groupId) { mutableStateOf(false) }
    var membersCanAdd by remember(groupId) { mutableStateOf(false) }
    var error by remember(groupId) { mutableStateOf<String?>(null) }
    var info by remember(groupId) { mutableStateOf<String?>(null) }
    var showAddDialog by remember(groupId) { mutableStateOf(false) }
    var memberToRemove by remember(groupId) { mutableStateOf<TeacherChatGroupMemberDto?>(null) }

    fun reload() {
        scope.launch {
            isLoading = true
            error = null
            runCatching {
                val teacherId = SupabaseClientProvider.client.auth.currentUserOrNull()?.id
                    ?: throw IllegalStateException("انتهت الجلسة. سجّل الدخول مرة أخرى.")
                val loadedGroup = repository.getGroups().firstOrNull { it.groupId == groupId }
                    ?: throw NoSuchElementException("المجموعة غير موجودة أو تم أرشفتها.")
                val loadedMembers = repository.getMembers(groupId)
                val loadedSettings = repository.getSettings(groupId)
                val loadedStudents = RepositoryProvider.studentRepository.getStudents().first()
                    .filter { it.teacherId == teacherId && it.deletedAt == null }
                    .distinctBy { it.studentId }
                Triple(loadedGroup, loadedMembers, loadedStudents) to loadedSettings
            }.onSuccess { result ->
                group = result.first.first
                members = result.first.second
                students = result.first.third
                name = result.second.name
                description = result.second.description.orEmpty()
                teacherOnly = result.second.postingPolicy == "TEACHER_ONLY"
                membersCanAdd = result.second.membersCanAdd
            }.onFailure {
                error = it.message ?: "تعذر تحميل معلومات المجموعة."
            }
            isLoading = false
        }
    }

    LaunchedEffect(groupId) { reload() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("teacher_chat_group_management_sheet"),
    ) {
        when {
            isLoading && group == null -> Box(
                Modifier.fillMaxWidth().height(300.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            group == null -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(error ?: "تعذر فتح معلومات المجموعة.", color = MaterialTheme.colorScheme.error)
                Button(onClick = ::reload) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إعادة المحاولة")
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 760.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 18.dp, end = 18.dp, top = 8.dp, bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(58.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("معلومات المجموعة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                "${members.size} عضو • أنت مدير المجموعة",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = ::reload, enabled = !isLoading) {
                            Icon(Icons.Default.Refresh, contentDescription = "تحديث الأعضاء")
                        }
                    }
                }

                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it.take(80) },
                                label = { Text("اسم المجموعة") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it.take(500) },
                                label = { Text("وصف المجموعة") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            ManagementSwitch(
                                title = "السماح لكل الأعضاء بإرسال الرسائل",
                                subtitle = "عند الإيقاف، المدرس فقط يستطيع النشر.",
                                checked = !teacherOnly,
                                onCheckedChange = { teacherOnly = !it },
                            )
                            ManagementSwitch(
                                title = "السماح للأعضاء بإضافة طلاب",
                                subtitle = "عند التفعيل يستطيع العضو إضافة طلاب مرتبطين بمدرس المجموعة.",
                                checked = membersCanAdd,
                                onCheckedChange = { membersCanAdd = it },
                            )
                            Button(
                                onClick = {
                                    if (!isSavingSettings) {
                                        isSavingSettings = true
                                        error = null
                                        info = null
                                        scope.launch {
                                            runCatching {
                                                repository.updateSettings(
                                                    groupId = groupId,
                                                    name = name,
                                                    description = description,
                                                    teacherOnly = teacherOnly,
                                                    membersCanAdd = membersCanAdd,
                                                )
                                            }.onSuccess {
                                                info = "تم حفظ إعدادات المجموعة."
                                                reload()
                                            }.onFailure {
                                                error = it.message ?: "تعذر حفظ إعدادات المجموعة."
                                            }
                                            isSavingSettings = false
                                        }
                                    }
                                },
                                enabled = !isSavingSettings && name.trim().length >= 2,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                if (isSavingSettings) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("حفظ إعدادات المجموعة")
                            }
                        }
                    }
                }

                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("الأعضاء", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "اعرف كل طالب وحالة حسابه وصلاحياته داخل المجموعة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = { showAddDialog = true },
                            enabled = !isAddingMembers,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إضافة")
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("ابحث عن عضو بالاسم أو الكود") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (members.isEmpty()) {
                    item {
                        Text(
                            "لا يوجد أعضاء حاليًا. أضف الطلاب الذين تريد ضمهم للمحادثة.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                } else {
                    items(
                        items = members.filter {
                            it.studentName.contains(search, ignoreCase = true) ||
                                it.studentCode.contains(search, ignoreCase = true)
                        },
                        key = { it.studentId },
                    ) { member ->
                        TeacherChatGroupMemberRow(
                            member = member,
                            onRemove = { memberToRemove = member },
                            onSetRole = { role ->
                                scope.launch {
                                    runCatching {
                                        repository.setMemberRole(groupId, member.studentId, role)
                                    }.onSuccess {
                                        info = if (role == "ADMIN") "تم تعيين الطالب مشرفًا للمجموعة." else "تم إلغاء صلاحية المشرف."
                                        reload()
                                    }.onFailure {
                                        error = it.message ?: "تعذر تحديث صلاحية العضو."
                                    }
                                }
                            },
                        )
                    }
                }

                item {
                    Text(
                        "إدارة الأعضاء تتم من حساب المدرس، ولا يؤدي حذف الطالب من المحادثة إلى حذف سجله الدراسي أو بياناته.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (error != null) {
            Text(
                error!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        if (info != null) {
            Text(
                info!!,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
    }

    if (showAddDialog) {
        AddTeacherChatGroupMembersDialog(
            students = students.filterNot { candidate ->
                members.any { it.studentId == candidate.studentId }
            },
            isSaving = isAddingMembers,
            onDismiss = { if (!isAddingMembers) showAddDialog = false },
            onAdd = { selectedIds ->
                scope.launch {
                    isAddingMembers = true
                    error = null
                    info = null
                    runCatching { repository.addMembers(groupId, selectedIds) }
                        .onSuccess { added ->
                            info = if (added == 0) "الطلاب المختارون أعضاء بالفعل." else "تمت إضافة \$added طالب للمجموعة."
                            showAddDialog = false
                            reload()
                        }
                        .onFailure { error = it.message ?: "تعذرت إضافة الطلاب." }
                    isAddingMembers = false
                }
            },
        )
    }

    memberToRemove?.let { member ->
        AlertDialog(
            onDismissRequest = { if (!isRemovingMember) memberToRemove = null },
            title = { Text("حذف عضو من المجموعة؟", fontWeight = FontWeight.Bold) },
            text = {
                Text("سيتم إزالة ${member.studentName} من هذه المحادثة فقط. لن يتم حذف الطالب أو سجله الدراسي.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isRemovingMember) {
                            isRemovingMember = true
                            scope.launch {
                                runCatching { repository.removeMember(groupId, member.studentId) }
                                    .onSuccess {
                                        memberToRemove = null
                                        info = "تم حذف العضو من المجموعة."
                                        reload()
                                    }
                                    .onFailure { error = it.message ?: "تعذر حذف العضو." }
                                isRemovingMember = false
                            }
                        }
                    },
                    enabled = !isRemovingMember,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    if (isRemovingMember) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("حذف من المجموعة")
                }
            },
            dismissButton = {
                TextButton(onClick = { memberToRemove = null }, enabled = !isRemovingMember) { Text("إلغاء") }
            },
        )
    }
}

@Composable
private fun ManagementSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun TeacherChatGroupMemberRow(
    member: TeacherChatGroupMemberDto,
    onRemove: () -> Unit,
    onSetRole: (String) -> Unit,
) {
    var menuExpanded by remember(member.studentId) { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        member.studentName.trim().firstOrNull()?.toString().orEmpty(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(member.studentName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (member.memberRole == "ADMIN") {
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
                            Row(Modifier.padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("مشرف", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Text("كود الطالب: ${member.studentCode}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (member.hasFamilyAccount) "حساب مدار فاميلي مرتبط" else "لم يربط حساب مدار فاميلي بعد",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (member.hasFamilyAccount) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "إدارة العضو")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (member.memberRole == "ADMIN") "إزالة صلاحية المشرف" else "تعيينه مشرفًا") },
                        onClick = {
                            menuExpanded = false
                            onSetRole(if (member.memberRole == "ADMIN") "MEMBER" else "ADMIN")
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("حذف من المجموعة", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AddTeacherChatGroupMembersDialog(
    students: List<Student>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val selectedIds = remember { mutableStateListOf<String>() }
    val filtered = students.filter {
        it.fullName.contains(search, ignoreCase = true) ||
            it.studentCode.contains(search, ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("إضافة أعضاء", fontWeight = FontWeight.Bold)
                Text(
                    "اختر طالبًا أو عدة طلاب من سجلك الدراسي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("ابحث باسم الطالب أو الكود") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${selectedIds.size} طالب محدد", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            val visibleIds = filtered.map { it.studentId }
                            if (visibleIds.isNotEmpty() && visibleIds.all { it in selectedIds }) {
                                selectedIds.removeAll(visibleIds.toSet())
                            } else {
                                visibleIds.filterNot { it in selectedIds }.forEach(selectedIds::add)
                            }
                        },
                    ) { Text("تحديد الظاهر") }
                }
                if (students.isEmpty()) {
                    Text("لا يوجد طلاب متاحون للإضافة.")
                } else if (filtered.isEmpty()) {
                    Text("لا توجد نتائج مطابقة للبحث.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 330.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(filtered, key = { it.studentId }) { student ->
                            val checked = student.studentId in selectedIds
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (checked) selectedIds.remove(student.studentId)
                                    else selectedIds.add(student.studentId)
                                }.padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.Checkbox(
                                    checked = checked,
                                    onCheckedChange = { value ->
                                        if (value && !checked) selectedIds.add(student.studentId)
                                        else if (!value && checked) selectedIds.remove(student.studentId)
                                    },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(student.fullName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("كود ${student.studentCode}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(selectedIds.toList()) },
                enabled = !isSaving && selectedIds.isNotEmpty(),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("إضافة (${selectedIds.size})")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isSaving) { Text("إلغاء") } },
    )
}
