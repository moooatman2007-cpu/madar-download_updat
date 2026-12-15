package com.example.ui.diagnostics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionDiagnosticsScreen(
    onNavigateBack: () -> Unit,
    engine: ConnectionDiagnosticsEngine = remember { ConnectionDiagnosticsEngine() },
    modifier: Modifier = Modifier
) {
    var report by remember { mutableStateOf<ConnectionDiagnosticsReport?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val runCheck: () -> Unit = {
        if (!isRunning) {
            isRunning = true
            scope.launch {
                try {
                    report = engine.runDiagnostics()
                } finally {
                    isRunning = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        runCheck()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "تشخيص اتصال قاعدة البيانات",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("diagnostics_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }
                }
            )
        },
        modifier = modifier
            .fillMaxSize()
            .testTag("connection_diagnostics_screen")
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Button(
                    onClick = runCheck,
                    enabled = !isRunning,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("diagnostics_run_btn")
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isRunning) "جارٍ الفحص الآمن..." else "اختبار الاتصال الآن",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            report?.let { r ->
                item {
                    Text(
                        text = "آخر فحص: ${r.checkedAtFormatted} • جميع الفحوص للقراءة فقط",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // A. Configuration
                item {
                    val configStatus = if (r.config.isValid) DiagnosticCheckStatus.OK else DiagnosticCheckStatus.ERROR
                    DiagnosticSectionCard(
                        title = "أ. إعدادات التطبيق",
                        status = configStatus
                    ) {
                        DiagnosticRow("اكتمال BuildConfig", if (r.config.isValid) "مكتمل وصالح" else "ناقص أو غير صالح")
                        DiagnosticRow("المشروع المتوقع", r.config.expectedProjectRef)
                        DiagnosticRow("المشروع المستخدم", r.config.projectRef ?: "غير محدد")
                        DiagnosticRow("مطابقة الرابط", if (r.config.urlMatchesExpected) "مطابق" else "غير مطابق")
                        DiagnosticRow("حالة المفتاح العام", r.config.maskedKey)
                        DiagnosticRow("رابط Edge Functions", if (r.config.isEdgeUrlValid) "مضبوط (/functions/v1)" else "غير صالح")
                        r.config.errorsAr.forEach { err ->
                            Text(
                                text = "• $err",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // B. Network
                item {
                    val netStatus = when {
                        r.network.isInternetValidated -> DiagnosticCheckStatus.OK
                        r.network.isNetworkAvailable -> DiagnosticCheckStatus.WARNING
                        else -> DiagnosticCheckStatus.ERROR
                    }
                    DiagnosticSectionCard(
                        title = "ب. حالة الشبكة",
                        status = netStatus
                    ) {
                        DiagnosticRow("الشبكة متاحة", if (r.network.isNetworkAvailable) "نعم" else "لا")
                        DiagnosticRow("إنترنت مؤكد (VALIDATED)", if (r.network.isInternetValidated) "نعم" else "لا")
                        DiagnosticRow("وقت التحقق", r.checkedAtFormatted)
                    }
                }

                // C. Auth
                item {
                    DiagnosticSectionCard(
                        title = "ج. حالة Supabase Auth",
                        status = r.auth.authServiceStatus
                    ) {
                        DiagnosticRow("استجابة خدمة Auth", r.auth.authServiceMessageAr)
                        DiagnosticRow("جلسة محفوظة", if (r.auth.hasStoredSession) "نعم" else "لا")
                        DiagnosticRow("صلاحية الجلسة", if (r.auth.isSessionValid) "صالحة" else "غير صالحة أو غير موجودة")
                        r.auth.refreshIssueAr?.let {
                            DiagnosticRow("ملاحظة التجديد", it)
                        }
                        r.auth.httpStatus?.let {
                            DiagnosticRow("رمز HTTP", it.toString())
                        }
                    }
                }

                // D. Database
                item {
                    DiagnosticSectionCard(
                        title = "د. حالة قاعدة البيانات (PostgREST)",
                        status = r.database.status
                    ) {
                        DiagnosticRow("النتيجة", r.database.messageAr)
                        r.database.httpStatus?.let { DiagnosticRow("رمز HTTP", it.toString()) }
                        r.database.sqlState?.let { DiagnosticRow("SQLSTATE", it) }
                        r.database.rowCount?.let { DiagnosticRow("عدد الصفوف المقروءة", it.toString()) }
                    }
                }

                // E. Offline / Outbox
                item {
                    val offlineStatus = when {
                        r.offline.failedCount > 0 -> DiagnosticCheckStatus.ERROR
                        r.offline.pendingCount > 0 || r.offline.syncingCount > 0 -> DiagnosticCheckStatus.WARNING
                        else -> DiagnosticCheckStatus.OK
                    }
                    DiagnosticSectionCard(
                        title = "هـ. حالة Offline وOutbox (للحساب الحالي)",
                        status = offlineStatus
                    ) {
                        DiagnosticRow("PENDING (بانتظار المزامنة)", r.offline.pendingCount.toString())
                        DiagnosticRow("SYNCING (جارٍ المزامنة)", r.offline.syncingCount.toString())
                        DiagnosticRow("FAILED (متوقفة)", r.offline.failedCount.toString())
                        r.offline.lastErrorSafeAr?.let {
                            DiagnosticRow("آخر خطأ آمن", it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticSectionCard(
    title: String,
    status: DiagnosticCheckStatus,
    content: @Composable () -> Unit
) {
    val badgeColor = when (status) {
        DiagnosticCheckStatus.OK -> MaterialTheme.colorScheme.primary
        DiagnosticCheckStatus.WARNING -> MaterialTheme.colorScheme.tertiary
        DiagnosticCheckStatus.ERROR -> MaterialTheme.colorScheme.error
        DiagnosticCheckStatus.NOT_APPLICABLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val badgeIcon = when (status) {
        DiagnosticCheckStatus.OK -> Icons.Default.CheckCircle
        DiagnosticCheckStatus.WARNING -> Icons.Default.WarningAmber
        DiagnosticCheckStatus.ERROR -> Icons.Default.ErrorOutline
        DiagnosticCheckStatus.NOT_APPLICABLE -> Icons.Default.Info
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = badgeColor.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = status.labelAr,
                            tint = badgeColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = status.labelAr,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeColor
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}
