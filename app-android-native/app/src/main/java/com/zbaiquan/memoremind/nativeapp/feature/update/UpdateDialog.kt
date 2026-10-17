package com.zbaiquan.memoremind.nativeapp.feature.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.detectTapGestures
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 更新弹窗：支持强制/非强制、标题连点 7 次逃生口、下载进度 */
@Composable
fun UpdateDialog(
    info: UpdateManager.UpdateInfo,
    container: AppContainer,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var titleTapCount by remember { mutableIntStateOf(0) }
    var showNoRemindConfirm by remember { mutableStateOf(false) }

    val isDownloading by UpdateInstaller.isDownloading.collectAsState()
    val downloadProgress by UpdateInstaller.downloadProgress.collectAsState()

    // 重置连点计数（弹窗切换时）
    LaunchedEffect(info) {
        titleTapCount = 0
    }

    if (showNoRemindConfirm) {
        AlertDialog(
            onDismissRequest = { showNoRemindConfirm = false },
            title = { Text("不再提醒") },
            text = { Text("确定不再提醒新版本更新吗？") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.appPrefs.setUpdateNoRemind(true)
                        showNoRemindConfirm = false
                        onDismiss()
                    }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showNoRemindConfirm = false }) { Text("取消") }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!info.force && !isDownloading) onDismiss() },
        properties = if (info.force || isDownloading) {
            DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            )
        } else {
            DialogProperties()
        },
        title = {
            Text(
                text = if (info.force) "发现新版本（强制更新）" else info.title,
                modifier = if (info.force) {
                    Modifier.clickableNoRipple {
                        titleTapCount++
                        if (titleTapCount >= 7) {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                            scope.launch {
                                container.appPrefs.setUpdateForceBypassDate(today)
                                onDismiss()
                            }
                        }
                    }
                } else {
                    Modifier
                },
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "版本：${info.version}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                if (info.content.isNotBlank()) {
                    Text(
                        text = info.content,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (isDownloading) {
                    Spacer(Modifier.height(16.dp))
                    Text("正在下载...", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${(downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (!isDownloading) {
                TextButton(onClick = {
                    scope.launch {
                        UpdateInstaller.downloadAndInstall(
                            context,
                            info.downloadUrl,
                            "MemoRemind-native-${info.version}.apk",
                        )
                    }
                }) {
                    Text("立即更新")
                }
            }
        },
        dismissButton = {
            if (!info.force && !isDownloading) {
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            container.appPrefs.setUpdateSkipVersion(info.version)
                            onDismiss()
                        }
                    }) { Text("跳过此版本") }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { showNoRemindConfirm = true }) { Text("不再提醒") }
                }
            }
        },
    )
}

/** 无涟漪点击（用于标题连点计数，避免视觉反馈暴露入口） */
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { onClick() })
        }
    )
