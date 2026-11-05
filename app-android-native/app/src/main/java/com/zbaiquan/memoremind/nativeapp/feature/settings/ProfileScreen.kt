package com.zbaiquan.memoremind.nativeapp.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.zbaiquan.memoremind.nativeapp.BuildConfig
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import com.zbaiquan.memoremind.nativeapp.feature.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "我的" Tab：用户卡片 + 设置列表 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(nav: NavController, container: AppContainer) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val user by container.currentUser.collectAsState()
    val themeMode by container.appPrefs.themeModeFlow.collectAsState(initial = "system")
    val speechEngine by container.appPrefs.speechEngineFlow.collectAsState(initial = "native")

    var showServerDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showSpeechDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("我的") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            // ---- 用户卡片 ----
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            text = user?.username ?: "未加载",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = user?.email ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- 设置列表 ----
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "个人配置",
                subtitle = "Webhook 推送与模型配置",
            ) { nav.navigate("settings/config") }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.Default.Cloud,
                title = "服务器地址",
                subtitle = "查看或修改后端地址",
            ) { showServerDialog = true }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.Default.Palette,
                title = "主题设置",
                subtitle = when (themeMode) {
                    "light" -> "浅色"
                    "dark" -> "深色"
                    else -> "跟随系统"
                },
            ) { showThemeDialog = true }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.Default.Mic,
                title = "语音识别引擎",
                subtitle = if (speechEngine == "native") "端侧离线（推荐）" else "系统识别",
            ) { showSpeechDialog = true }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.Default.SystemUpdate,
                title = "检查更新",
                subtitle = if (checkingUpdate) "正在检查..." else "当前版本 ${BuildConfig.VERSION_NAME}",
                enabled = !checkingUpdate,
            ) {
                checkingUpdate = true
                scope.launch {
                    val found = UpdateManager.checkManual(container)
                    checkingUpdate = false
                    if (!found) snackbar.showSnackbar("已是最新版本")
                }
            }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.Default.Info,
                title = "关于",
                subtitle = "版本信息与简介",
            ) { showAboutDialog = true }
            HorizontalDivider()
            SettingsItem(
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                title = "退出登录",
                titleColor = MaterialTheme.colorScheme.error,
            ) { showLogoutConfirm = true }
        }
    }

    // ---- 服务器地址 ----
    if (showServerDialog) {
        var url by remember { mutableStateOf<String?>(null) }
        // initial 必须为 null：若给空串，DataStore 真实值到达前会先把 url 置成 ""，
        // 之后的真实地址因 url 已非 null 而被忽略，导致输入框始终空白。
        val currentUrl by container.appPrefs.baseUrlFlow.collectAsState(initial = null)
        LaunchedEffect(currentUrl) {
            val saved = currentUrl ?: return@LaunchedEffect
            if (url == null) url = saved // 仅在用户尚未编辑时回填，不覆盖正在输入的内容
        }
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("服务器地址") },
            text = {
                OutlinedTextField(
                    value = url ?: "",
                    onValueChange = { url = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("服务器地址") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        container.appPrefs.setBaseUrl(url ?: "")
                        showServerDialog = false
                        snackbar.showSnackbar("已保存，立即生效")
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) { Text("取消") }
            },
        )
    }

    // ---- 主题设置 ----
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("主题设置") },
            text = {
                Column {
                    ThemeOption("跟随系统", "system", themeMode) {
                        scope.launch { container.appPrefs.setThemeMode("system") }
                        showThemeDialog = false
                    }
                    ThemeOption("浅色", "light", themeMode) {
                        scope.launch { container.appPrefs.setThemeMode("light") }
                        showThemeDialog = false
                    }
                    ThemeOption("深色", "dark", themeMode) {
                        scope.launch { container.appPrefs.setThemeMode("dark") }
                        showThemeDialog = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("关闭") }
            },
        )
    }

    // ---- 语音识别引擎 ----
    if (showSpeechDialog) {
        AlertDialog(
            onDismissRequest = { showSpeechDialog = false },
            title = { Text("语音识别引擎") },
            text = {
                Column {
                    ThemeOption("端侧离线（推荐）", "native", speechEngine) {
                        scope.launch { container.appPrefs.setSpeechEngine("native") }
                        showSpeechDialog = false
                    }
                    ThemeOption("系统识别", "system", speechEngine) {
                        scope.launch { container.appPrefs.setSpeechEngine("system") }
                        showSpeechDialog = false
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeechDialog = false }) { Text("关闭") }
            },
        )
    }

    // ---- 关于 ----
    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("MemoRemind 原生版") },
            text = {
                Column {
                    Text("版本：${BuildConfig.VERSION_NAME}")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "MemoRemind 是一款智能提醒应用，支持语音录入、时间线管理与 Webhook 推送。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("关闭") }
            },
        )
    }

    // ---- 退出登录确认 ----
    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("退出登录") },
            text = { Text("确定要退出登录吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = false
                    scope.launch {
                        try {
                            container.logout()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // 任何异常不得杀死进程；MainActivity 监听 loggedIn 自动回登录页
                        }
                    }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (titleColor == MaterialTheme.colorScheme.error) titleColor
                   else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = titleColor, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeOption(label: String, value: String, current: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = current == value, onClick = onSelect)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
