package com.zbaiquan.memoremind.nativeapp.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 品牌主色（对齐 Flutter 版 seed 0xFF3D5AFE） */
private val BrandPrimary = Color(0xFF3D5AFE)
private val BrandPrimaryDark = Color(0xFFB9C3FF)

private val LightColors = lightColorScheme(primary = BrandPrimary)
private val DarkColors = darkColorScheme(primary = BrandPrimaryDark)

/** themeMode: light / dark / system */
@Composable
fun MemoRemindTheme(themeMode: String = "system", content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content,
    )
}
