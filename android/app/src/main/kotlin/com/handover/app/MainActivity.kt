package com.handover.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.handover.app.navigation.DeepLink
import com.handover.app.navigation.DeepLinks
import com.handover.app.root.AppViewModel
import com.handover.app.root.HandoverRoot
import com.handover.app.root.RootState
import com.handover.core.data.auth.AuthRepository
import com.handover.core.data.preferences.Appearance
import com.handover.core.data.preferences.AppearanceStore
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.system.SystemBarsHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var appearanceStore: AppearanceStore

    private val viewModel: AppViewModel by viewModels()
    private var appearance by mutableStateOf<Appearance?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { appearanceStore.appearance.collect { appearance = it } }
        // Keep the splash up until we know which part of the app to show, and in which colours.
        splashScreen.setKeepOnScreenCondition { viewModel.uiState.value == RootState.Loading || appearance == null }
        enableEdgeToEdge()
        // After a configuration change the link was already handled.
        if (savedInstanceState == null) handleLink(intent)
        setContent {
            val darkTheme = when (appearance) {
                Appearance.Light -> false
                Appearance.Dark -> true
                Appearance.System, null -> isSystemInDarkTheme()
            }
            // Screens draw behind the system bars themselves: no strip over them, in the colours chosen
            // in the app rather than the phone's. SystemBarsHost then keeps their icons readable.
            DisposableEffect(darkTheme) {
                val style = if (darkTheme) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            HandoverTheme(darkTheme = darkTheme) {
                SystemBarsHost(darkTheme) { HandoverRoot(viewModel) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent) {
        val link = DeepLinks.parse(intent.dataString) ?: return
        viewModel.onDeepLink(link)
        // Imports the session from a confirmation or password reset link.
        if (link is DeepLink.AuthCallback && link.errorCode == null) authRepository.handleAuthDeepLink(intent)
    }
}
