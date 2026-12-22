package com.handover.core.camera.permission

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.handover.core.camera.R
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.Spacing

/** Where the camera permission stands, from the user's point of view. */
enum class CameraPermissionStatus {
    Granted,

    /** Not asked yet in this session: call [CameraPermissionState.request]. */
    NotRequested,

    /** Denied once; the system will ask again. Show a rationale before requesting. */
    Denied,

    /** Denied with "Don't ask again" (or by policy): only the app settings screen can grant it. */
    PermanentlyDenied,
}

/**
 * Pure status rule. Android reports `shouldShowRationale == false` both before the first request and
 * after a permanent denial, so [hasRequested] tells them apart.
 */
fun cameraPermissionStatus(granted: Boolean, shouldShowRationale: Boolean, hasRequested: Boolean): CameraPermissionStatus =
    when {
        granted -> CameraPermissionStatus.Granted
        shouldShowRationale -> CameraPermissionStatus.Denied
        hasRequested -> CameraPermissionStatus.PermanentlyDenied
        else -> CameraPermissionStatus.NotRequested
    }

/** State of the CAMERA runtime permission. Create with [rememberCameraPermissionState]. */
@Stable
class CameraPermissionState internal constructor(
    private val context: Context,
    private val requested: MutableState<Boolean>,
    private val refreshTick: MutableIntState,
    private val launch: () -> Unit,
) {
    /** Current status; snapshot-backed, so composables reading it update after a request or on resume. */
    val status: CameraPermissionStatus
        get() {
            refreshTick.intValue // read so that a refresh recomposes readers
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            val rationale = context.findActivity()?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
            } ?: false
            return cameraPermissionStatus(granted, rationale, requested.value)
        }

    val isGranted: Boolean get() = status == CameraPermissionStatus.Granted

    /** Shows the system permission dialog (the system skips it when permanently denied). */
    fun request() {
        requested.value = true
        launch()
    }

    /** Opens this app's system settings page, the only way back from [CameraPermissionStatus.PermanentlyDenied]. */
    fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/**
 * Remembers the camera permission state, using the Activity Result API (no Accompanist). The status
 * is re-read whenever the screen resumes, so returning from the settings screen updates it.
 */
@Composable
fun rememberCameraPermissionState(onResult: (granted: Boolean) -> Unit = {}): CameraPermissionState {
    val context = LocalContext.current
    val requested = rememberSaveable { mutableStateOf(false) }
    val refreshTick = remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshTick.intValue++
        onResult(granted)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshTick.intValue++ }
    return remember(context, launcher) {
        CameraPermissionState(context, requested, refreshTick) { launcher.launch(Manifest.permission.CAMERA) }
    }
}

/**
 * Shows [content] once the camera permission is granted. Otherwise shows, in order: a short
 * explanation with "Allow camera" (first time and after a denial), or a path to the app settings
 * (after a permanent denial). [onAlternative] adds a secondary action such as "Enter tag manually",
 * so the user is never stuck on a camera-only screen.
 */
@Composable
fun CameraPermissionGate(
    modifier: Modifier = Modifier,
    state: CameraPermissionState = rememberCameraPermissionState(),
    rationale: String = stringResource(R.string.camera_permission_rationale),
    alternativeLabel: String? = null,
    onAlternative: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    when (state.status) {
        CameraPermissionStatus.Granted -> content()
        CameraPermissionStatus.PermanentlyDenied -> PermissionMessage(
            modifier = modifier,
            title = stringResource(R.string.camera_permission_title),
            message = stringResource(R.string.camera_permission_denied_permanently),
            actionLabel = stringResource(R.string.camera_permission_open_settings),
            onAction = state::openAppSettings,
            alternativeLabel = alternativeLabel,
            onAlternative = onAlternative,
        )
        CameraPermissionStatus.NotRequested, CameraPermissionStatus.Denied -> PermissionMessage(
            modifier = modifier,
            title = stringResource(R.string.camera_permission_title),
            message = rationale,
            actionLabel = stringResource(R.string.camera_permission_allow),
            onAction = state::request,
            alternativeLabel = alternativeLabel,
            onAlternative = onAlternative,
        )
    }
}

@Composable
private fun PermissionMessage(
    modifier: Modifier,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    alternativeLabel: String?,
    onAlternative: (() -> Unit)?,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(104.dp).background(ItemArt.Camera.ground, RoundedCornerShape(32.dp)), contentAlignment = Alignment.Center) {
            Image(ItemArt.Camera.vector, contentDescription = null, modifier = Modifier.size(76.dp))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Spacing.sm).semantics { heading() })
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        HoButton(actionLabel, onAction, fullWidth = false)
        if (alternativeLabel != null && onAlternative != null) {
            HoButton(alternativeLabel, onAlternative, style = HoButtonStyle.Text, fullWidth = false)
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
