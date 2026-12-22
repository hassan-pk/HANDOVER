package com.handover.feature.auth.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.popIn
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.ui.FormScreen
import com.handover.feature.auth.R

/** "Check your email", after sign-up or a password reset request, with [actions] under the [hint]. */
@Composable
internal fun CheckEmailScreen(message: String, hint: String, onBack: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    FormScreen(
        heading = stringResource(R.string.check_email_title),
        subtitle = message,
        onBack = onBack,
        hero = {
            val brand = HandoverTheme.brand
            Box(
                Modifier.popIn(rememberEntrance(), 0).size(96.dp).background(brand.onHero.copy(alpha = 0.18f), RoundedCornerShape(30.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(HoIcons.Mail, contentDescription = null, modifier = Modifier.size(48.dp), tint = brand.onHero)
            }
        },
    ) {
        Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        actions()
    }
}
