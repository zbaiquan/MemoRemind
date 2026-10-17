package com.zbaiquan.memoremind.nativeapp.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navigation
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import com.zbaiquan.memoremind.nativeapp.feature.input.InputConfirmScreen
import com.zbaiquan.memoremind.nativeapp.feature.input.InputScreen
import com.zbaiquan.memoremind.nativeapp.feature.reminder.ReminderDetailScreen
import com.zbaiquan.memoremind.nativeapp.feature.reminder.ReminderListScreen
import com.zbaiquan.memoremind.nativeapp.feature.settings.ProfileConfigScreen
import com.zbaiquan.memoremind.nativeapp.feature.settings.ProfileScreen
import com.zbaiquan.memoremind.nativeapp.feature.timeline.TimelineDetailScreen
import com.zbaiquan.memoremind.nativeapp.feature.timeline.TimelineListScreen
import com.zbaiquan.memoremind.nativeapp.feature.update.UpdateDialog
import com.zbaiquan.memoremind.nativeapp.feature.update.UpdateManager

/** 底部 Tab 定义 */
private data class TabItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val Tabs = listOf(
    TabItem("tab/reminders", "提醒", Icons.Default.Notifications),
    TabItem("tab/timeline", "时间线", Icons.Default.List),
    TabItem("tab/input", "录入", Icons.Default.Add),
    TabItem("tab/profile", "我的", Icons.Default.Person),
)

/** 主界面 Shell：底部 4 tab + 内嵌 NavHost + 全局更新弹窗宿主 */
@Composable
fun ShellScreen(container: AppContainer) {
    val nav = rememberNavController()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // 启动自动检查更新（内部处理 24h 间隔、跳过版本、不再提醒、强制绕过）
    LaunchedEffect(Unit) {
        UpdateManager.checkAuto(container)
    }
    val pendingUpdate by UpdateManager.pendingUpdate.collectAsState()
    pendingUpdate?.let { info ->
        UpdateDialog(
            info = info,
            container = container,
            onDismiss = { UpdateManager.dismiss() },
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tabs.forEach { tab ->
                    NavigationBarItem(
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        selected = currentRoute == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo("tab/reminders") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            ShellNavHost(nav = nav, container = container)
        }
    }
}

@Composable
private fun ShellNavHost(nav: NavHostController, container: AppContainer) {
    NavHost(
        navController = nav,
        startDestination = "tab/reminders",
    ) {
        composable("tab/reminders") {
            ReminderListScreen(nav, container)
        }
        composable("tab/timeline") {
            TimelineListScreen(nav, container)
        }
        navigation(startDestination = "tab/input", route = "input_flow") {
            composable("tab/input") {
                InputScreen(nav, container)
            }
            composable("input/confirm") {
                InputConfirmScreen(nav, container)
            }
        }
        composable("tab/profile") {
            ProfileScreen(nav, container)
        }
        composable(
            route = "reminder/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            ReminderDetailScreen(nav, container, entry.arguments?.getLong("id") ?: 0L)
        }
        composable(
            route = "timeline/{id}",
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            TimelineDetailScreen(nav, container, entry.arguments?.getLong("id") ?: 0L)
        }
        composable("settings/config") {
            ProfileConfigScreen(nav, container)
        }
    }
}
