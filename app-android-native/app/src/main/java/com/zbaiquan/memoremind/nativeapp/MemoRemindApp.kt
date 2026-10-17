package com.zbaiquan.memoremind.nativeapp

import android.app.Application
import com.zbaiquan.memoremind.nativeapp.di.AppContainer

class MemoRemindApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
