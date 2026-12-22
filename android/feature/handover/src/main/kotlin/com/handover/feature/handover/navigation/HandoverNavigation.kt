package com.handover.feature.handover.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.model.HandoverIntent
import com.handover.feature.handover.create.CreateHandoverRoute
import com.handover.feature.handover.details.HandoverDetailsRoute
import com.handover.feature.handover.respond.RespondRoute
import com.handover.feature.handover.success.HandoverSuccessRoute
import kotlinx.serialization.Serializable

// Property names match the ViewModels' argument keys.

/**
 * The create wizard. [assetKey] preselects the asset (from its details or a scan); [intent] is a
 * [HandoverIntent] name; [draftId] reopens a saved draft ("Edit and resubmit").
 */
@Serializable
data class CreateHandoverRoute(
    val assetKey: String? = null,
    val intent: String = HandoverIntent.HandOver.name,
    val draftId: String? = null,
)

/** A handover's record. [handoverKey] is its local key or its server id (links, notifications). */
@Serializable
data class HandoverDetailsRoute(val handoverKey: String)

/** The receiver's inspection and answer. */
@Serializable
data class RespondHandoverRoute(val handoverKey: String)

/** After confirming: follows the record until the server has it. */
@Serializable
data class HandoverSuccessRoute(val handoverKey: String, val isResponse: Boolean = false)

/** [onAddAsset] replaces the wizard by the "Add asset" form when there is nothing to hand over yet. */
fun NavGraphBuilder.createHandoverScreen(onClose: () -> Unit, onSubmitted: (handoverKey: String) -> Unit, onAddAsset: (() -> Unit)? = null) {
    composable<CreateHandoverRoute> { CreateHandoverRoute(onClose = onClose, onSubmitted = onSubmitted, onAddAsset = onAddAsset) }
}

fun NavGraphBuilder.handoverDetailsScreen(
    onBack: () -> Unit,
    onRespond: (handoverKey: String) -> Unit,
    onResubmit: (draftId: String) -> Unit,
) {
    composable<HandoverDetailsRoute> { HandoverDetailsRoute(onBack = onBack, onRespond = onRespond, onResubmit = onResubmit) }
}

fun NavGraphBuilder.respondHandoverScreen(onBack: () -> Unit, onDone: (handoverKey: String) -> Unit) {
    composable<RespondHandoverRoute> { RespondRoute(onBack = onBack, onDone = onDone) }
}

fun NavGraphBuilder.handoverSuccessScreen(
    onDone: () -> Unit,
    onViewHandover: (handoverKey: String) -> Unit,
    onResubmit: (draftId: String) -> Unit,
) {
    composable<HandoverSuccessRoute> { HandoverSuccessRoute(onDone = onDone, onViewHandover = onViewHandover, onResubmit = onResubmit) }
}
