package com.handover.core.data.asset

import com.handover.core.model.Asset
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetSort

/** Applies [filter] to a list of assets. Pure, so that list behaviour is tested on the JVM. */
object AssetFiltering {

    fun apply(assets: List<Asset>, filter: AssetFilter): List<Asset> {
        val terms = filter.query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return assets
            .asSequence()
            .filter { filter.includeArchived || !it.isArchived }
            .filter { filter.status == null || it.status == filter.status }
            .filter { filter.category == null || it.category.equals(filter.category, ignoreCase = true) }
            .filter { filter.locationId == null || it.locationId == filter.locationId }
            .filter { asset -> terms.all { term -> asset.searchableText().contains(term) } }
            .sortedWith(comparator(filter.sort))
            .toList()
    }

    private fun Asset.searchableText(): String =
        listOfNotNull(name, assetTag, category, brand, model, serialNumber, holderName, locationName).joinToString(" ").lowercase()

    private fun comparator(sort: AssetSort): Comparator<Asset> = when (sort) {
        AssetSort.RecentlyUpdated -> compareByDescending<Asset> { it.updatedAt }.thenBy { it.name.lowercase() }
        AssetSort.Name -> compareBy<Asset> { it.name.lowercase() }.thenBy { it.assetTag.orEmpty() }
        // Assets created offline have no tag yet: they come last.
        AssetSort.AssetTag -> compareBy<Asset> { it.assetTag == null }.thenBy { it.assetTag?.lowercase() }.thenBy { it.name.lowercase() }
    }
}
