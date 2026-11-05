package com.zbaiquan.memoremind.nativeapp.feature.auth

import android.util.Patterns
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 登录页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(nav: NavController, container: AppContainer) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var serverExpanded by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf("") }
    var allowRegister by remember { mutableStateOf(true) }
    var rememberCredentials by remember { mutableStateOf(false) }

    val currentBaseUrl by container.appPrefs.baseUrlFlow.collectAsState(initial = "")
    val usingDefaultUrl by container.appPrefs.usingDefaultBaseUrlFlow.collectAsState(initial = false)

    LaunchedEffect(currentBaseUrl) {
        if (!serverExpanded) serverUrl = currentBaseUrl
    }

    // 恢复上次「记住账号密码」的勾选状态与已保存凭据（凭据为加密存储）
    LaunchedEffect(Unit) {
        val remembered = container.appPrefs.rememberCredentialsFlow.first()
        rememberCredentials = remembered
        if (remembered) {
            container.credentialStore.load()?.let { (savedUser, savedPassword) ->
                username = savedUser
                password = savedPassword
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val config = container.authRepository.fetchAuthConfig()
            allowRegister = config.allowPublicRegistration
        } catch (_: Exception) {
            // 获取失败静默，默认显示注册入口
        }
    }

    fun setRemember(value: Boolean) {
        rememberCredentials = value
        scope.launch {
            container.appPrefs.setRememberCredentials(value)
            // 取消勾选立即清除已保存凭据
            if (!value) container.credentialStore.clear()
        }
    }

    fun doLogin() {
        if (username.isBlank() || password.isBlank()) {
            scope.launch { snackbar.showSnackbar("请输入用户名和密码") }
            return
        }
        loading = true
        scope.launch {
            try {
                val token = container.authRepository.login(username.trim(), password)
                container.onLoginSuccess(token)
                if (rememberCredentials) {
                    container.credentialStore.save(username.trim(), password)
                } else {
                    container.credentialStore.clear()
                }
                nav.navigate("shell") { popUpTo(0) { inclusive = true } }
            } catch (e: ApiException) {
                snackbar.showSnackbar(e.message)
            } catch (e: Exception) {
                snackbar.showSnackbar("操作失败")
            } finally {
                loading = false
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("MemoRemind") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Text(
                text = "MemoRemind",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "智能提醒助手",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))

            // ---- 服务器地址折叠区 ----
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { serverExpanded = !serverExpanded }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("服务器地址", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = currentBaseUrl.ifBlank { "未配置" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (serverExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (serverExpanded) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            OutlinedTextField(
                                value = serverUrl,
                                onValueChange = { serverUrl = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("服务器地址") },
                                placeholder = { Text("http://192.168.x.x:8066") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = { focusManager.clearFocus() },
                                ),
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    scope.launch {
                                        container.appPrefs.setBaseUrl(serverUrl)
                                        serverExpanded = false
                                        snackbar.showSnackbar("已保存")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("保存")
                            }
                        }
                    }
                }
            }
            if (usingDefaultUrl) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "首次使用请配置服务器地址",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { doLogin() }),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { setRemember(!rememberCredentials) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = rememberCredentials,
                    onCheckedChange = { setRemember(it) },
                )
                Text("记住账号密码", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { doLogin() },
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(8.dp))
                }
                Text("登录")
            }

            if (allowRegister) {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { nav.navigate("register") }) {
                    Text("注册账号")
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/** 注册页 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(nav: NavController, container: AppContainer) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var showVerifyDialog by remember { mutableStateOf(false) }
    var verifyMessage by remember { mutableStateOf("") }

    fun doRegister() {
        when {
            username.isBlank() -> {
                scope.launch { snackbar.showSnackbar("请输入用户名") }
                return
            }
            email.isBlank() -> {
                scope.launch { snackbar.showSnackbar("请输入邮箱") }
                return
            }
            !Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() -> {
                scope.launch { snackbar.showSnackbar("邮箱格式不正确") }
                return
            }
            password.isBlank() -> {
                scope.launch { snackbar.showSnackbar("请输入密码") }
                return
            }
            password != confirmPassword -> {
                scope.launch { snackbar.showSnackbar("两次输入的密码不一致") }
                return
            }
        }
        loading = true
        scope.launch {
            try {
                val result = container.authRepository.register(
                    username.trim(), email.trim(), password,
                )
                when {
                    result.needVerify -> {
                        verifyMessage = result.message ?: "请查收验证邮件，完成验证后即可登录"
                        showVerifyDialog = true
                    }
                    !result.token.isNullOrEmpty() -> {
                        container.onLoginSuccess(result.token)
                        nav.navigate("shell") { popUpTo(0) { inclusive = true } }
                    }
                    else -> {
                        snackbar.showSnackbar(result.message ?: "注册成功，请登录")
                        nav.popBackStack()
                    }
                }
            } catch (e: ApiException) {
                snackbar.showSnackbar(e.message)
            } catch (e: Exception) {
                snackbar.showSnackbar("操作失败")
            } finally {
                loading = false
            }
        }
    }

    if (showVerifyDialog) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("注册成功") },
            text = { Text(verifyMessage) },
            confirmButton = {
                TextButton(onClick = {
                    showVerifyDialog = false
                    nav.popBackStack()
                }) { Text("确定") }
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("注册") },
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("邮箱") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                ),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("确认密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { doRegister() }),
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { doRegister() },
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(8.dp))
                }
                Text("注册")
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}
