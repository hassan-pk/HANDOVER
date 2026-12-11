package com.handover.core.data.asset

import com.handover.core.model.Asset
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetFilter
import com.handover.core.model.AssetSort
import com.handover.core.model.AssetStatus
import com.handover.core.model.SyncState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class AssetFilteringTest {

    private fun asset(
        key: String,
        name: String,
        tag: String? = "AST-$key",
        status: AssetStatus = AssetStatus.Available,
        category: String = "Laptop",
        locationId: String? = null,
        holder: String? = null,
        serial: String? = null,
        updated: Long = 0,
        archived: Boolean = false,
    ) = Asset(
        key = key, id = key, organizationId = "o", assetTag = tag, name = name, category = category, brand = null, model = null,
        serialNumber = serial, description = null, condition = AssetCondition.Good, status = status, locationId = locationId,
        locationName = null, departmentId = null, departmentName = null, qrToken = null, createdAt = Instant.EPOCH,
        updatedAt = Instant.ofEpochSecond(updated), archivedAt = if (archived) Instant.EPOCH else null, holderName = holder,
        thumbnailPath = null, syncState = SyncState.Recorded, syncErrorCode = null,
    )

    private val assets = listOf(
        asset("1", "MacBook Pro", serial = "C02XYZ", holder = "Amina Yusuf", updated = 3),
        asset("2", "Dell Monitor", category = "Monitor", status = AssetStatus.Maintenance, locationId = "hq", updated = 2),
        asset("3", "Drill", category = "Tools", tag = null, updated = 1),
        asset("4", "Old laptop", archived = true, updated = 4),
    )

    private fun keys(filter: AssetFilter) = AssetFiltering.apply(assets, filter).map { it.key }

    @Test
    fun `archived assets are hidden unless asked for`() {
        assertEquals(listOf("1", "2", "3"), keys(AssetFilter()))
        assertEquals(listOf("4", "1", "2", "3"), keys(AssetFilter(includeArchived = true)))
    }

    @Test
    fun `search matches every word in name, tag, serial or holder, ignoring case`() {
        assertEquals(listOf("1"), keys(AssetFilter(query = "mac PRO")))
        assertEquals(listOf("1"), keys(AssetFilter(query = "c02x")))
        assertEquals(listOf("1"), keys(AssetFilter(query = "amina")))
        assertEquals(listOf("2"), keys(AssetFilter(query = "ast-2")))
        assertEquals(emptyList<String>(), keys(AssetFilter(query = "mac drill")))
    }

    @Test
    fun `filters combine`() {
        assertEquals(listOf("2"), keys(AssetFilter(status = AssetStatus.Maintenance)))
        assertEquals(listOf("3"), keys(AssetFilter(category = "tools")))
        assertEquals(listOf("2"), keys(AssetFilter(locationId = "hq", category = "Monitor")))
        assertEquals(emptyList<String>(), keys(AssetFilter(locationId = "hq", category = "Laptop")))
    }

    @Test
    fun `sorting by name, tag (untagged last) and recency`() {
        assertEquals(listOf("2", "3", "1"), keys(AssetFilter(sort = AssetSort.Name)))
        assertEquals(listOf("1", "2", "3"), keys(AssetFilter(sort = AssetSort.AssetTag)))
        assertEquals(listOf("1", "2", "3"), keys(AssetFilter(sort = AssetSort.RecentlyUpdated)))
    }
}
