package com.zbaiquan.memoremind.nativeapp.feature.timeline

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.zbaiquan.memoremind.nativeapp.core.util.ServerTime
import com.zbaiquan.memoremind.nativeapp.core.util.TimeDisplay
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineCategory
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineRecord
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import java.time.LocalDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private class TimelineDetailViewModel(
    private val container: AppContainer,
    private val id: Long,
) : ViewModel() {

    data class UiState(
        val record: TimelineRecord? = null,
        val loading: Boolean = true,
        val error: String? = null,
        val deleted: Boolean = false,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            try {
                val record = container.timelineRepository.detail(id)
                _state.update { it.copy(record = record, loading = false, error = null) }
            } catch (e: ApiException) {
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun update(fields: Map<String, String>) {
        viewModelScope.launch {
            try {
                container.timelineRepository.update(id, fields)
                _state.update { it.copy(message = "已更新") }
                load()
            } catch (e: ApiException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            try {
                container.timelineRepository.delete(id)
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

/** 时间线详情：展示 + 编辑 + 删除 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineDetailScreen(nav: NavHostController, container: AppContainer, id: Long) {
    val vm: TimelineDetailViewModel = viewModel { TimelineDetailViewModel(container, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
                title = { Text("时间线详情") },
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
            state.error != null && state.record == null -> {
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
            state.record != null -> {
                val record = state.record!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    Text(record.eventDescription, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(16.dp))
                    DetailItem("时间", TimeDisplay.full(record.eventTime))
                    DetailItem("分类", TimelineCategory.label(record.category))
                    if (!record.keyMetrics.isNullOrBlank()) {
                        DetailItem("关键指标", record.keyMetrics)
                    }
                    if (!record.originalText.isNullOrBlank()) {
                        var expanded by remember { mutableStateOf(false) }
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "收起原文" else "展开原文")
                        }
                        if (expanded) {
                            Text(
                                record.originalText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (record.createdAt != null) {
                        DetailItem("创建时间", TimeDisplay.full(record.createdAt))
                    }

                    Spacer(Modifier.height(24.dp))

                    Button(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("编辑") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("删除") }
                }
            }
        }
    }

    if (showEditDialog && state.record != null) {
        EditTimelineDialog(
            record = state.record!!,
            onDismiss = { showEditDialog = false },
            onConfirm = { fields ->
                showEditDialog = false
                vm.update(fields)
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除") },
            text = { Text("确定要删除这条时间线记录吗？此操作不可恢复。") },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditTimelineDialog(
    record: TimelineRecord,
    onDismiss: () -> Unit,
    onConfirm: (Map<String, String>) -> Unit,
) {
    val context = LocalContext.current
    var description by remember { mutableStateOf(record.eventDescription) }
    var eventTime by remember { mutableStateOf(record.eventTime) }
    var metrics by remember { mutableStateOf(record.keyMetrics ?: "") }
    var category by remember { mutableStateOf(record.category) }
    var categoryExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑时间线") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("事件描述") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    pickDateTime(context, eventTime) { eventTime = it }
                }) {
                    Text("时间: ${TimeDisplay.full(eventTime)}")
                }
                Spacer(Modifier.height(8.dp))
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it },
                ) {
                    OutlinedTextField(
                        value = TimelineCategory.label(category),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("分类") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded)
                        },
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false },
                    ) {
                        TimelineCategory.labels.forEach { (key, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    category = key
                                    categoryExpanded = false
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = metrics,
                    onValueChange = { metrics = it },
                    label = { Text("关键指标") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    mapOf(
                        "event_description" to description.trim(),
                        "event_time" to ServerTime.format(eventTime),
                        "key_metrics" to metrics.trim(),
                        "category" to category,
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
