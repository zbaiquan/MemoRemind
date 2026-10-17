package com.zbaiquan.memoremind.nativeapp.feature.auth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import com.zbaiquan.memoremind.nativeapp.di.AppContainer

/** 占位：登录页（待完整实现） */
@Composable
fun LoginScreen(nav: NavController, container: AppContainer) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("登录页（待实现）")
    }
}

/** 占位：注册页（待完整实现） */
@Composable
fun RegisterScreen(nav: NavController, container: AppContainer) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("注册页（待实现）")
    }
}
