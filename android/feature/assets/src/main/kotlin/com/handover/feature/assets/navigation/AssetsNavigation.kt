package com.handover.feature.assets.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.handover.core.ui.system.ProvideScreenScope
import com.handover.feature.assets.details.AssetDetailsRoute
import com.handover.feature.assets.edit.AssetEditRoute
import kotlinx.serialization.Serializable

/**
 * An asset's details. [assetKey] is the asset's local key or its server id (a scanned QR code
 * resolves to the server id). Property names match the ViewModels' argument keys.
 */
@Serializable
data class AssetDetailsRoute(val assetKey: String)

/** Add an asset (no [assetKey]) or edit one. */
@Serializable
data class AssetEditRoute(val assetKey: String? = null)

/**
 * [onHandOver] and [onReturn] start the handover wizard for the asset (M4). [onRespond] inspects and
 * answers a handover of it, [onOpenHandover] opens one (a receipt); both get the handover's key.
 */
fun NavGraphBuilder.assetDetailsScreen(
    onBack: () -> Unit,
    onEdit: (assetKey: String) -> Unit,
    onHandOver: (assetKey: String) -> Unit,
    onReturn: (assetKey: String) -> Unit,
    onRespond: (handoverKey: String) -> Unit = {},
    onOpenHandover: (handoverKey: String) -> Unit = {},
) {
    composable<AssetDetailsRoute> {
        ProvideScreenScope(this) {
            AssetDetailsRoute(
                onBack = onBack, onEdit = onEdit, onHandOver = onHandOver, onReturn = onReturn,
                onRespond = onRespond, onOpenHandover = onOpenHandover,
            )
        }
    }
}

/** [onSaved] receives the asset's key and whether it was just created. */
fun NavGraphBuilder.assetEditScreen(onBack: () -> Unit, onSaved: (assetKey: String, isNew: Boolean) -> Unit) {
    composable<AssetEditRoute> { AssetEditRoute(onBack = onBack, onSaved = onSaved) }
}
