package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.MidnightScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as YTTrackerApplication
        app.uiBundleManager.prepareForLaunch()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val darkThemeFlow = remember(viewModel) {
                viewModel.analyticsState.map { it.isDarkTheme }.distinctUntilChanged()
            }
            val isDarkTheme by darkThemeFlow.collectAsStateWithLifecycle(
                initialValue = viewModel.analyticsState.value.isDarkTheme
            )
            LaunchedEffect(isDarkTheme) {
                if (isDarkTheme) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        ),
                        navigationBarStyle = SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        ),
                    )
                }
            }
            MyApplicationTheme(darkTheme = isDarkTheme) {
                MidnightScreen(
                    viewModel = viewModel,
                    updateManager = app.updateManager,
                    uiBundleManager = app.uiBundleManager,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as YTTrackerApplication
        viewModel.refreshTrackingState()
        viewModel.scanGenresOnOpen()
        app.updateManager.apply {
            onActivityResumed()
            checkOnForeground()
        }
        app.uiBundleManager.checkInBackground()
    }

    override fun onStop() {
        super.onStop()
        (application as YTTrackerApplication).updateManager.onActivityStopped()
    }
}
