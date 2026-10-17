package com.zbaiquan.memoremind.nativeapp.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.zbaiquan.memoremind.nativeapp.di.AppContainer

/** 占位：主界面 Shell（底部 4 tab：提醒/时间线/录入/我的，待完整实现） */
@Composable
fun ShellScreen(container: AppContainer) {
    Scaffold { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Text("主界面（待实现）")
        }
    }
}
