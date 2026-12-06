package dev.butterfin.app

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.butterfin.app.state.ButterfinViewModel
import dev.butterfin.app.ui.mobile.MobileRoot
import dev.butterfin.app.ui.shared.ButterfinTheme
import dev.butterfin.app.ui.shared.butterfinColors
import dev.butterfin.app.ui.tv.TvRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uiModeManager = getSystemService(UiModeManager::class.java)
        val isTv = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        if (!isTv) {
            enableEdgeToEdge()
        }

        setContent {
            val vm: ButterfinViewModel = viewModel()
            LaunchedEffect(isTv) {
                vm.bootstrap(isTv)
            }
            val state by vm.state.collectAsStateWithLifecycle()

            ButterfinTheme(colors = butterfinColors(state.settings.accent)) {
                if (isTv) {
                    TvRoot(state = state, dispatch = vm::dispatch)
                } else {
                    MobileRoot(state = state, dispatch = vm::dispatch)
                }
            }
        }
    }
}
