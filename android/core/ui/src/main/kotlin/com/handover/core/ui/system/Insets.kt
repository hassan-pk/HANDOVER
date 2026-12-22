package com.handover.core.ui.system

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What the system bars and the camera cutout cover, without the keyboard. */
val screenInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** Keeps content clear of these [sides] of [screenInsets]; a colour behind it still reaches the edge. */
@Composable
fun Modifier.screenInsetsPadding(sides: WindowInsetsSides): Modifier = windowInsetsPadding(screenInsets.only(sides))

/**
 * For the scrolling content of a screen. In landscape the navigation buttons or the camera cutout
 * are at the side; does nothing in portrait, or where a parent already left the room.
 */
@Composable
fun Modifier.sideInsets(): Modifier = screenInsetsPadding(WindowInsetsSides.Horizontal)
