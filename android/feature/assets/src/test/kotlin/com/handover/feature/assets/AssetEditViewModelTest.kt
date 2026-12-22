package com.handover.feature.assets

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.result.RuleCode
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetPhoto
import com.handover.core.model.AssetStatus
import com.handover.core.model.MemberRole
import com.handover.core.model.SyncState
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.membership
import com.handover.feature.assets.edit.AssetEditViewModel
import com.handover.feature.assets.edit.FieldError
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AssetEditViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val assets = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository().apply {
        memberships.value = listOf(membership(role = MemberRole.Manager))
    }

    private fun viewModel(key: String? = null) =
        AssetEditViewModel(SavedStateHandle(mapOf(AssetEditViewModel.ASSET_KEY_ARG to key)), assets, organizations)

    @Test
    fun `required fields and lengths are checked before saving`() {
        val vm = viewModel()
        vm.save()
        assertEquals(FieldError.Required, vm.uiState.value.errors.name)
        assertEquals(FieldError.Required, vm.uiState.value.errors.category)
        assertNull(vm.uiState.value.errors.assetTag) // optional when adding
        assertTrue(assets.createCalls.isEmpty())

        vm.name.setTextAndPlaceCursorAtEnd("x".repeat(121))
        vm.category.setTextAndPlaceCursorAtEnd("Laptop")
        vm.assetTag.setTextAndPlaceCursorAtEnd("T".repeat(33))
        vm.save()
        assertEquals(FieldError.TooLong(120), vm.uiState.value.errors.name)
        assertEquals(FieldError.TooLong(32), vm.uiState.value.errors.assetTag)
        assertTrue(assets.createCalls.isEmpty())
    }

    @Test
    fun `a new asset is saved trimmed, with blank optional fields as null and its photos`() {
        val vm = viewModel()
        vm.name.setTextAndPlaceCursorAtEnd("  MacBook Pro ")
        vm.category.setTextAndPlaceCursorAtEnd("Laptop")
        vm.brand.setTextAndPlaceCursorAtEnd("   ")
        vm.onConditionChange(AssetCondition.New)
        vm.onPhotoAdded("/cache/a.jpg")
        vm.onPhotoAdded("/cache/b.jpg")
        // Choosing the second photo as cover puts it first.
        vm.onCoverSelected(vm.uiState.value.photos[1].id)

        vm.save()

        val (draft, photos) = assets.createCalls.single()
        assertEquals("MacBook Pro", draft.name)
        assertNull(draft.brand)
        assertNull(draft.assetTag)
        assertEquals(AssetCondition.New, draft.condition)
        assertEquals(listOf(File("/cache/b.jpg"), File("/cache/a.jpg")), photos)
        assertEquals("new-asset", vm.uiState.value.savedKey)
    }

    @Test
    fun `a rejected save shows the error and keeps the form`() {
        assets.createResult = Outcome.Failure(AppError.Rule(RuleCode.NotAuthorized))
        val vm = viewModel()
        vm.name.setTextAndPlaceCursorAtEnd("Drill")
        vm.category.setTextAndPlaceCursorAtEnd("Tools")
        vm.save()
        assertEquals(AppError.Rule(RuleCode.NotAuthorized), vm.uiState.value.error)
        assertNull(vm.uiState.value.savedKey)
    }

    @Test
    fun `editing loads the asset, requires its tag and saves only what changed`() {
        assets.assets.value = listOf(asset("a1", "MacBook", status = AssetStatus.Available))
        assets.photos.value = mapOf(
            "a1" to listOf(
                AssetPhoto("p1.jpg", "a1", "/files/p1.jpg", isPrimary = true, syncState = SyncState.Recorded),
                AssetPhoto("p2.jpg", "a1", "/files/p2.jpg", isPrimary = false, syncState = SyncState.Recorded),
            ),
        )
        val vm = viewModel("a1")
        assertEquals("MacBook", vm.name.text.toString())
        assertTrue(vm.uiState.value.isTagRequired)

        vm.assetTag.setTextAndPlaceCursorAtEnd("")
        vm.save()
        assertEquals(FieldError.Required, vm.uiState.value.errors.assetTag)

        vm.assetTag.setTextAndPlaceCursorAtEnd("LAP-1")
        vm.onStatusChange(AssetStatus.Maintenance)
        vm.onPhotoRemoved("p1.jpg")
        vm.onCoverSelected("p2.jpg")
        vm.onPhotoAdded("/cache/new.jpg")
        vm.save()

        val (key, draft, status) = assets.updateCalls.single()
        assertEquals("a1", key)
        assertEquals("LAP-1", draft.assetTag)
        assertEquals(AssetStatus.Maintenance, status)
        assertEquals(listOf("a1" to "p1.jpg"), assets.removedPhotos)
        assertEquals(listOf("a1" to File("/cache/new.jpg")), assets.addedPhotos)
        assertEquals(listOf("a1" to "p2.jpg"), assets.primaryPhotos)
        assertEquals("a1", vm.uiState.value.savedKey)
    }

    @Test
    fun `an assigned asset's status is locked`() {
        assets.assets.value = listOf(asset("a1", status = AssetStatus.Assigned))
        val vm = viewModel("a1")
        assertTrue(vm.uiState.value.isStatusLocked)
        vm.onStatusChange(AssetStatus.Lost)
        assertEquals(AssetStatus.Assigned, vm.uiState.value.status)
    }

    @Test
    fun `category suggestions match what was typed, prefixes first`() {
        val vm = viewModel()
        val all = listOf("Tablet", "Laptop", "Lab equipment")
        assertEquals(listOf("Lab equipment", "Tablet"), vm.suggestions("ab", all).sortedBy { it })
        assertEquals(listOf("Laptop", "Lab equipment"), vm.suggestions("la", all))
        assertEquals(emptyList<String>(), vm.suggestions("laptop", listOf("Laptop")))
    }

    @Test
    fun `members cannot save`() {
        organizations.memberships.value = listOf(membership(role = MemberRole.Member))
        val vm = viewModel()
        vm.name.setTextAndPlaceCursorAtEnd("Drill")
        vm.category.setTextAndPlaceCursorAtEnd("Tools")
        vm.save()
        assertTrue(assets.createCalls.isEmpty())
    }

    /** Types into a field the way the keyboard does: the edit is applied, then observers hear of it. */
    private fun androidx.compose.foundation.text.input.TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun `an unfinished form survives when Android ends the app`() {
        val photo = File.createTempFile("photo", ".jpg").apply { deleteOnExit() }
        val saved = SavedStateHandle()
        val before = AssetEditViewModel(saved, assets, organizations)
        assertFalse(before.uiState.value.hasChanges)
        before.name.type("Hilti TE 30")
        before.onConditionChange(AssetCondition.Fair)
        before.onLocationChange("loc-1")
        before.onPhotoAdded(photo.path)
        before.onPhotoAdded("/cache/cleared-by-the-system.jpg")
        assertTrue(before.uiState.value.hasChanges)

        val after = AssetEditViewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }), assets, organizations)

        assertEquals("Hilti TE 30", after.name.text.toString())
        val state = after.uiState.value
        assertEquals(AssetCondition.Fair, state.condition)
        assertEquals("loc-1", state.locationId)
        assertEquals(listOf(photo.path), state.photos.map { it.path })
        assertTrue(state.hasChanges)
    }

    @Test
    fun `an edited asset keeps the changes too, and undoing them leaves nothing to lose`() {
        assets.assets.value = listOf(asset("a1", "MacBook"))
        val saved = SavedStateHandle(mapOf(AssetEditViewModel.ASSET_KEY_ARG to "a1"))
        val before = AssetEditViewModel(saved, assets, organizations)
        assertFalse(before.uiState.value.hasChanges)
        before.name.type("MacBook Air")

        val after = AssetEditViewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }), assets, organizations)
        assertEquals("MacBook Air", after.name.text.toString())
        assertTrue(after.uiState.value.hasChanges)

        after.name.type("MacBook")
        assertFalse(after.uiState.value.hasChanges)
    }

    @Test
    fun `a restored form changes only what the person changed`() {
        assets.assets.value = listOf(asset("a1", "MacBook").copy(condition = AssetCondition.Good))
        val saved = SavedStateHandle(mapOf(AssetEditViewModel.ASSET_KEY_ARG to "a1"))
        AssetEditViewModel(saved, assets, organizations).name.type("MacBook Air")

        // In the meantime someone recorded damage, sent it to repair and added a photo.
        assets.assets.value = listOf(asset("a1", "MacBook").copy(condition = AssetCondition.Damaged, status = AssetStatus.Maintenance))
        assets.photos.value = mapOf("a1" to listOf(AssetPhoto("new.jpg", "a1", null, isPrimary = true, syncState = SyncState.Recorded)))
        val after = AssetEditViewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }), assets, organizations)
        after.save()

        val (_, draft, status) = assets.updateCalls.single()
        assertEquals("MacBook Air", draft.name)
        assertEquals("the form had opened with Good, so it is not a change", draft.condition, assets.openedWith.single().condition)
        assertEquals("MacBook", assets.openedWith.single().name)
        assertNull(status)
        assertTrue(assets.removedPhotos.isEmpty())
    }

    @Test
    fun `typing clears the error of the edited field only`() {
        val vm = viewModel()
        vm.save()
        assertEquals(FieldError.Required, vm.uiState.value.errors.name)
        assertEquals(FieldError.Required, vm.uiState.value.errors.category)

        vm.name.type("L")
        assertNull(vm.uiState.value.errors.name)
        assertEquals(FieldError.Required, vm.uiState.value.errors.category)

        vm.category.type("L")
        assertNull(vm.uiState.value.errors.category)
    }
}
