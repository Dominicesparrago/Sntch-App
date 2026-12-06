package com.sntch.app

import android.app.Application
import android.content.pm.ApplicationInfo
import com.sntch.app.data.AppContainer
import com.sntch.app.data.BuiltInTestAccounts
import com.sntch.app.data.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SntchApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        val debugBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debugBuild) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                BuiltInTestAccounts.install(container.profiles)
            }
        }
        // The outbox drains opportunistically; this periodic pass is a safety
        // net for a phone that stayed offline longer than a work request lives.
        SyncScheduler.installPeriodic(this)
    }
}
