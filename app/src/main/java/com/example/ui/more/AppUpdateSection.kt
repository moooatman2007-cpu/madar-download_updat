package com.example.ui.more

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.update.AppUpdateCheckResult
import com.example.data.update.AppUpdateManifest
import com.example.data.update.AppUpdateRepository
import kotlinx.coroutines.launch
import java.io.File

private sealed interface AppUpdateUiState {
    data object Checking : AppUpdateUiState
    data object UpToDate : AppUpdateUiState
    data class Available(val manifest: AppUpdateManifest) : AppUpdateUiState
    data class Downloading(val manifest: AppUpdateManifest) : AppUpdateUiState
    data class Ready(val manifest: AppUpdateManifest, val apk: File) : AppUpdateUiState
    data object Failed : AppUpdateUiState
}

@Composable
fun AppUpdateSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AppUpdateUiState>(AppUpdateUiState.Checking) }

    suspend fun refreshUpdateState() {
        state = AppUpdateUiState.Checking
        state = try {
            when (val result = AppUpdateRepository.checkForUpdate()) {
                AppUpdateCheckResult.UpToDate -> AppUpdateUiState.UpToDate
                is AppUpdateCheckResult.UpdateAvailable -> AppUpdateUiState.Available(result.manifest)
            }
        } catch (_: Exception) {
            AppUpdateUiState.Failed
        }
    }

    suspend fun download(manifest: AppUpdateManifest) {
        state = AppUpdateUiState.Downloading(manifest)
        state = try {
            val apk = AppUpdateRepository.downloadUpdate(context, manifest)
            AppUpdateUiState.Ready(manifest, apk)
        } catch (_: Exception) {
            AppUpdateUiState.Failed
        }
    }

    LaunchedEffect(Unit) {
        refreshUpdateState()
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تحديث التطبيق",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "الإصدار المثبت: ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when (val current = state) {
                AppUpdateUiState.Checking -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("جارٍ التحقق من أحدث إصدار...")
                    }
                }

                AppUpdateUiState.UpToDate -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "تطبيقك محدّث إلى آخر إصدار.",
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                is AppUpdateUiState.Available -> {
                    Text(
                        text = "يتوفر إصدار جديد: ${current.manifest.versionName}",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    if (current.manifest.releaseNotes.isNotBlank()) {
                        Text(
                            current.manifest.releaseNotes,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Button(
                        onClick = { scope.launch { download(current.manifest) } },
                        modifier = Modifier.fillMaxWidth().testTag("app_update_download")
                    ) {
                        Icon(imageVector = Icons.Default.Download, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("تنزيل التحديث")
                    }
                }

                is AppUpdateUiState.Downloading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("جارٍ تنزيل الإصدار ${current.manifest.versionName} والتحقق من سلامته...")
                    }
                }

                is AppUpdateUiState.Ready -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("اكتمل التنزيل والتحقق من ملف التحديث.")
                    }
                    Button(
                        onClick = { launchMadarUpdateInstaller(context, current.apk) },
                        modifier = Modifier.fillMaxWidth().testTag("app_update_install")
                    ) {
                        Text("تثبيت التحديث")
                    }
                }

                AppUpdateUiState.Failed -> {
                    Text(
                        "تعذر التحقق من التحديث أو تنزيله. تأكد من اتصال الإنترنت ثم حاول مرة أخرى.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            if (state !is AppUpdateUiState.Checking && state !is AppUpdateUiState.Downloading) {
                OutlinedButton(
                    onClick = { scope.launch { refreshUpdateState() } },
                    modifier = Modifier.fillMaxWidth().testTag("app_update_check")
                ) {
                    Text("التحقق من وجود تحديث")
                }
            }
        }
    }
}

private fun launchMadarUpdateInstaller(context: Context, apk: File) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(settingsIntent) }
            .onFailure {
                Toast.makeText(
                    context,
                    "اسمح لمدار بتثبيت التطبيقات من هذا المصدر ثم حاول مرة أخرى.",
                    Toast.LENGTH_LONG
                ).show()
            }
        return
    }

    runCatching {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }.onFailure {
        Toast.makeText(context, "تعذر فتح مثبت تحديث مدار. حاول تنزيل التحديث مرة أخرى.", Toast.LENGTH_LONG).show()
    }
}
