package com.zbaiquan.memoremind.nativeapp.feature.input

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.launch

@Composable
private fun inputViewModel(nav: NavHostController, container: AppContainer): InputViewModel {
    val parentEntry = remember(nav.currentBackStackEntry) { nav.getBackStackEntry("input_flow") }
    return viewModel(parentEntry) { InputViewModel(container) }
}

/** 录入 Tab：文本录入 + AI 解析 + 手动添加 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputScreen(nav: NavHostController, container: AppContainer) {
    val vm = inputViewModel(nav, container)
    val mode by vm.mode.collectAsStateWithLifecycle()
    val rawText by vm.rawText.collectAsStateWithLifecycle()
    val parsing by vm.parsing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("录入") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == InputViewModel.Mode.REMINDER,
                    onClick = { vm.setMode(InputViewModel.Mode.REMINDER) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text("智能提醒") }
                SegmentedButton(
                    selected = mode == InputViewModel.Mode.TIMELINE,
                    onClick = { vm.setMode(InputViewModel.Mode.TIMELINE) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text("时间线记录") }
            }

            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = rawText,
                onValueChange = { vm.setRawText(it) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                placeholder = {
                    Text(
                        if (mode == InputViewModel.Mode.REMINDER)
                            "例如：明天下午3点提醒我交报告，提前半小时再提醒一次"
                        else
                            "例如：今天早上跑了5公里，用时30分钟",
                    )
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    scope.launch { snackbar.showSnackbar("语音识别模块开发中") }
                }) {
                    Icon(Icons.Default.Mic, contentDescription = "语音输入")
                }
            }

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = {
                    scope.launch {
                        val drafts = if (mode == InputViewModel.Mode.REMINDER) {
                            vm.parseReminder(rawText)
                        } else {
                            vm.parseTimeline(rawText)
                        }
                        if (drafts.isNotEmpty()) {
                            nav.navigate("input/confirm")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = rawText.isNotBlank() && !parsing,
            ) {
                if (parsing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("AI 解析并创建")
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    if (mode == InputViewModel.Mode.REMINDER) {
                        vm.addDefaultReminderDraft()
                    } else {
                        vm.addDefaultTimelineDraft()
                    }
                    nav.navigate("input/confirm")
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("手动添加一条") }
        }
    }
}
