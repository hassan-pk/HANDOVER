package com.handover.feature.onboarding

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.HeroThread
import com.handover.core.ui.asset.AssetPicture
import com.handover.core.ui.receipt.PrintedReceipt
import com.handover.core.ui.system.StatusBarIcons
import kotlinx.coroutines.launch

private enum class OnboardingPage(@param:StringRes val title: Int, @param:StringRes val body: Int) {
    Record(R.string.onboarding_record_title, R.string.onboarding_record_body),
    Scan(R.string.onboarding_scan_title, R.string.onboarding_scan_body),
    Confirm(R.string.onboarding_confirm_title, R.string.onboarding_confirm_body),
}

private val Pages = OnboardingPage.entries

@Composable
fun OnboardingRoute(viewModel: OnboardingViewModel = hiltViewModel()) {
    OnboardingScreen(onFinish = viewModel::complete)
}

/** Three pages on the brand colour, each acting out what it says. */
@Composable
fun OnboardingScreen(onFinish: () -> Unit, modifier: Modifier = Modifier, startPage: Int = 0) {
    val pagerState = rememberPagerState(initialPage = startPage) { Pages.size }
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == Pages.lastIndex
    val brand = HandoverTheme.brand
    StatusBarIcons(light = true)
    Column(modifier.fillMaxSize().background(brand.hero).safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).heightIn(min = 52.dp), contentAlignment = Alignment.CenterEnd) {
            if (!isLastPage) HoButton(stringResource(R.string.onboarding_skip), onFinish, style = HoButtonStyle.Glass, fullWidth = false)
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
            // How far this page is from the middle, to let its picture trail its text.
            val offset = { pagerState.currentPage - index + pagerState.currentPageOffsetFraction }
            OnboardingPageContent(Pages[index], isShown = pagerState.settledPage == index, offset)
        }
        Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
            PageIndicator(count = Pages.size, current = pagerState.currentPage)
            HoButton(
                text = stringResource(if (isLastPage) R.string.onboarding_get_started else R.string.onboarding_next),
                onClick = {
                    if (isLastPage) onFinish() else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                },
                style = HoButtonStyle.Inverse,
            )
        }
    }
}

@Composable
private fun OnboardingPageContent(page: OnboardingPage, isShown: Boolean, offset: () -> Float) {
    val brand = HandoverTheme.brand
    val reduced = HandoverTheme.motion.reduced
    Column(
        // Scrolls when large text does not fit.
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.Bottom),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 280.dp)
                .graphicsLayer { if (!reduced) translationX = offset() * size.width * 0.35f }
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            when (page) {
                OnboardingPage.Record -> HeroThread("Sara", "Omar", ItemArt.Laptop)
                OnboardingPage.Scan -> ScanPicture(isShown)
                // Prints when its page arrives.
                OnboardingPage.Confirm -> if (isShown || reduced) {
                    PrintedReceipt(
                        title = stringResource(R.string.onboarding_receipt_title),
                        rows = listOf(
                            stringResource(R.string.onboarding_receipt_from) to "Sara Haddad",
                            stringResource(R.string.onboarding_receipt_to) to "Omar Said",
                            stringResource(R.string.onboarding_receipt_condition) to stringResource(R.string.onboarding_receipt_good),
                        ),
                        slot = lerp(brand.hero, Color.Black, 0.2f),
                    )
                }
            }
        }
        Text(
            stringResource(page.title),
            style = MaterialTheme.typography.headlineLarge,
            color = brand.onHero,
            modifier = Modifier.padding(top = Spacing.xl).semantics { heading() },
        )
        Text(stringResource(page.body), style = MaterialTheme.typography.bodyLarge, color = brand.onHeroMuted, modifier = Modifier.padding(bottom = Spacing.xl))
    }
}

/** An item in brackets that close around it, as the scanner does. */
@Composable
private fun ScanPicture(isShown: Boolean) {
    val motion = HandoverTheme.motion
    val snap by animateFloatAsState(if (isShown || motion.reduced) 1f else 0f, motion.liquid(), label = "brackets")
    Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
        AssetPicture(ItemArt.Camera, size = 168.dp)
        Canvas(Modifier.matchParentSize()) {
            val inset = 22.dp.toPx() * snap
            val arm = 44.dp.toPx()
            val r = 28.dp.toPx()
            val path = Path()
            for (dx in listOf(1, -1)) for (dy in listOf(1, -1)) {
                val x = if (dx > 0) inset else size.width - inset
                val y = if (dy > 0) inset else size.height - inset
                path.moveTo(x, y + dy * arm)
                path.lineTo(x, y + dy * r)
                path.quadraticTo(x, y, x + dx * r, y)
                path.lineTo(x + dx * arm, y)
            }
            drawPath(path, Color.White, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun PageIndicator(count: Int, current: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.onboarding_page_indicator, current + 1, count)
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        repeat(count) { index ->
            val width by animateDpAsState(if (index == current) 32.dp else 8.dp, HandoverTheme.motion.snappy(), label = "page")
            Box(Modifier.size(width.coerceAtLeast(8.dp), 8.dp).background(Color.White.copy(alpha = if (index == current) 1f else 0.4f), CircleShape))
        }
    }
}

@Preview
@Composable
private fun OnboardingPreview() = HandoverTheme { OnboardingScreen(onFinish = {}) }
