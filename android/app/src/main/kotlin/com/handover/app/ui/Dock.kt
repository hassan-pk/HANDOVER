package com.handover.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.handover.app.R
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme

/** How high the [Dock] reaches over the page, without the system navigation bar below it. */
internal val DockReach = 68.dp + 12.dp

/**
 * The floating bottom bar: four tabs around the raised Scan button. It floats over the content;
 * tab screens leave room for it with `dockClearance()`.
 */
@Composable
internal fun Dock(selected: TopLevelDestination?, onSelect: (TopLevelDestination) -> Unit, onScan: () -> Unit, modifier: Modifier = Modifier) {
    val brand = HandoverTheme.brand
    Box(
        modifier
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .height(68.dp + SCAN_RAISE),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(16.dp, DockShape, ambientColor = brand.shadow, spotColor = brand.shadow)
                .background(brand.dock, DockShape)
                .padding(horizontal = 6.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (left, right) = TopLevelDestination.entries.chunked(2)
            left.forEach { DockTab(it, it == selected, { onSelect(it) }, Modifier.weight(1f)) }
            Spacer(Modifier.width(76.dp))
            right.forEach { DockTab(it, it == selected, { onSelect(it) }, Modifier.weight(1f)) }
        }
        ScanButton(onScan, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun DockTab(destination: TopLevelDestination, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val brand = HandoverTheme.brand
    val motion = HandoverTheme.motion
    val color by animateColorAsState(if (selected) brand.onDock else brand.onDockMuted, motion.gentle(), label = "tab")
    val lift by animateFloatAsState(if (selected) 1f else 0f, motion.liquid(), label = "tab-lift")
    val interactions = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxHeight()
            .selectable(selected, interactions, indication = null, role = Role.Tab, onClick = onClick)
            .pressScale(interactions),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            destination.icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp).graphicsLayer {
                translationY = -2.dp.toPx() * lift
                scaleX = 1f + 0.1f * lift
                scaleY = scaleX
            },
        )
        // The bar cannot grow with the text size, so its labels only follow it part of the way.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
            Text(
                stringResource(destination.label),
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                // "Handovers" is wider than its fifth of a small phone.
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize, stepSize = 0.5.sp),
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
private fun ScanButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val brand = HandoverTheme.brand
    val interactions = remember { MutableInteractionSource() }
    val label = stringResource(R.string.nav_scan)
    Box(
        modifier
            .size(66.dp)
            .pressScale(interactions)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(24.dp))
            .padding(5.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(brand.action)
            .clickable(interactions, ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(HoIcons.Scan, contentDescription = null, tint = brand.onAction, modifier = Modifier.size(27.dp)) }
}

private val DockShape = RoundedCornerShape(26.dp)
private val SCAN_RAISE = 10.dp
