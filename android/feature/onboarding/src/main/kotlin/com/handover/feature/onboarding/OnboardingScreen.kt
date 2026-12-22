package com.handover.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.ui.receipt.PrintedReceipt
import com.handover.core.ui.system.StatusBarIcons
import com.handover.core.ui.thread.HandoverThread
import com.handover.core.ui.thread.ThreadPerson
import kotlinx.coroutines.launch

private enum class OnboardingPage(@param:StringRes val title: Int, @param:StringRes val body: Int) {
    Record(R.string.onboarding_record_title, R.string.onboarding_record_body),
    Scan(R.string.onboarding_scan_title, R.string.onboarding_scan_body),
    Confirm(R.string.onboarding_confirm_title, R.string.onboarding_confirm_body),
}

private val Pages = OnboardingPage.entries

/** [onGetStarted] tells that the user went through to the end, rather than skipping. */
@Composable
fun OnboardingRoute(onGetStarted: () -> Unit = {}, viewModel: OnboardingViewModel = hiltViewModel()) {
    OnboardingScreen(
        onSkip = viewModel::complete,
        onGetStarted = {
            onGetStarted()
            viewModel.complete()
        },
    )
}

/** Three pages on the brand colour, each acting out what it says. */
@Composable
fun OnboardingScreen(onSkip: () -> Unit, onGetStarted: () -> Unit, modifier: Modifier = Modifier, startPage: Int = 0) {
    val pagerState = rememberPagerState(initialPage = startPage) { Pages.size }
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == Pages.lastIndex
    val brand = HandoverTheme.brand
    val reduced = HandoverTheme.motion.reduced
    fun turnTo(page: Int) {
        scope.launch { if (reduced) pagerState.scrollToPage(page) else pagerState.animateScrollToPage(page) }
    }
    BackHandler(enabled = pagerState.currentPage > 0) { turnTo(pagerState.currentPage - 1) }
    StatusBarIcons(light = true, wholeScreen = true)
    Column(modifier.fillMaxSize().background(brand.hero).safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.sm).heightIn(min = 54.dp), contentAlignment = Alignment.CenterEnd) {
            if (!isLastPage) HoButton(stringResource(R.string.onboarding_skip), onSkip, style = HoButtonStyle.Glass, fullWidth = false)
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { index ->
            // How far this page is from the middle, to let its picture trail its text.
            val offset = { pagerState.currentPage - index + pagerState.currentPageOffsetFraction }
            OnboardingPageContent(Pages[index], isShown = pagerState.settledPage == index, offset)
        }
        Column(
            Modifier.padding(horizontal = Spacing.screen).padding(top = Spacing.md, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            PageIndicator(count = Pages.size, current = pagerState.currentPage)
            HoButton(
                text = stringResource(if (isLastPage) R.string.onboarding_get_started else R.string.onboarding_next),
                onClick = { if (isLastPage) onGetStarted() else turnTo(pagerState.currentPage + 1) },
                style = HoButtonStyle.Inverse,
            )
        }
    }
}

/** The picture in the middle of the free space, the words under it. Scrolls when large text does not fit. */
@Composable
private fun OnboardingPageContent(page: OnboardingPage, isShown: Boolean, offset: () -> Float) {
    val brand = HandoverTheme.brand
    val reduced = HandoverTheme.motion.reduced
    // Words need the room more than the picture does.
    val small = isLargeText()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = Spacing.screen)) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { if (!reduced) translationX = offset() * size.width * 0.35f }
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(if (small) 200.dp else 340.dp).background(Color.White.copy(alpha = 0.07f), CircleShape))
                when (page) {
                    OnboardingPage.Record -> HandoverThread(
                        sender = ThreadPerson(SENDER),
                        receiver = ThreadPerson(RECEIVER, isMe = true),
                        art = ItemArt.Laptop,
                        color = brand.onHero,
                        ring = brand.onHero.copy(alpha = 0.25f),
                        receiverRing = brand.onHero,
                        avatarSize = if (small) 64.dp else 88.dp,
                    )
                    OnboardingPage.Scan -> ScanPicture(isShown, side = if (small) 170.dp else 280.dp)
                    // Prints when its page arrives.
                    OnboardingPage.Confirm -> if (isShown || reduced) {
                        PrintedReceipt(
                            title = stringResource(R.string.onboarding_receipt_title),
                            rows = listOf(
                                stringResource(R.string.onboarding_receipt_from) to SENDER,
                                stringResource(R.string.onboarding_receipt_to) to RECEIVER,
                                stringResource(R.string.onboarding_receipt_condition) to stringResource(R.string.onboarding_receipt_good),
                            ),
                            slot = lerp(brand.hero, Color.Black, 0.2f),
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(page.title),
                style = MaterialTheme.typography.headlineLarge,
                color = brand.onHero,
                modifier = Modifier.padding(top = Spacing.xl).semantics { heading() },
            )
            Text(
                stringResource(page.body),
                style = MaterialTheme.typography.bodyLarge,
                color = brand.onHeroMuted,
                modifier = Modifier.padding(vertical = Spacing.md),
            )
        }
    }
}

/** An asset's printed label in brackets that close around it, as in the scanner. */
@Composable
private fun ScanPicture(isShown: Boolean, side: Dp) {
    val motion = HandoverTheme.motion
    val snap by animateFloatAsState(if (isShown || motion.reduced) 1f else 0f, motion.liquid(), label = "brackets")
    Box(Modifier.size(side).rotate(-4f), contentAlignment = Alignment.Center) {
        Column(
            Modifier.background(Color.White, RoundedCornerShape(side * 0.06f)).padding(side * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(side * 0.03f),
        ) {
            Canvas(Modifier.size(side * 0.5f)) {
                val module = size.width / LABEL_QR.size
                LABEL_QR.forEachIndexed { y, row ->
                    row.forEachIndexed { x, dot ->
                        // A hair larger than its cell, so that no seams show between neighbours.
                        if (dot == '#') drawRect(LABEL_INK, Offset(x * module, y * module), Size(module + 0.5f, module + 0.5f))
                    }
                }
            }
            // Printed on the label, so it does not grow with the text size.
            val fontSize = with(LocalDensity.current) { (side * 0.07f).toSp() }
            Text(LABEL_TAG, style = MaterialTheme.typography.titleSmall.copy(fontSize = fontSize, lineHeight = fontSize * 1.2f), color = LABEL_INK)
        }
        Canvas(Modifier.matchParentSize()) {
            val inset = size.width * 0.08f * snap
            val arm = size.width * 0.17f
            val r = size.width * 0.1f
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

private const val SENDER = "Sara Rehman"
private const val RECEIVER = "Omar Khan"
private const val LABEL_TAG = "AST-0098"
private val LABEL_INK = Color(0xFF0C1633)

/** A real QR code of [LABEL_TAG]. */
private val LABEL_QR = listOf(
    "#######...###.#######",
    "#.....#..#.##.#.....#",
    "#.###.#.#####.#.###.#",
    "#.###.#.###...#.###.#",
    "#.###.#.#..##.#.###.#",
    "#.....#.###.#.#.....#",
    "#######.#.#.#.#######",
    "........#.###........",
    "#.#####..#..#.#####..",
    "#..##....#..#..#....#",
    "#.##..#..#.#.#..#..##",
    "..####.#.......##..#.",
    ".##..#####.#.#..#.###",
    "........#..#####.###.",
    "#######..##.#.##..#..",
    "#.....#.#.######..#..",
    "#.###.#.#...#..##.##.",
    "#.###.#.##..#..##.#..",
    "#.###.#.##.#.#..#.#..",
    "#.....#...#....#..#.#",
    "#######.####.#..#.#..",
)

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
private fun OnboardingPreview() = HandoverTheme { OnboardingScreen(onSkip = {}, onGetStarted = {}) }
