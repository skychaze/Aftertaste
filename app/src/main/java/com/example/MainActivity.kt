package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.MainViewModel
import com.example.ui.MusicTrackerScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.dark(
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            MyApplicationTheme {
                MusicTrackerScreen(
                    viewModel = viewModel,
                    updateManager = (application as YTTrackerApplication).updateManager
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshTrackingState()
        (application as YTTrackerApplication).updateManager.onActivityResumed()
    }

    override fun onStop() {
        super.onStop()
        (application as YTTrackerApplication).updateManager.onActivityStopped()
    }
}

