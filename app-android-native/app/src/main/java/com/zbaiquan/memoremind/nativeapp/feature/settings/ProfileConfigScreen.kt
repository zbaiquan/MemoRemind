package com.zbaiquan.memoremind.nativeapp.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.zbaiquan.memoremind.nativeapp.data.model.UserServerConfig
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.launch

private val WebhookTypes = listOf(
    "dingtalk" to "钉钉",
    "feishu" to "飞书",
    "custom" to "自定义",
)

/** 个人配置：Webhook 推送 + LLM 模型设置 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileConfigScreen(nav: NavController, container: AppContainer) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    var webhookType by remember { mutableStateOf("dingtalk") }
    var webhookUrl by remember { mutableStateOf("") }
    var webhookSecret by remember { mutableStateOf("") }
    var webhookKeywords by remember { mutableStateOf("") }
    var llmApiUrl by remember { mutableStateOf("") }
    var llmApiKey by remember { mutableStateOf("") }
    var llmModel by remember { mutableStateOf("") }
    var hasWebhook by remember { mutableStateOf(false) }
    var hasLlm by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        loadError = null
        scope.launch {
            try {
                val config: UserServerConfig = container.configRepository.getMyConfig()
                webhookType = config.webhookType
                webhookUrl = config.webhookUrl
                webhookSecret = ""
                webhookKeywords = config.webhookKeywords
                llmApiUrl = config.llmApiUrl
                llmApiKey = ""
                llmModel = config.llmModel
                hasWebhook = config.hasWebhook
                hasLlm = config.hasLlm
            } catch (e: ApiException) {
                loadError = e.message
            } catch (e: Exception) {
                loadError = "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    fun save() {
        saving = true
        scope.launch {
            try {
                container.configRepository.saveMyConfig(
                    webhookUrl = webhookUrl.trim(),
                    webhookType = webhookType,
                    webhookSecret = webhookSecret.trim(),
                    webhookKeywords = webhookKeywords.trim(),
                    llmApiUrl = llmApiUrl.trim(),
                    llmApiKey = llmApiKey.trim(),
                    llmModel = llmModel.trim(),
                )
                snackbar.showSnackbar("已保存")
                nav.popBackStack()
            } catch (e: ApiException) {
                snackbar.showSnackbar(e.message)
            } catch (e: Exception) {
                snackbar.showSnackbar("操作失败")
            } finally {
                saving = false
            }
        }
    }

    fun testPush() {
        testing = true
        scope.launch {
            try {
                val result = container.configRepository.testWebhook()
                snackbar.showSnackbar(result)
            } catch (e: ApiException) {
                snackbar.showSnackbar(e.message)
            } catch (e: Exception) {
                snackbar.showSnackbar("操作失败")
            } finally {
                testing = false
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("个人配置") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        when {
            loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
            }
            loadError != null -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = loadError ?: "加载失败",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { load() }) { Text("重试") }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    // ---- Webhook 配置 ----
                    Text("Webhook 推送", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))

                    var typeExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = typeExpanded,
                        onExpandedChange = { typeExpanded = it },
                    ) {
                        OutlinedTextField(
                            value = WebhookTypes.find { it.first == webhookType }?.second ?: webhookType,
                            onValueChange = {},
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                            label = { Text("推送类型") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded)
                            },
                        )
                        ExposedDropdownMenu(
                            expanded = typeExpanded,
                            onDismissRequest = { typeExpanded = false },
                        ) {
                            WebhookTypes.forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        webhookType = value
                                        typeExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = webhookUrl,
                        onValueChange = { webhookUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Webhook 地址") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = webhookSecret,
                        onValueChange = { webhookSecret = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Webhook 密钥") },
                        placeholder = {
                            if (hasWebhook) Text("留空则不修改") else Text("可选")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = webhookKeywords,
                        onValueChange = { webhookKeywords = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("关键词（可选，逗号分隔）") },
                        singleLine = true,
                    )

                    Spacer(Modifier.height(24.dp))

                    // ---- LLM 配置 ----
                    Text("模型配置", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = llmApiUrl,
                        onValueChange = { llmApiUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API 地址") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = llmApiKey,
                        onValueChange = { llmApiKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API Key") },
                        placeholder = {
                            if (hasLlm) Text("留空则不修改") else Text("必填")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = llmModel,
                        onValueChange = { llmModel = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("模型名称") },
                        singleLine = true,
                    )

                    Spacer(Modifier.height(32.dp))

                    Row(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { testPush() },
                            modifier = Modifier.weight(1f),
                            enabled = !testing && !saving,
                        ) {
                            if (testing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.height(18.dp).width(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("测试推送")
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = { save() },
                            modifier = Modifier.weight(1f),
                            enabled = !saving && !testing,
                        ) {
                            if (saving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.height(18.dp).width(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("保存")
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}
