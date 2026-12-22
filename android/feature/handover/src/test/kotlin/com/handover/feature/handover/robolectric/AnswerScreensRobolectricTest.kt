package com.handover.feature.handover.robolectric

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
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
        val file = File("build/outputs/screens", "$name.png").apply { parentFile?.mkdirs() }
        compose.waitForIdle()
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
}
