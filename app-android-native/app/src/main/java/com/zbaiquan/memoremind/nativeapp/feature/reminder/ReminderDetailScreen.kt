package com.zbaiquan.memoremind.nativeapp.feature.reminder

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.zbaiquan.memoremind.nativeapp.core.util.ServerTime
import com.zbaiquan.memoremind.nativeapp.core.util.TimeDisplay
import com.zbaiquan.memoremind.nativeapp.data.model.PushLog
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderTask
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import java.time.LocalDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private class ReminderDetailViewModel(
    private val container: AppContainer,
    private val id: Long,
) : ViewModel() {

    data class UiState(
        val task: ReminderTask? = null,
        val logs: List<PushLog> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val deleted: Boolean = false,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    init {
        load()
        loadLogs()
    }

    fun load() {
        viewModelScope.launch {
            try {
                val task = container.reminderRepository.detail(id)
                _state.update { it.copy(task = task, loading = false, error = null) }
            } catch (e: ApiException) {
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun loadLogs() {
        viewModelScope.launch {
            try {
                val logs = container.reminderRepository.logs(id)
                _state.update { it.copy(logs = logs) }
            } catch (_: ApiException) {
            }
        }
    }

    fun update(fields: Map<String, String>) {
        viewModelScope.launch {
            try {
                container.reminderRepository.update(id, fields)
                _state.update { it.copy(message = "已更新") }
                load()
            } catch (e: ApiException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    fun cancel() {
        viewModelScope.launch {
            try {
                container.reminderRepository.cancel(id)
                _state.update { it.copy(message = "已取消") }
                load()
            } catch (e: ApiException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            try {
                container.reminderRepository.delete(id)
                _state.update { it.copy(deleted = true, message = "已删除") }
            } catch (e: ApiException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}

/** 提醒详情：展示 + 编辑 + 取消/删除 + 推送日志 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDetailScreen(nav: NavHostController, container: AppContainer, id: Long) {
    val vm: ReminderDetailViewModel = viewModel { ReminderDetailViewModel(container, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var showEditDialog by remember { mutableStateOf(false) }
    var showCancelConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) nav.popBackStack()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("提醒详情") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
            }
            state.error != null && state.task == null -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.error ?: "加载失败", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { vm.load() }) { Text("重试") }
                }
            }
            state.task != null -> {
                val task = state.task!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    Text(task.title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(16.dp))
                    DetailItem("主提醒时间", TimeDisplay.full(task.mainRemindTime))
                    if (task.preRemindTime != null) {
                        DetailItem("预提醒时间", TimeDisplay.full(task.preRemindTime))
                    }
                    if (!task.location.isNullOrBlank()) DetailItem("地点", task.location)
                    if (!task.materials.isNullOrBlank()) DetailItem("材料", task.materials)
                    if (!task.remark.isNullOrBlank()) DetailItem("备注", task.remark)
                    DetailItem("状态", statusLabel(task.status))
                    if (!task.originalText.isNullOrBlank()) {
                        var expanded by remember { mutableStateOf(false) }
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起原文" else "展开原文")
                        }
                        if (expanded) {
                            Text(
                                task.originalText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (task.createdAt != null) {
                        DetailItem("创建时间", TimeDisplay.full(task.createdAt))
                    }

                    Spacer(Modifier.height(24.dp))

                    if (task.isPending) {
                        Button(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("编辑") }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showCancelConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("取消提醒") }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("删除") }

                    Spacer(Modifier.height(24.dp))

                    TextButton(onClick = { showLogs = !showLogs }) {
                        Text(if (showLogs) "收起推送日志" else "查看推送日志")
                    }
                    if (showLogs) {
                        if (state.logs.isEmpty()) {
                            Text(
                                "暂无推送日志",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.logs.forEach { log ->
                            PushLogItem(log)
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog && state.task != null) {
        EditReminderDialog(
            task = state.task!!,
            onDismiss = { showEditDialog = false },
            onConfirm = { fields ->
                showEditDialog = false
                vm.update(fields)
            },
        )
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text("取消提醒") },
            text = { Text("确定要取消这条提醒吗？") },
            confirmButton = {
                TextButton(onClick = {
                    showCancelConfirm = false
                    vm.cancel()
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除") },
            text = { Text("确定要删除这条提醒吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.delete()
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DetailItem(label: String, value: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PushLogItem(log: PushLog) {
    val typeLabel = if (log.remindType == "main") "主提醒" else "预提醒"
    val statusColor = when (log.status) {
        "success" -> Color(0xFF4CAF50)
        else -> MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(statusColor, shape = CircleShape))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("$typeLabel · ${TimeDisplay.full(log.pushTime)}")
            if (!log.errorMessage.isNullOrBlank()) {
                Text(
                    log.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (log.retryCount > 0) {
            Text(
                "重试${log.retryCount}次",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EditReminderDialog(
    task: ReminderTask,
    onDismiss: () -> Unit,
    onConfirm: (Map<String, String>) -> Unit,
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(task.title) }
    var mainTime by remember { mutableStateOf(task.mainRemindTime) }
    var preTime by remember { mutableStateOf(task.preRemindTime) }
    var location by remember { mutableStateOf(task.location ?: "") }
    var materials by remember { mutableStateOf(task.materials ?: "") }
    var remark by remember { mutableStateOf(task.remark ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑提醒") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    pickDateTime(context, mainTime) { mainTime = it }
                }) {
                    Text("主提醒: ${TimeDisplay.full(mainTime)}")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        pickDateTime(context, preTime) { preTime = it }
                    }) {
                        Text(preTime?.let { "预提醒: ${TimeDisplay.full(it)}" } ?: "设置预提醒")
                    }
                    if (preTime != null) {
                        IconButton(onClick = { preTime = null }) {
                            Icon(Icons.Default.Clear, contentDescription = "清除预提醒")
                        }
                    }
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("地点") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = materials,
                    onValueChange = { materials = it },
                    label = { Text("材料") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = remark,
                    onValueChange = { remark = it },
                    label = { Text("备注") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    mapOf(
                        "title" to title.trim(),
                        "main_remind_time" to ServerTime.format(mainTime),
                        "pre_remind_time" to (preTime?.let { ServerTime.format(it) } ?: ""),
                        "location" to location.trim(),
                        "materials" to materials.trim(),
                        "remark" to remark.trim(),
                    ),
                )
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun pickDateTime(
    context: Context,
    initial: LocalDateTime?,
    onPicked: (LocalDateTime) -> Unit,
) {
    val now = initial ?: LocalDateTime.now()
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    onPicked(LocalDateTime.of(year, month + 1, day, hour, minute))
                },
                now.hour,
                now.minute,
                true,
            ).show()
        },
        now.year,
        now.monthValue - 1,
        now.dayOfMonth,
    ).show()
}
