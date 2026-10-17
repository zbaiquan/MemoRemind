package com.zbaiquan.memoremind.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zbaiquan.memoremind.nativeapp.core.theme.MemoRemindTheme
import com.zbaiquan.memoremind.nativeapp.feature.auth.LoginScreen
import com.zbaiquan.memoremind.nativeapp.feature.auth.RegisterScreen
import com.zbaiquan.memoremind.nativeapp.feature.shell.ShellScreen
import kotlinx.coroutines.flow.collectLatest

/** 顶层路由 */
object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val SHELL = "shell"
}

class MainActivity : ComponentActivity() {

    private val container by lazy { (application as MemoRemindApp).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by container.appPrefs.themeModeFlow.collectAsState(initial = "system")
            val loggedIn by container.loggedIn.collectAsState()
            val nav = rememberNavController()

            // 401 会话失效：清栈回登录页
            androidx.compose.runtime.LaunchedEffect(Unit) {
                container.sessionExpiredEvents.collectLatest {
                    nav.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            }

            // 主动退出登录：loggedIn 变 false 且不在登录/注册页时清栈回登录页
            androidx.compose.runtime.LaunchedEffect(loggedIn) {
                if (!loggedIn) {
                    val current = nav.currentDestination?.route
                    if (current != null && current != Routes.LOGIN && current != Routes.REGISTER) {
                        nav.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                }
            }

            MemoRemindTheme(themeMode = themeMode) {
                NavHost(
                    navController = nav,
                    startDestination = if (loggedIn) Routes.SHELL else Routes.LOGIN,
                ) {
                    composable(Routes.LOGIN) { LoginScreen(nav, container) }
                    composable(Routes.REGISTER) { RegisterScreen(nav, container) }
                    composable(Routes.SHELL) { ShellScreen(container) }
                }
            }
        }
    }
}
