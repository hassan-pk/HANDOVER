package com.handover.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.handover.app.R
import com.handover.app.navigation.TopLevelDestination
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.focusRing
import com.handover.core.designsystem.motion.pressScale
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.system.screenInsetsPadding
import kotlinx.coroutines.delay

/** How high the [Dock] reaches over the page, without the system navigation bar below it. */
internal val DockReach = 68.dp + 12.dp

/**
 * The floating bottom bar: four tabs around the raised Scan button. It floats over the content;
 * tab screens leave room for it with `dockClearance()`. What scrolls behind it fades into the
 * page, so that no half rows show around and below the bar.
 */
@Composable
internal fun Dock(selected: TopLevelDestination?, onSelect: (TopLevelDestination) -> Unit, onScan: () -> Unit, modifier: Modifier = Modifier) {
    val page = MaterialTheme.colorScheme.background
    val fade = Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.55f to page.copy(alpha = 0.94f), 0.75f to page)
    Box(modifier.fillMaxWidth().background(fade).padding(top = Spacing.xl), contentAlignment = Alignment.BottomCenter) {
        DockBar(selected, onSelect, onScan)
    }
}

@Composable
private fun DockBar(selected: TopLevelDestination?, onSelect: (TopLevelDestination) -> Unit, onScan: () -> Unit) {
    val brand = HandoverTheme.brand
    Box(
        Modifier
            .screenInsetsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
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
                .shadow(20.dp, DockShape, ambientColor = brand.shadow, spotColor = brand.shadow)
                .background(brand.dock, DockShape)
                .padding(horizontal = 6.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (left, right) = TopLevelDestination.entries.chunked(2)
            left.forEach { DockTab(it, it == selected, { onSelect(it) }, Modifier.weight(1f)) }
            Spacer(Modifier.width(70.dp))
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
    val label = stringResource(destination.label)
    // The bar cannot grow with the text size, so its labels only follow it part of the way; with
    // large text, holding a tab shows its name in full size.
    val density = LocalDensity.current
    var showsName by remember { mutableStateOf(false) }
    if (showsName) LargeName(destination.icon, label, interactions, onGone = { showsName = false })
    Column(
        modifier
            .fillMaxHeight()
            .focusRing(interactions, RoundedCornerShape(20.dp), brand.onDock, inside = true)
            .combinedClickable(
                interactions,
                indication = null,
                role = Role.Tab,
                onLongClick = if (density.fontScale > MAX_LABEL_SCALE) ({ showsName = true }) else null,
                onClick = onClick,
            )
            .semantics { this.selected = selected }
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
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_LABEL_SCALE))) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                // "Handovers" is wider than its fifth of a small phone.
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize, stepSize = 0.5.sp),
                modifier = Modifier.padding(horizontal = 1.dp),
            )
        }
        // Not by colour alone: a dot marks the tab that is open.
        Box(
            Modifier.padding(top = 3.dp).size(4.dp)
                .graphicsLayer {
                    alpha = lift.coerceIn(0f, 1f)
                    scaleX = lift
                    scaleY = lift
                }
                .background(brand.onDock, CircleShape),
        )
    }
}

/** A tab's icon and name in the user's own text size, above the bar while the tab is held and a moment longer. */
@Composable
private fun LargeName(icon: ImageVector, name: String, interactions: InteractionSource, onGone: () -> Unit) {
    val pressed by interactions.collectIsPressedAsState()
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(pressed) {
        if (!pressed) {
            delay(NAME_STAYS_MILLIS)
            gone()
        }
    }
    val brand = HandoverTheme.brand
    val lift = with(LocalDensity.current) { (DockReach + Spacing.lg).roundToPx() }
    Popup(Alignment.BottomCenter, IntOffset(0, -lift)) {
        Column(
            Modifier.padding(Spacing.lg).background(brand.dock, MaterialTheme.shapes.large).padding(horizontal = Spacing.xl, vertical = Spacing.lg)
                .clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(icon, contentDescription = null, tint = brand.onDock, modifier = Modifier.size(48.dp))
            Text(name, style = MaterialTheme.typography.titleLarge, color = brand.onDock)
        }
    }
}

private const val MAX_LABEL_SCALE = 1.15f
private const val NAME_STAYS_MILLIS = 1_500L

@Composable
private fun ScanButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val brand = HandoverTheme.brand
    val interactions = remember { MutableInteractionSource() }
    val label = stringResource(R.string.nav_scan)
    Box(
        modifier
            .size(66.dp)
            .pressScale(interactions)
            .focusRing(interactions, RoundedCornerShape(24.dp), MaterialTheme.colorScheme.onBackground)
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
