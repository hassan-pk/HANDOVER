package com.handover.core.ui.system

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.handover.core.designsystem.theme.HandoverTheme

/** The scopes a picture needs to travel from one screen to the next. Null outside the app's NavHost. */
@OptIn(ExperimentalSharedTransitionApi::class)
private val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
private val LocalScreenScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Provided once around the NavHost. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ProvideSharedTransitions(scope: SharedTransitionScope, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalSharedScope provides scope, content = content)

/** Provided around each destination that takes part; with a null [scope] its pictures stay where they are. */
@Composable
fun ProvideScreenScope(scope: AnimatedVisibilityScope?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalScreenScope provides scope, content = content)

/**
 * Makes an asset's picture one object across screens: opening it from a list, the small tile
 * grows into the large picture of the details. Does nothing with reduced motion.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedAssetPicture(assetKey: String?): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    val motion = HandoverTheme.motion
    if (assetKey == null || motion.reduced) return this
    return with(shared) {
        this@sharedAssetPicture.sharedElement(
            rememberSharedContentState("asset-picture-$assetKey"),
            screen,
            boundsTransform = { _, _ -> motion.snappy() },
        )
    }
}
