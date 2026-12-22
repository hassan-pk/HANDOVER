package com.handover.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.R
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.popIn
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing

/**
 * Full-area message for an empty list, with an optional call to action. [art] replaces the [icon].
 * Pass [scrolls] = false inside something that scrolls already, such as a LazyColumn item.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    art: ItemArt? = null,
    scrolls: Boolean = true,
) {
    val entrance = rememberEntrance()
    Column(
        modifier = (if (scrolls) modifier.fillMaxSize().verticalScroll(rememberScrollState()) else modifier.fillMaxWidth()).padding(Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .popIn(entrance, 0)
                .size(104.dp)
                .background(art?.ground ?: MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(32.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) {
                Image(art.vector, contentDescription = null, modifier = Modifier.size(76.dp))
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.riseIn(entrance, 1).padding(top = Spacing.sm).semantics { heading() },
        )
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.riseIn(entrance, 2),
        )
        if (actionLabel != null && onAction != null) {
            HoButton(actionLabel, onAction, fullWidth = false, modifier = Modifier.riseIn(entrance, 3).padding(top = Spacing.sm))
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.ds_loading)
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = loading }, strokeWidth = 3.dp)
    }
}

/**
 * Grey rows in the shape of the list that is loading, with a light that passes over them. One
 * "Loading" for a screen reader instead of eight empty rows.
 */
@Composable
fun ListSkeleton(modifier: Modifier = Modifier, rows: Int = 7) {
    val loading = stringResource(R.string.ds_loading)
    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.screen, vertical = Spacing.md).shimmer()
            .clearAndSetSemantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
    ) {
        val block = MaterialTheme.colorScheme.surfaceVariant
        repeat(rows) { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(58.dp).background(block, RoundedCornerShape(17.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.fillMaxWidth(if (row % 2 == 0) 0.62f else 0.5f).height(15.dp).background(block, RoundedCornerShape(6.dp)))
                    Box(Modifier.fillMaxWidth(0.4f).height(12.dp).background(block, RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}

/** A soft light sweeping over the content; nothing moves with reduced motion. */
@Composable
fun Modifier.shimmer(): Modifier {
    if (HandoverTheme.motion.reduced) return this
    val sweep by rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(SHIMMER_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    return graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val x = sweep * size.width
        val band = size.width * 0.35f
        drawRect(
            Brush.linearGradient(
                listOf(Color.Black, Color.Black.copy(alpha = 0.45f), Color.Black),
                start = Offset(x - band, 0f),
                end = Offset(x + band, band * 0.5f),
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

private const val SHIMMER_MILLIS = 1300

@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String = stringResource(R.string.ds_try_again),
) = EmptyState(
    icon = Icons.Outlined.ErrorOutline,
    title = stringResource(R.string.ds_error_title),
    message = message,
    modifier = modifier,
    actionLabel = retryLabel,
    onAction = onRetry,
)
