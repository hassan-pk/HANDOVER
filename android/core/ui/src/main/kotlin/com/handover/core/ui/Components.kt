package com.handover.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.system.announced
import com.handover.core.ui.system.newStepHeading
import com.handover.core.ui.system.screenInsets
import com.handover.core.ui.system.screenInsetsPadding
import com.handover.core.ui.system.sideInsets
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.thread.ThreadPerson

/**
 * The bar of a screen that was opened from another one: a back button, a title and optional
 * [actions]. It keeps clear of the status bar itself.
 */
@Composable
fun HoTopAppBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backIcon: ImageVector = HoIcons.Back,
    backDescription: String = stringResource(R.string.action_back),
    onColor: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .screenInsetsPadding(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            .heightIn(min = 64.dp)
            // The 48 dp touch target reaches 2 dp past the drawn button on every side.
            .padding(horizontal = Spacing.screen - 2.dp, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (onBack != null) {
            HoIconButton(backIcon, backDescription, onBack, style = if (onColor) HoIconButtonStyle.Glass else HoIconButtonStyle.Soft)
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = if (onColor) HandoverTheme.brand.onHero else MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).then(if (title.isEmpty()) Modifier else Modifier.semantics { heading() }),
        )
        actions()
    }
}

/** The top of a tab: its name in large type and the tab's main [actions]. */
@Composable
fun TabHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .screenInsetsPadding(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            .padding(start = Spacing.screen, end = Spacing.screen - 2.dp, top = Spacing.md, bottom = Spacing.sm)
            // As high with buttons as without.
            .heightIn(min = Sizes.minTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

/**
 * A full-screen form: a scrolling column that stays above the keyboard. The bar (with
 * [topBarTitle]) is shown only when [onBack] is set; [heading] is the large title in the content
 * and is omitted when empty.
 *
 * With [hero] the heading stands on the brand colour under that picture and scrolls away with the
 * form: for the screens a person meets first (sign-in, sign-up, an invitation).
 */
@Composable
fun FormScreen(
    heading: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    topBarTitle: String = "",
    onBack: (() -> Unit)? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    hero: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (hero != null) StatusBarIcons(light = true)
    val entrance = rememberEntrance()
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { if (onBack != null && hero == null) HoTopAppBar(topBarTitle, onBack) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // The colour of a hero reaches the sides of the screen; what stands on it does not.
        contentWindowInsets = screenInsets.only(if (hero != null) WindowInsetsSides.Bottom else WindowInsetsSides.Vertical),
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .verticalScroll(rememberScrollState())
                // Inside the scrolling: the form runs behind the navigation bar, and its end stops above it.
                .screenInsetsPadding(WindowInsetsSides.Bottom),
        ) {
            if (hero != null) FormHero(heading, subtitle, onBack, hero)
            Column(
                Modifier.fillMaxWidth().sideInsets().padding(horizontal = Spacing.screen, vertical = Spacing.xl).riseIn(entrance, 1),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (hero == null && (heading.isNotEmpty() || subtitle != null)) {
                    Column(Modifier.padding(bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (heading.isNotEmpty()) {
                            Text(
                                heading,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.semantics { heading() },
                            )
                        }
                        if (subtitle != null) {
                            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                content()
            }
        }
    }
}

@Composable
private fun FormHero(heading: String, subtitle: String?, onBack: (() -> Unit)?, picture: @Composable () -> Unit) {
    val brand = HandoverTheme.brand
    Column(Modifier.fillMaxWidth().background(brand.hero)) {
        if (onBack != null) HoTopAppBar("", onBack, onColor = true) else Spacer(Modifier.statusBarsPadding().height(Spacing.xxl))
        Column(Modifier.sideInsets().padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.xl)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.sm), contentAlignment = Alignment.Center) { picture() }
            Text(
                heading,
                style = MaterialTheme.typography.headlineMedium,
                color = brand.onHero,
                modifier = Modifier.padding(top = Spacing.lg).semantics { heading() },
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = brand.onHeroMuted, modifier = Modifier.padding(top = Spacing.xs))
            }
        }
    }
}

/** The usual hero picture: something on its way from one person to another. */
@Composable
fun HeroThread(sender: String, receiver: String, art: ItemArt, modifier: Modifier = Modifier) {
    HandoverThread(
        sender = ThreadPerson(sender),
        receiver = ThreadPerson(receiver, isMe = true),
        art = art,
        color = HandoverTheme.brand.onHero,
        ring = HandoverTheme.brand.onHero.copy(alpha = 0.25f),
        receiverRing = HandoverTheme.brand.onHero,
        // An illustration: the heading under it says what matters.
        modifier = modifier.clearAndSetSemantics {},
    )
}

/** An inline message announced by screen readers when it appears. */
@Composable
fun MessageBanner(message: String, modifier: Modifier = Modifier, isError: Boolean = true) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else HandoverTheme.statusColors.infoContainer
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else HandoverTheme.statusColors.onInfoContainer
    Surface(
        modifier = modifier.fillMaxWidth().announced(message),
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                if (isError) HoIcons.Error else HoIcons.Info,
                contentDescription = null,
                modifier = Modifier.size(Sizes.iconMd),
            )
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The actions that stay at the bottom of a screen, above the system navigation bar. */
@Composable
fun BottomActions(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .screenInsetsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            .padding(horizontal = Spacing.screen, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        content = content,
    )
}

/**
 * The large title of a wizard step with an optional line under it. With [announce], for a step
 * that replaces another one on the same screen, a screen reader says the title and moves to it.
 */
@Composable
fun StepTitle(text: String, modifier: Modifier = Modifier, subtitle: String? = null, centered: Boolean = false, announce: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().then(if (announce) Modifier.newStepHeading(text) else Modifier).semantics { heading() },
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = align,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
