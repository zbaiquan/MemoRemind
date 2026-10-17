package com.zbaiquan.memoremind.nativeapp.feature.input

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.zbaiquan.memoremind.nativeapp.core.util.TimeDisplay
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderDraft
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineCategory
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineDraft
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import java.time.LocalDateTime
import kotlinx.coroutines.launch

@Composable
private fun inputViewModel(nav: NavHostController, container: AppContainer): InputViewModel {
    val parentEntry = remember(nav.currentBackStackEntry) { nav.getBackStackEntry("input_flow") }
    return viewModel(parentEntry) { InputViewModel(container.app, container) }
}

/** 草稿确认页：编辑草稿 + 批量创建 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputConfirmScreen(nav: NavHostController, container: AppContainer) {
    val vm = inputViewModel(nav, container)
    val mode by vm.mode.collectAsStateWithLifecycle()
    val rawText by vm.rawText.collectAsStateWithLifecycle()
    val reminderDrafts by vm.reminderDrafts.collectAsStateWithLifecycle()
    val timelineDrafts by vm.timelineDrafts.collectAsStateWithLifecycle()
    val submitting by vm.submitting.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showOriginalText by remember { mutableStateOf(false) }
    var attemptedSubmit by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    val allValid = if (mode == InputViewModel.Mode.REMINDER) {
        reminderDrafts.all { it.isValid }
    } else {
        timelineDrafts.all { it.isValid }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("确认创建") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            if (rawText.isNotBlank()) {
                TextButton(onClick = { showOriginalText = !showOriginalText }) {
                    Text(if (showOriginalText) "收起原文" else "展开原文")
                }
                if (showOriginalText) {
                    Text(
                        rawText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(modifier = Modifier.weight(1f)) {
                if (mode == InputViewModel.Mode.REMINDER) {
                    itemsIndexed(reminderDrafts) { index, draft ->
                        ReminderDraftCard(
                            draft = draft,
                            index = index,
                            showInvalid = attemptedSubmit,
                            onUpdate = { vm.updateReminderDraft(index, it) },
                            onRemove = { vm.removeReminderDraft(index) },
                        )
                    }
                } else {
                    itemsIndexed(timelineDrafts) { index, draft ->
                        TimelineDraftCard(
                            draft = draft,
                            index = index,
                            showInvalid = attemptedSubmit,
                            onUpdate = { vm.updateTimelineDraft(index, it) },
                            onRemove = { vm.removeTimelineDraft(index) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    if (mode == InputViewModel.Mode.REMINDER) {
                        vm.addDefaultReminderDraft()
                    } else {
                        vm.addDefaultTimelineDraft()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("添加一条") }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = {
                    if (!allValid) {
                        attemptedSubmit = true
                        scope.launch { snackbar.showSnackbar("请补全标红的必填项") }
                        return@Button
                    }
                    scope.launch {
                        val count = if (mode == InputViewModel.Mode.REMINDER) {
                            vm.submitReminders(rawText.ifBlank { null })
                        } else {
                            vm.submitTimeline(rawText.ifBlank { null })
                        }
                        if (count > 0) {
                            nav.popBackStack()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !submitting,
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("全部创建")
            }
        }
    }
}

@Composable
private fun ReminderDraftCard(
    draft: ReminderDraft,
    index: Int,
    showInvalid: Boolean,
    onUpdate: (ReminderDraft.() -> Unit) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "草稿 ${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "删除草稿",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.title,
                onValueChange = { onUpdate { title = it } },
                label = { Text("标题 *") },
                isError = draft.title.isBlank() && showInvalid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    pickDateTime(context, draft.mainRemindTime) { onUpdate { mainRemindTime = it } }
                }) {
                    Text(
                        draft.mainRemindTime?.let { "主提醒: ${TimeDisplay.full(it)}" }
                            ?: "选择主提醒时间 *",
                    )
                }
            }
            if (draft.mainRemindTime == null && showInvalid) {
                Text(
                    "请选择主提醒时间",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    pickDateTime(context, draft.preRemindTime) { onUpdate { preRemindTime = it } }
                }) {
                    Text(
                        draft.preRemindTime?.let { "预提醒: ${TimeDisplay.full(it)}" }
                            ?: "设置预提醒",
                    )
                }
                if (draft.preRemindTime != null) {
                    IconButton(onClick = { onUpdate { preRemindTime = null } }) {
                        Icon(Icons.Default.Clear, contentDescription = "清除预提醒")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.location ?: "",
                onValueChange = { onUpdate { location = it } },
                label = { Text("地点") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.materials ?: "",
                onValueChange = { onUpdate { materials = it } },
                label = { Text("材料") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.remark ?: "",
                onValueChange = { onUpdate { remark = it } },
                label = { Text("备注") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimelineDraftCard(
    draft: TimelineDraft,
    index: Int,
    showInvalid: Boolean,
    onUpdate: (TimelineDraft.() -> Unit) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    var categoryExpanded by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "草稿 ${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "删除草稿",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.eventDescription,
                onValueChange = { onUpdate { eventDescription = it } },
                label = { Text("事件描述 *") },
                isError = draft.eventDescription.isBlank() && showInvalid,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    pickDateTime(context, draft.eventTime) { onUpdate { eventTime = it } }
                }) {
                    Text(
                        draft.eventTime?.let { "时间: ${TimeDisplay.full(it)}" }
                            ?: "选择时间 *",
                    )
                }
            }
            if (draft.eventTime == null && showInvalid) {
                Text(
                    "请选择时间",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(8.dp))
            ExposedDropdownMenuBox(
                expanded = categoryExpanded,
                onExpandedChange = { categoryExpanded = it },
            ) {
                OutlinedTextField(
                    value = TimelineCategory.label(draft.category),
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
                                onUpdate { category = key }
                                categoryExpanded = false
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = draft.keyMetrics ?: "",
                onValueChange = { onUpdate { keyMetrics = it } },
                label = { Text("关键指标") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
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
