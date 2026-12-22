package com.handover.feature.handover.robolectric

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.motion.HandoverMotion
import com.handover.core.designsystem.motion.LocalHandoverMotion
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.AckDecision
import com.handover.core.model.AssetCondition
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.HandoverAccessory
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.Location
import com.handover.core.model.MemberRole
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.model.TeamMember
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.ui.ScreenTest
import com.handover.core.ui.FadeAboveActions
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.accessory.AccessoryVerification
import com.handover.core.ui.discrepancy.DiscrepancyDraft
import com.handover.feature.handover.create.CreateHandoverScreen
import com.handover.feature.handover.create.CreateHandoverUiState
import com.handover.feature.handover.create.UnfinishedDraft
import com.handover.feature.handover.create.WizardActions
import com.handover.feature.handover.create.WizardForm
import com.handover.feature.handover.create.WizardStep
import com.handover.feature.handover.respond.InspectionForm
import com.handover.feature.handover.respond.RespondActions
import com.handover.feature.handover.respond.RespondScreen
import com.handover.feature.handover.respond.RespondStep
import com.handover.feature.handover.respond.RespondUiState
import com.handover.feature.handover.success.HandoverSuccessScreen
import com.handover.feature.handover.success.HandoverSuccessUiState
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val SMALL = "w360dp-h640dp-xhdpi"
private const val NARROW = "w320dp-h640dp-xhdpi"

/** Handing over, answering and the page after it: small phones, the special cases, and what the controls do. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class AnswerScreensRobolectricTest : ScreenTest() {

    private val me = "member-omar"
    private val now: Instant = Instant.parse("2026-12-22T10:37:00Z")
    private val settings = HandoverSettings(me, MemberRole.Manager, "org-1", allowPeerTransfers = true, requireSignature = true)
    private val macBook = handover("h1", createdAt = now).copy(
        assetName = "MacBook Pro 14", senderName = "Sara Haddad", receiverName = "Omar Said", receiverMemberId = me,
    )
    private val sent = HandoverAcknowledgement(PartyRole.Sender, "member-sara", "Sara Haddad", AckDecision.Confirmed, AssetCondition.Good, null, "s/1.png", now)
    private val received = sent.copy(party = PartyRole.Receiver, memberId = me, memberName = "Omar Said")
    private val accessories = listOf(
        HandoverAccessory("a1", "Charger", 1, presentAtSend = true, presentAtReceipt = null),
        HandoverAccessory("a2", "USB-C cable", 2, presentAtSend = true, presentAtReceipt = null),
        HandoverAccessory("a3", "Sleeve", 1, presentAtSend = true, presentAtReceipt = null),
    )
    private val waiting = HandoverDetails(macBook, accessories, listOf(sent), emptyList(), emptyList())
    private val checks = accessories.map { AccessoryVerification(AccessoryItem(it.id, it.name, it.quantity, true), true, it.quantity) }

    /** The real slider and springs: [draw] asks for reduced motion, which replaces the slider by a button. */
    @Composable
    private fun Moving(content: @Composable () -> Unit) = CompositionLocalProvider(LocalHandoverMotion provides HandoverMotion.Standard, content = content)

    /** The page as a test left it, next to the pictures of [draw]. */
    private fun picture(name: String) {
        compose.waitForIdle()
        save(name)
    }

    private fun save(name: String) {
        val file = File("build/outputs/screens", "$name.png").apply { parentFile?.mkdirs() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ── Wizard ───────────────────────────────────────────────────────────────

    private val drill = asset("d1", name = "Hilti TE 30", category = "Power tool", assetTag = "TL-0007")
    private val daniel = TeamMember("m-daniel", "Daniel Meyer", MemberRole.Member, "Site team", "Foreman", null)
    private val wizard = CreateHandoverUiState(
        isLoading = false,
        form = WizardForm("d", HandoverIntent.HandOver, "d1", step = WizardStep.Receiver, condition = AssetCondition.Good),
        asset = drill, assetCandidates = listOf(drill), eligibility = HandoverEligibility.Allowed(HandoverType.Issue), receivers = listOf(daniel),
        settings = settings, myName = "Omar Said",
    )

    @Test
    fun aSearchWithoutAMatchDoesNotCrash() = draw("wizard-receiver-no-match") {
        CreateHandoverScreen(wizard.copy(receiverQuery = "zzz"), WizardActions())
    }

    @Test
    fun aReturnWithoutAnotherManagerSaysSo() = draw("wizard-receiver-no-manager") {
        CreateHandoverScreen(wizard.copy(eligibility = HandoverEligibility.Allowed(HandoverType.Return), receivers = emptyList()), WizardActions())
    }

    @Test
    @Config(qualifiers = NARROW)
    fun anOrganizationOfOneHasNobodyToHandItTo() = draw("wizard-receiver-alone") {
        CreateHandoverScreen(wizard.copy(receivers = emptyList()), WizardActions())
    }

    @Test
    fun whileThePeopleLoadNobodyIsNotClaimed() {
        compose.setContent {
            HandoverTheme(reduceMotion = true) { CreateHandoverScreen(wizard.copy(receivers = emptyList(), receiversLoading = true), WizardActions()) }
        }
        compose.onNodeWithText("Nobody to hand it to").assertDoesNotExist()
    }

    @Test
    fun theLocationIsAboveThePeople() = draw("wizard-receiver-location") {
        CreateHandoverScreen(wizard.copy(locations = listOf(Location("l1", "org-1", "Berlin office"), Location("l2", "org-1", "Main warehouse"))), WizardActions())
    }

    private val empty = wizard.copy(asset = null, assetCandidates = emptyList(), eligibility = null, form = WizardForm("d", HandoverIntent.HandOver))

    @Test
    fun withoutAssetsAManagerIsOfferedToAddOne() {
        var added = 0
        draw("wizard-no-assets") { CreateHandoverScreen(empty, WizardActions(onAddAsset = { added++ })) }
        compose.onNodeWithText("Add an asset").performClick()
        assertEquals(1, added)
    }

    @Test
    fun withoutAssetsAMemberIsNotSentToAFormTheyMayNotUse() {
        compose.setContent {
            HandoverTheme(reduceMotion = true) {
                CreateHandoverScreen(empty.copy(settings = settings.copy(myRole = MemberRole.Member)), WizardActions(onAddAsset = {}))
            }
        }
        compose.onNodeWithText("No assets yet").assertIsDisplayed()
        compose.onNodeWithText("Add an asset").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = SMALL)
    fun anUnfinishedHandoverIsOffered() = draw("wizard-unfinished") {
        CreateHandoverScreen(empty.copy(assetCandidates = listOf(drill), unfinished = UnfinishedDraft("old", "MacBook Pro 14")), WizardActions())
    }

    private val review = wizard.copy(
        form = WizardForm("d", HandoverIntent.HandOver, "d1", "m-daniel", condition = AssetCondition.Good, step = WizardStep.Review),
    )

    @Test
    @Config(qualifiers = NARROW)
    fun reviewOnANarrowPhone() = draw("wizard-review-320") { CreateHandoverScreen(review, WizardActions()) }

    @Test
    fun aTypedNameSignsTheHandover() {
        val signatures = mutableListOf<ByteArray?>()
        compose.setContent { HandoverTheme(reduceMotion = true) { CreateHandoverScreen(review, WizardActions(onSubmit = { signatures += it })) } }
        compose.onNodeWithText("Type your name instead").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("   ")
        compose.onNodeWithText("Confirm handover").performClick()
        assertTrue("blanks are no signature", signatures.isEmpty())

        compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
        compose.onNodeWithText("Confirm handover").performClick()
        assertTrue(signatures.single()!!.isNotEmpty())
    }

    @Test
    fun anAccessoryThatIsTypedButNotAddedGoesAlong() {
        val lists = mutableListOf<List<AccessoryItem>>()
        var next = 0
        val inspecting = wizard.copy(form = wizard.form!!.copy(step = WizardStep.Inspection))
        compose.setContent {
            HandoverTheme(reduceMotion = true) { CreateHandoverScreen(inspecting, WizardActions(onAccessoriesChange = { lists += it }, onNext = { next++ })) }
        }
        compose.onNodeWithText("Accessory").performScrollTo().performTextInput("Case")
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("Case"), lists.single().map { it.name })
        assertEquals(1, next)
    }

    // ── Answer ───────────────────────────────────────────────────────────────

    private fun answer(form: InspectionForm) = RespondUiState(isLoading = false, details = waiting, settings = settings, form = form)

    private val inspecting = InspectionForm(AssetCondition.Good, checks)
    private val deciding = inspecting.copy(step = RespondStep.Decide)

    private val problems = inspecting.copy(
        condition = AssetCondition.Damaged,
        checks = checks.map { if (it.sent.id == "a1") it else it.copy(received = it.sent.quantity > 1, receivedQuantity = it.sent.quantity - 1) },
    )

    @Test
    @Config(qualifiers = "w360dp-h1300dp-xhdpi")
    fun inspectWithProblems() = draw("respond-inspect-problems") { RespondScreen(answer(problems), RespondActions()) }

    @Test
    @Config(qualifiers = "w320dp-h1500dp-xhdpi")
    fun inspectWithTheProblemFormOpen() {
        draw("respond-inspect-form") {
            RespondScreen(answer(inspecting.copy(discrepancies = listOf(DiscrepancyDraft("1", DiscrepancyType.WrongItem, "This is the 13 inch model")))), RespondActions())
        }
        compose.onNodeWithText("Report another problem").performScrollTo().performClick()
        compose.onNodeWithText("Damage").performScrollTo().performClick()
        picture("respond-inspect-form-open")
    }

    @Test
    @Config(qualifiers = SMALL)
    fun decideOnASmallPhone() = draw("respond-decide-360x640") { Moving { RespondScreen(answer(deciding), RespondActions()) } }

    @Test
    @Config(qualifiers = NARROW)
    fun decideOnANarrowPhone() = draw("respond-decide-320") {
        Moving { RespondScreen(answer(problems.copy(step = RespondStep.Decide)).copy(settings = settings.copy(requireSignature = false)), RespondActions()) }
    }

    @Test
    @Config(qualifiers = SMALL)
    fun typingANameIsOfferedClearOfTheFadeOnASmallPhone() {
        compose.setContent { HandoverTheme(reduceMotion = false) { RespondScreen(answer(deciding), RespondActions()) } }
        compose.waitForIdle()
        val link = compose.onNodeWithText("Type your name instead", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val bar = compose.onNodeWithText("Sign or type your name to accept", useUnmergedTree = true).getUnclippedBoundsInRoot()
        // The bar starts 12 dp above its first words.
        assertTrue("$link above $bar", link.bottom <= bar.top - 12.dp - FadeAboveActions)
    }

    @Test
    @Config(qualifiers = SMALL)
    fun signingOnASmallPhone() {
        compose.setContent { HandoverTheme(reduceMotion = true) { RespondScreen(answer(deciding), RespondActions()) } }
        val pad = compose.onNodeWithContentDescription("Signature pad. Draw your signature with your finger or a stylus.")
        // The first tap brings the pad into view when it is partly hidden; then it can be signed.
        pad.performTouchInput { click(topCenter + Offset(0f, 8f)) }
        compose.waitForIdle()
        pad.performTouchInput { swipe(centerLeft + Offset(20f, 0f), centerRight - Offset(20f, 0f)) }
        picture("respond-decide-360x640-signed")
        compose.onNodeWithText("Accept").assertIsEnabled()
    }

    @Test
    fun decide() = draw("respond-decide-412") {
        Moving { RespondScreen(answer(deciding).copy(settings = settings.copy(requireSignature = false)), RespondActions()) }
    }

    @Test
    fun aProblemThatIsTypedButNotAddedGoesAlong() {
        val added = mutableListOf<DiscrepancyDraft>()
        var next = 0
        compose.setContent {
            HandoverTheme(reduceMotion = true) { RespondScreen(answer(inspecting), RespondActions(onAddDiscrepancy = { added += it }, onNext = { next++ })) }
        }
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        compose.onNodeWithText("Damage").performScrollTo().performClick()
        // Chosen but not described: stay, and say what is missing.
        compose.onNodeWithText("Continue").performClick()
        assertEquals(0, next)
        compose.onNodeWithText("Write a few words about it.").assertExists()
        picture("respond-inspect-incomplete")

        compose.onNodeWithText("Describe what you see").performScrollTo().performTextInput("Crack on the case")
        compose.onNodeWithText("Continue").performClick()
        assertEquals("Crack on the case", added.single().description)
        assertEquals(1, next)
    }

    @Test
    fun leavingKeepsAProblemThatIsTypedButNotAdded() {
        val added = mutableListOf<DiscrepancyDraft>()
        var left = 0
        compose.setContent {
            HandoverTheme(reduceMotion = true) { RespondScreen(answer(inspecting), RespondActions(onAddDiscrepancy = { added += it }, onBack = { left++ })) }
        }
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        compose.onNodeWithText("Other").performScrollTo().performClick()
        compose.onNodeWithText("Describe what you see").performScrollTo().performTextInput("Smells of smoke")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals("Smells of smoke", added.single().description)
        assertEquals(1, left)
    }

    @Test
    fun aTypedNameAccepts() {
        val signatures = mutableListOf<ByteArray?>()
        draw("respond-decide-typed") { RespondScreen(answer(deciding), RespondActions(onAccept = { signatures += it })) }
        compose.onNodeWithText("Type your name instead").performScrollTo().performClick()
        compose.onNodeWithText("Accept").performClick()
        assertTrue(signatures.isEmpty())
        compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
        picture("respond-decide-typed-large-text-filled")
        compose.onNodeWithText("Accept").performClick()
        assertTrue(signatures.single()!!.isNotEmpty())
    }

    @Test
    fun rejectSaysWhatIsMissing() {
        compose.setContent { HandoverTheme(reduceMotion = true) { RespondScreen(answer(deciding), RespondActions()) } }
        compose.onNodeWithText("Reject and say why").performClick()
        compose.onNodeWithText("Write a reason to reject.").assertIsDisplayed()
    }

    // ── After it ─────────────────────────────────────────────────────────────

    private val mine = macBook.copy(senderMemberId = me, senderName = "Omar Said", receiverMemberId = "x", receiverName = "Daniel Meyer")

    @Composable
    private fun After(details: HandoverDetails, isResponse: Boolean, onDiscard: () -> Unit = {}) =
        HandoverSuccessScreen(HandoverSuccessUiState(isLoading = false, details = details, myMemberId = me, isResponse = isResponse), {}, {}, {}, {}, onDiscard)

    @Test
    fun aHandoverThatIsNotSentSaysSo() {
        draw("success-saved-handover") { After(waiting.copy(handover = mine.copy(id = null, syncState = SyncState.Pending)), isResponse = false) }
        compose.onNodeWithText("Saved on this phone").assertExists()
        compose.onNodeWithText("Handover sent").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = NARROW)
    fun aRejectionThatIsNotSentSaysSo() {
        val rejected = waiting.copy(handover = macBook.copy(syncState = SyncState.Pending), acknowledgements = listOf(sent, received.copy(decision = AckDecision.Rejected)))
        draw("success-saved-reject-320") { After(rejected, isResponse = true) }
        compose.onNodeWithText("Saved on this phone").assertExists()
        compose.onNodeWithText("Answer sent").assertDoesNotExist()
    }

    @Test
    fun theSenderSeesThatTheReceiverAccepted() = draw("success-they-accepted") {
        After(waiting.copy(handover = mine.copy(status = HandoverStatus.Completed, receiptNumber = "HO-2026-000214")), isResponse = false)
    }

    @Test
    fun theReceiptTakesOverWhenTheServerConfirms() {
        var details by mutableStateOf(waiting.copy(handover = macBook.copy(syncState = SyncState.Pending), acknowledgements = listOf(sent, received)))
        compose.setContent { HandoverTheme(reduceMotion = false) { After(details, isResponse = true) } }
        compose.waitForIdle()
        val headlineAt = compose.onNodeWithText("Saved on this phone").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithText("Not sent yet").assertExists()

        details = details.copy(handover = macBook.copy(status = HandoverStatus.Completed, receiptNumber = "HO-2026-000214"))
        compose.waitForIdle()
        compose.onNodeWithText("Receipt HO-2026-000214").assertExists()
        compose.onNodeWithText("Not sent yet").assertDoesNotExist()
        // Nothing on the page jumps when the item arrives.
        assertEquals(headlineAt, compose.onNodeWithText("It’s yours, on record").fetchSemanticsNode().boundsInRoot.top, 0.5f)
    }

    @Test
    @Config(qualifiers = NARROW)
    fun discardingARefusedHandoverAsksFirst() {
        var discarded = 0
        draw("success-refused-320") {
            After(waiting.copy(handover = mine.copy(id = null, syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")), isResponse = false, onDiscard = { discarded++ })
        }
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Discard this change?").assertIsDisplayed()
        assertEquals(0, discarded)
        compose.onNodeWithText("Keep").performClick()
        assertEquals(0, discarded)
    }

    // ── A signature counts only for what was signed ──────────────────────────

    private val removed = "Something changed after you signed, so your signature was removed. Please sign again."
    private val padName = "Signature pad. Draw your signature with your finger or a stylus."

    private fun typeName() {
        compose.onNodeWithText("Type your name instead").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
    }

    @Test
    fun changingTheHandoverRemovesTheSendersSignature() {
        var state by mutableStateOf(review.copy(receivers = listOf(daniel, daniel.copy(memberId = "m-lena", fullName = "Lena Fischer"))))
        compose.setContent { HandoverTheme(reduceMotion = true) { CreateHandoverScreen(state, WizardActions()) } }
        typeName()
        compose.onNodeWithText("Confirm handover").assertIsEnabled()

        // Going back to look keeps it.
        state = state.copy(form = state.form!!.copy(step = WizardStep.Receiver))
        compose.waitForIdle()
        state = state.copy(form = state.form!!.copy(step = WizardStep.Review))
        compose.onNodeWithText("Confirm handover").assertIsEnabled()

        state = state.copy(form = state.form!!.copy(step = WizardStep.Receiver, receiverMemberId = "m-lena"))
        compose.waitForIdle()
        state = state.copy(form = state.form!!.copy(step = WizardStep.Review))
        compose.onNodeWithText("Confirm handover").assertIsNotEnabled()
        compose.onNodeWithText(removed).performScrollTo().assertIsDisplayed()
        picture("wizard-review-signature-removed")

        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Omar Said")
        compose.onNodeWithText(removed).assertDoesNotExist()
        compose.onNodeWithText("Confirm handover").assertIsEnabled()
    }

    @Test
    fun changingTheAnswerRemovesTheReceiversSignature() {
        var state by mutableStateOf(answer(deciding))
        compose.setContent { HandoverTheme(reduceMotion = true) { RespondScreen(state, RespondActions()) } }
        compose.onNodeWithContentDescription(padName).performTouchInput { swipe(centerLeft + Offset(20f, 0f), centerRight - Offset(20f, 0f)) }
        compose.onNodeWithText("Accept").assertIsEnabled()

        state = answer(inspecting.copy(condition = AssetCondition.Poor))
        compose.waitForIdle()
        state = answer(deciding.copy(condition = AssetCondition.Poor))
        compose.onNodeWithText("Accept with problems").assertIsNotEnabled()
        compose.onNodeWithText(removed).assertIsDisplayed()
        picture("respond-signature-removed")
    }

    @Test
    fun aReasonWrittenAfterSigningIsNotCoveredByTheSignature() {
        val signatures = mutableListOf<ByteArray?>()
        var state by mutableStateOf(answer(deciding))
        compose.setContent {
            HandoverTheme(reduceMotion = true) {
                RespondScreen(state, RespondActions(onNotesChange = { state = answer(deciding.copy(notes = it)) }, onReject = { signatures += it }))
            }
        }
        typeName()
        compose.onNodeWithText("Reject and say why").performClick()
        compose.onNodeWithText("What is wrong?").performTextInput("Screen is cracked")
        // The hint has done its work, and the person is told about the signature.
        compose.onNodeWithText("Write a reason to reject.").assertDoesNotExist()
        compose.onNodeWithText("You can reject without one.", substring = true).assertExists()
        compose.onNodeWithText("Reject").performClick()
        assertEquals(listOf<ByteArray?>(null), signatures)
    }

    // ── Reaching the pad and seeing what went wrong ──────────────────────────

    @Test
    @Config(qualifiers = "w360dp-h560dp-xhdpi")
    fun aPadThatIsCutOffIsShownWhenTheStepOpens() {
        var state by mutableStateOf(answer(inspecting))
        compose.setContent { HandoverTheme(reduceMotion = true) { RespondScreen(state, RespondActions()) } }
        state = answer(deciding)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
        // The first stroke draws.
        compose.onNodeWithContentDescription(padName).performTouchInput { swipe(centerLeft + Offset(20f, 0f), centerRight - Offset(20f, 0f)) }
        picture("respond-decide-360x560-signed")
        compose.onNodeWithText("Accept").assertIsEnabled()
    }

    @Test
    @Config(qualifiers = NARROW)
    fun aPadFarBelowIsPointedTo() {
        compose.setContent { HandoverTheme(reduceMotion = true) { CreateHandoverScreen(review, WizardActions()) } }
        compose.onNodeWithText("Scroll down to sign.").assertIsDisplayed()
        compose.onNodeWithText("Type your name instead").performScrollTo()
        compose.onNodeWithText("Sign or type your name to continue.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = SMALL)
    fun withLargeTextTheAnswerPointsToThePadToo() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                HandoverTheme(reduceMotion = true) { RespondScreen(answer(deciding), RespondActions()) }
            }
        }
        compose.onNodeWithText("Scroll down to sign").assertIsDisplayed()
        compose.onNodeWithText("Take over MacBook Pro 14?").assertIsDisplayed()
    }

    @Test
    fun aFailedAnswerIsSaidAboveTheScrollingPart() {
        compose.setContent {
            HandoverTheme(reduceMotion = true) { RespondScreen(answer(deciding).copy(error = AppError.Unexpected()), RespondActions()) }
        }
        compose.onNode(hasText("Something went wrong. Please try again.") and hasAnyAncestor(hasScrollAction())).assertDoesNotExist()
        compose.onNodeWithText("Something went wrong. Please try again.").assertIsDisplayed()
    }

    // ── One drawing of the item ──────────────────────────────────────────────

    private val camera = waiting.copy(handover = macBook.copy(assetName = "Canon EOS R6", assetTag = "CAM-0002", assetCategory = "Camera"))

    /** By the colour of the tile behind the drawing, which a box, laptop or key does not share. */
    private fun assertCameraDrawn() {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val pixels = IntArray(image.width * image.height).also { image.getPixels(it, 0, image.width, 0, 0, image.width, image.height) }
        val tiles = ItemArt.entries.map { it.ground }.distinct().filter { tile -> pixels.count { it == tile.toArgb() } > 500 }
        assertEquals(listOf(ItemArt.Camera.ground), tiles)
    }

    @Test
    fun theReceiverInspectsACamera() {
        draw("respond-camera-inspect") { RespondScreen(answer(inspecting).copy(details = camera), RespondActions()) }
        compose.onNodeWithText("Sender recorded: Good").performScrollTo()
        assertCameraDrawn()
    }

    @Test
    fun theReceiverDecidesOnACamera() {
        draw("respond-camera-decide") { RespondScreen(answer(deciding).copy(details = camera), RespondActions()) }
        assertCameraDrawn()
    }

    @Test
    fun theCameraIsStillACameraOnRecord() {
        val done = camera.copy(handover = camera.handover.copy(status = HandoverStatus.Completed, receiptNumber = "HO-2026-000214"), acknowledgements = listOf(sent, received))
        draw("success-camera") { After(done, isResponse = true) }
        assertCameraDrawn()
    }

    @Test
    fun theCameraIsStillACameraWhenRefused() {
        draw("success-camera-refused") {
            After(camera.copy(handover = camera.handover.copy(id = null, syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")), isResponse = false)
        }
        assertCameraDrawn()
    }

    // ── The answer step as it moves, for the comparison page ─────────────────

    @Test
    fun theAnswerStepWithNormalMotion() {
        compose.mainClock.autoAdvance = false
        var dark by mutableStateOf(false)
        var visit by mutableStateOf(0)
        compose.setContent {
            key(visit) {
                HandoverTheme(darkTheme = dark, reduceMotion = false) {
                    Surface(color = MaterialTheme.colorScheme.background) { RespondScreen(answer(deciding), RespondActions()) }
                }
            }
        }
        fun rest(millis: Long = 5_000) {
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(millis)
        }
        listOf(false to "light", true to "dark").forEach { (isDark, suffix) ->
            dark = isDark
            visit++
            rest()
            // Not by touch: the ripple of the finger would still be in the picture.
            compose.onNodeWithText("Type your name instead").performSemanticsAction(SemanticsActions.OnClick)
            rest()
            compose.onNode(hasSetTextAction()).performTextInput("Omar Said")
            rest()
            save("respond-typed-name-$suffix")

            visit++
            rest()
            compose.onNodeWithContentDescription(padName).performTouchInput {
                down(Offset(width * 0.25f, height * 0.6f))
                listOf(0.32f to 0.3f, 0.36f to 0.7f, 0.43f to 0.35f, 0.47f to 0.65f, 0.55f to 0.45f, 0.62f to 0.62f, 0.75f to 0.5f)
                    .forEach { (x, y) -> moveTo(Offset(width * x, height * y)) }
                up()
            }
            rest()
            save("respond-slide-$suffix")
            compose.onNodeWithContentDescription("Slide to accept").performTouchInput { click(center) }
            rest(1_500)
            compose.onNodeWithContentDescription("Tap again to accept").assertExists()
            save("respond-slide-tap-again-$suffix")
        }
    }
}
