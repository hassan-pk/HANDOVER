package com.handover.feature.assets

import com.handover.core.testing.data.FakeHandoverRepository
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import com.handover.core.common.result.Outcome
import com.handover.core.data.asset.AssetRepository
import com.handover.core.model.AssetDraft
import com.handover.core.model.AssetStatus
import com.handover.core.model.MemberRole
import com.handover.core.testing.MainDispatcherRule
import com.handover.core.testing.data.FakeAssetRepository
import com.handover.core.testing.data.FakeOrganizationRepository
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.membership
import com.handover.feature.assets.details.AssetDetailsViewModel
import com.handover.feature.assets.edit.AssetEditViewModel
import com.handover.feature.assets.label.AssetLabelExporter
import com.handover.feature.assets.label.LabelFormat
import com.handover.feature.assets.label.SharedFile
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Double taps on Save and on the details actions must not queue a command twice. */
@OptIn(ExperimentalCoroutinesApi::class)
class DuplicateSubmissionTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fake = FakeAssetRepository()
    private val organizations = FakeOrganizationRepository().apply { memberships.value = listOf(membership(role = MemberRole.Manager)) }

    /** Holds writes until released, like a slow disk or network. */
    private val release = CompletableDeferred<Unit>()
    private val slow = object : AssetRepository by fake {
        override suspend fun createAsset(draft: AssetDraft, photos: List<File>): Outcome<String> {
            release.await()
            return fake.createAsset(draft, photos)
        }

        override suspend fun updateAsset(key: String, draft: AssetDraft, status: AssetStatus?): Outcome<Unit> {
            release.await()
            return fake.updateAsset(key, draft, status)
        }

        override suspend fun archive(key: String): Outcome<Unit> {
            release.await()
            return fake.archive(key)
        }
    }

    private fun editViewModel(key: String? = null, repository: AssetRepository = slow) =
        AssetEditViewModel(SavedStateHandle(mapOf(AssetEditViewModel.ASSET_KEY_ARG to key)), repository, organizations).apply {
            name.setTextAndPlaceCursorAtEnd("Drill")
            category.setTextAndPlaceCursorAtEnd("Tools")
        }

    @Test
    fun aDoubleTapOnSaveWhileSavingCreatesOneAsset() {
        val vm = editViewModel()

        vm.save()
        vm.save()
        assertTrue(vm.uiState.value.isSaving)
        release.complete(Unit)

        assertEquals(1, fake.createCalls.size)
        assertEquals("new-asset", vm.uiState.value.savedKey)
    }

    @Test
    fun aTapAfterTheSaveFinishedButBeforeTheScreenLeftCreatesNoSecondAsset() {
        // The screen leaves on the next frame after savedKey is set; a tap can still land in between.
        val vm = editViewModel(repository = fake)

        vm.save()
        assertEquals("new-asset", vm.uiState.value.savedKey)
        vm.save()

        assertEquals(1, fake.createCalls.size)
    }

    @Test
    fun aDoubleTapOnSaveWhileEditingSendsOneUpdate() {
        fake.assets.value = listOf(asset("a1"))
        val vm = editViewModel(key = "a1")
        vm.name.setTextAndPlaceCursorAtEnd("Renamed")

        vm.save()
        vm.save()
        release.complete(Unit)
        vm.save()

        assertEquals(1, fake.updateCalls.size)
    }

    @Test
    fun aDoubleTapOnArchiveSendsOneCommand() = runTest {
        fake.assets.value = listOf(asset("a1"))
        val exporter = object : AssetLabelExporter {
            override suspend fun export(token: String, assetName: String, assetTag: String, format: LabelFormat) =
                SharedFile("content://x", format.mimeType)
        }
        val vm = AssetDetailsViewModel(SavedStateHandle(mapOf(AssetDetailsViewModel.ASSET_KEY_ARG to "a1")), slow, organizations, exporter, FakeHandoverRepository())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }

        vm.archive()
        vm.archive()
        assertTrue(vm.uiState.value.isWorking)
        release.complete(Unit)

        assertEquals(listOf("a1"), fake.archiveCalls)
    }
}
