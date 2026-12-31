package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppScreen
import com.example.ui.CineLutViewModel
import com.example.ui.screens.CameraScreen
import com.example.ui.screens.GalleryStudioScreen
import com.example.ui.screens.LutLibraryScreen
import com.example.ui.screens.RecipeEditorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CineLutTheme
import com.example.ui.theme.CineVoid
import com.example.util.AppLogger

class MainActivity : ComponentActivity() {

    private val viewModel: CineLutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLogger.init(applicationContext)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CineLutTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                // Direct switch prevents overlapping dual GLSurfaceView EGL contexts during navigation
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CineVoid)
                ) {
                    when (uiState.currentScreen) {
                        AppScreen.CAMERA -> CameraScreen(viewModel = viewModel)
                        AppScreen.LUT_LIBRARY -> LutLibraryScreen(viewModel = viewModel)
                        AppScreen.GALLERY_STUDIO -> GalleryStudioScreen(viewModel = viewModel)
                        AppScreen.RECIPE_EDITOR -> RecipeEditorScreen(viewModel = viewModel)
                        AppScreen.SETTINGS -> SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
