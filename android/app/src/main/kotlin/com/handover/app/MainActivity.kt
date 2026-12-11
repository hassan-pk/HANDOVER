package com.handover.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.handover.app.navigation.DeepLink
import com.handover.app.navigation.DeepLinks
import com.handover.app.root.AppViewModel
import com.handover.app.root.HandoverRoot
import com.handover.app.root.RootState
import com.handover.core.data.auth.AuthRepository
import com.handover.core.designsystem.theme.HandoverTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the splash up until we know which part of the app to show.
        splashScreen.setKeepOnScreenCondition { viewModel.uiState.value == RootState.Loading }
        enableEdgeToEdge()
        // After a configuration change the link was already handled.
        if (savedInstanceState == null) handleLink(intent)
        setContent {
            HandoverTheme {
                HandoverRoot(viewModel)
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
