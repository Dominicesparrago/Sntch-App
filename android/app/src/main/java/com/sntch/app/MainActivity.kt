package com.sntch.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sntch.app.design.LocalReduceMotion
import com.sntch.app.design.SntchTheme
import com.sntch.app.design.rememberReduceMotion
import com.sntch.app.ui.SntchRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val container = (application as SntchApplication).container
        setContent {
            val reduceMotion = rememberReduceMotion()
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                SntchTheme {
                    SntchRoot(container)
                }
            }
        }
    }

    override fun onStop() {
        if (isChangingConfigurations.not()) {
            (application as? SntchApplication)?.container?.studentIntegrity?.report("app_backgrounded")
        }
        super.onStop()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (isInMultiWindowMode) {
            (application as? SntchApplication)?.container?.studentIntegrity?.report("multi_window")
        }
    }
}
