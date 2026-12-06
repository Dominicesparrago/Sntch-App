package com.sntch.diagnostics

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.sntch.diagnostics.core.DiagnosticRuntime
import com.sntch.diagnostics.core.SntchDiagnosticIntegration
import com.sntch.diagnostics.ui.DiagnosticsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticRuntime.configure(SntchDiagnosticIntegration())
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF087E78),
                    onPrimary = Color.White,
                    secondary = Color(0xFF426B68),
                    background = Color(0xFFF4F7F7),
                    surface = Color.White,
                    error = Color(0xFFB3261E),
                ),
            ) {
                DiagnosticsScreen()
            }
        }
    }
}
