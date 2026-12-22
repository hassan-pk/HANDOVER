package com.handover.feature.handover.robolectric

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.common.result.AppError
import com.handover.core.data.sync.UnsentWork
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.model.AckDecision
import com.handover.core.model.ActivityFeed
import com.handover.core.model.ActivityItem
import com.handover.core.model.AppNotification
import com.handover.core.model.AssetCondition
import com.handover.core.model.AssetStatus
import com.handover.core.model.DashboardEvent
import com.handover.core.model.DashboardSummary
import com.handover.core.model.DiscrepancyType
import com.handover.core.model.Handover
import com.handover.core.model.HandoverAccessory
import com.handover.core.model.HandoverAcknowledgement
import com.handover.core.model.HandoverDetails
import com.handover.core.model.HandoverDiscrepancy
import com.handover.core.model.HandoverEligibility
import com.handover.core.model.HandoverEvent
import com.handover.core.model.HandoverIntent
import com.handover.core.model.HandoverSegment
import com.handover.core.model.HandoverSettings
import com.handover.core.model.HandoverStatus
import com.handover.core.model.HandoverType
import com.handover.core.model.MemberRole
import com.handover.core.model.NotificationType
import com.handover.core.model.PartyRole
import com.handover.core.model.SyncState
import com.handover.core.model.TeamMember
import com.handover.core.testing.data.asset
import com.handover.core.testing.data.handover
import com.handover.core.testing.ui.ScreenTest
import com.handover.core.ui.accessory.AccessoryItem
import com.handover.core.ui.accessory.AccessoryVerification
import com.handover.feature.handover.activity.ActivityScreen
import com.handover.feature.handover.activity.ActivitySection
import com.handover.feature.handover.activity.ActivityUiState
import com.handover.feature.handover.create.CreateHandoverScreen
import com.handover.feature.handover.create.CreateHandoverUiState
import com.handover.feature.handover.create.WizardActions
import com.handover.feature.handover.create.WizardForm
import com.handover.feature.handover.create.WizardStep
import com.handover.feature.handover.details.DetailsActions
import com.handover.feature.handover.details.HandoverDetailsScreen
import com.handover.feature.handover.details.HandoverDetailsUiState
import com.handover.feature.handover.home.HomeActions
import com.handover.feature.handover.home.HomeScreen
import com.handover.feature.handover.home.HomeUiState
import com.handover.feature.handover.home.UnsentItem
import com.handover.feature.handover.home.UnsentList
import com.handover.feature.handover.home.UnsentState
import com.handover.feature.handover.list.HandoversScreen
import com.handover.feature.handover.list.HandoversUiState
import com.handover.feature.handover.respond.InspectionForm
import com.handover.feature.handover.respond.RespondActions
import com.handover.feature.handover.respond.RespondScreen
import com.handover.feature.handover.respond.RespondStep
import com.handover.feature.handover.respond.RespondUiState
import com.handover.feature.handover.success.HandoverSuccessScreen
import com.handover.feature.handover.success.HandoverSuccessUiState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Every handover screen, drawn with realistic content. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class HandoverScreensRobolectricTest : ScreenTest() {

    private val me = "member-omar"
    private val now: Instant = Instant.now()
    private val settings = HandoverSettings(me, MemberRole.Manager, "org-1", allowPeerTransfers = true, requireSignature = true)

    private fun of(
        key: String, item: String, tag: String, sender: String, receiver: String,
        status: HandoverStatus = HandoverStatus.Pending, type: HandoverType = HandoverType.Issue, sync: SyncState = SyncState.Recorded,
    ) = handover(key, status = status, type = type, syncState = sync, createdAt = now.minusSeconds(3_600)).copy(
        assetName = item, assetTag = tag,
        senderName = sender, senderMemberId = if (sender == "Omar Said") me else "member-$sender",
        receiverName = receiver, receiverMemberId = if (receiver == "Omar Said") me else "member-$receiver",
    )

    private val macBook = of("h1", "MacBook Pro 14", "LAP-0042", "Sara Haddad", "Omar Said")
    private val finished = macBook.copy(
        status = HandoverStatus.Completed, receiptNumber = "HO-2026-000214", receiptPath = "receipts/1.pdf", completedAt = now,
        locationName = "Berlin office", notes = "Charger is in the front pocket.",
    )
    private val sent = HandoverAcknowledgement(PartyRole.Sender, "member-sara", "Sara Haddad", AckDecision.Confirmed, AssetCondition.Good, null, "s/1.png", now.minusSeconds(3_600))
    private val accessories = listOf(
        HandoverAccessory("a1", "Charger", 1, presentAtSend = true, presentAtReceipt = null),
        HandoverAccessory("a2", "USB-C cable", 2, presentAtSend = true, presentAtReceipt = null),
        HandoverAccessory("a3", "Sleeve", 1, presentAtSend = true, presentAtReceipt = null),
    )
    private val waiting = HandoverDetails(macBook, accessories, listOf(sent), emptyList(), emptyList())
    private val complete = HandoverDetails(
        finished.copy(problemCount = 1, openProblemCount = 1),
        accessories.map { it.copy(presentAtReceipt = it.id != "a3") },
        listOf(sent, sent.copy(party = PartyRole.Receiver, memberId = me, memberName = "Omar Said", acknowledgedAt = now)),
        emptyList(),
        listOf(HandoverDiscrepancy("d1", DiscrepancyType.MissingAccessory, "The sleeve was not in the bag.", "Sleeve", "Omar Said", null, null)),
    )
    private val drill = asset("d1", name = "Hilti TE 30", category = "Power tool", assetTag = "TL-0007")
    private val held = listOf(
        asset("k1", name = "Dell XPS 13", category = "Laptop", assetTag = "LAP-0031", status = AssetStatus.Assigned),
        asset("k2", name = "Office key, floor 3", category = "Key", assetTag = "KEY-0003", status = AssetStatus.Assigned),
    )
    private val summary = DashboardSummary(
        totalAssets = 48, available = 30, assigned = 14, maintenance = 3, retired = 1, lost = 0, pendingHandovers = 3, myPendingActions = 1, myAssets = 2,
        recent = listOf(
            DashboardEvent("e1", "a", "Hilti TE 30", "TL-0007", HandoverEvent.Completed, "h9", now.minusSeconds(7_200)),
            DashboardEvent("e2", "a", "Canon EOS R6", "CAM-0002", HandoverEvent.Returned, "h8", now.minusSeconds(90_000)),
        ),
        fetchedAt = now,
    )
    private val homeActions = HomeActions({}, {}, {}, {}, {}, {})

    private val busyHome = HomeUiState(
        isLoading = false, summary = summary, localPendingActions = 1, myAssets = held, unreadNotifications = 2, settings = settings,
        firstName = "Omar", organizationName = "Nordbau GmbH", waiting = listOf(macBook), waitingCondition = AssetCondition.Good,
        heldSince = mapOf("k1" to now.minusSeconds(86_400L * 40)),
    )

    @Test fun home() = draw("home") { HomeScreen(busyHome, homeActions, onRefresh = {}, hour = 9) }

    @Test
    @Config(qualifiers = "w360dp-h1800dp-xhdpi")
    fun homeWhole() = draw("home-whole") { HomeScreen(busyHome, homeActions, onRefresh = {}, hour = 14) }

    @Test
    fun homeWithNothingWaiting() {
        draw("home-clear") {
            HomeScreen(
                busyHome.copy(summary = summary.copy(myPendingActions = 0), knowsHandovers = true, localPendingActions = 0, waiting = emptyList(), waitingCondition = null, unreadNotifications = 0),
                homeActions, onRefresh = {}, hour = 20,
            )
        }
        compose.onNodeWithText("All clear").assertExists()
    }

    private fun list(name: String, segment: HandoverSegment, handovers: List<Handover>, error: AppError? = null) = draw(name) {
        HandoversScreen(
            HandoversUiState(
                isLoading = false, segment = segment, handovers = handovers, myMemberId = me, refreshError = error,
                counts = mapOf(HandoverSegment.NeedsMyAction to 1, HandoverSegment.InProgress to 3, HandoverSegment.Completed to 24),
                openProblems = handovers.count { it.openProblemCount > 0 }, savedAt = now.minusSeconds(7_200),
            ),
            {}, {}, {}, {}, {},
        )
    }

    @Test
    fun handovers() = list(
        "handovers", HandoverSegment.NeedsMyAction,
        listOf(macBook, of("h2", "Hilti TE 30", "TL-0007", "Omar Said", "Daniel Meyer", sync = SyncState.Failed).copy(id = null, syncErrorCode = "ASSET_NOT_AVAILABLE")),
    )

    @Test
    fun handoversDone() = list(
        "handovers-done", HandoverSegment.Completed,
        listOf(finished.copy(problemCount = 1, openProblemCount = 1), macBook.copy(key = "h3", status = HandoverStatus.Rejected), macBook.copy(key = "h4", type = HandoverType.Return, status = HandoverStatus.Cancelled)),
        AppError.Network,
    )

    @Test fun handoversEmpty() = list("handovers-empty", HandoverSegment.NeedsMyAction, emptyList())

    @Test
    fun activity() = draw("activity") {
        ActivityScreen(
            ActivityUiState(
                isLoading = false, unreadCount = 1, section = ActivitySection.Notifications,
                notifications = listOf(
                    AppNotification("n1", NotificationType.HandoverRequest, "Sara Haddad wants to hand you MacBook Pro 14", "Inspect it and answer.", "h1", now.minusSeconds(600), false),
                    AppNotification("n2", NotificationType.ReceiptReady, "Receipt HO-2026-000213 is ready", "Hilti TE 30", "h2", now.minusSeconds(90_000), true),
                ),
            ),
            {}, {}, {}, {}, {}, {},
        )
    }

    private fun wizard(name: String, step: WizardStep) = draw(name) {
        val daniel = TeamMember("m-daniel", "Daniel Meyer", MemberRole.Member, "Site team", "Foreman", now.minusSeconds(86_400))
        CreateHandoverScreen(
            CreateHandoverUiState(
                isLoading = false,
                form = WizardForm(
                    "d", HandoverIntent.HandOver, "d1", "m-daniel".takeIf { step != WizardStep.Receiver }, condition = AssetCondition.Good, step = step,
                    accessories = listOf(AccessoryItem("1", "Case", 1, true), AccessoryItem("2", "Battery", 2, true), AccessoryItem("3", "Drill bits", 8, true)),
                ),
                asset = drill, assetCandidates = listOf(drill) + held, eligibility = HandoverEligibility.Allowed(HandoverType.Issue), previousCondition = AssetCondition.Good,
                receivers = listOf(daniel, TeamMember("m-lena", "Lena Fischer", MemberRole.Manager, "Office", null, null)), settings = settings, myName = "Omar Said",
            ),
            WizardActions(),
        )
    }

    @Test fun wizardAsset() = wizard("wizard-1-asset", WizardStep.Asset)
    @Test fun wizardReceiver() = wizard("wizard-2-receiver", WizardStep.Receiver)

    @Test
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    fun wizardInspection() = wizard("wizard-3-inspection", WizardStep.Inspection)

    @Test
    @Config(qualifiers = "w412dp-h1300dp-xhdpi")
    fun wizardReview() = wizard("wizard-4-review", WizardStep.Review)

    private fun respond(name: String, form: InspectionForm) = draw(name) {
        RespondScreen(RespondUiState(isLoading = false, details = waiting, settings = settings, form = form), RespondActions())
    }

    private val checks = accessories.map { AccessoryVerification(AccessoryItem(it.id, it.name, it.quantity, true), true, it.quantity) }

    @Test
    @Config(qualifiers = "w412dp-h1700dp-xhdpi")
    fun respondInspect() = respond("respond-1-inspect", InspectionForm(AssetCondition.Good, checks))

    @Test fun respondDecide() = respond("respond-2-decide", InspectionForm(AssetCondition.Good, checks, step = RespondStep.Decide))

    @Test
    fun respondDecideWithProblem() = respond(
        "respond-2-decide-problem",
        InspectionForm(AssetCondition.Fair, checks.mapIndexed { i, check -> if (i == 2) check.copy(received = false, receivedQuantity = 0) else check }, step = RespondStep.Decide),
    )

    private fun success(name: String, details: HandoverDetails, isResponse: Boolean) = draw(name) {
        HandoverSuccessScreen(HandoverSuccessUiState(isLoading = false, details = details, myMemberId = me, isResponse = isResponse), {}, {}, {}, {}, {})
    }

    @Test fun successAccepted() = success("success-accepted", complete, isResponse = true)
    @Test fun successSent() = success("success-sent", waiting.copy(handover = macBook.copy(senderMemberId = me, senderName = "Omar Said", receiverMemberId = "x", receiverName = "Daniel Meyer")), isResponse = false)
    @Test fun successOffline() = success("success-offline", complete.copy(handover = finished.copy(status = HandoverStatus.Pending, syncState = SyncState.Pending, receiptNumber = null)), isResponse = true)

    @Test
    fun successRejected() = success(
        "success-rejected",
        complete.copy(handover = macBook.copy(status = HandoverStatus.Rejected), acknowledgements = complete.acknowledgements.map { if (it.party == PartyRole.Receiver) it.copy(decision = AckDecision.Rejected) else it }),
        isResponse = true,
    )

    @Test
    fun successRefused() = success("success-refused", waiting.copy(handover = macBook.copy(id = null, syncState = SyncState.Failed, syncErrorCode = "ASSET_NOT_AVAILABLE")), isResponse = false)

    private fun details(name: String, details: HandoverDetails) = draw(name) {
        HandoverDetailsScreen(HandoverDetailsUiState(isLoading = false, details = details, settings = settings), DetailsActions())
    }

    @Test fun receipt() = details("receipt", complete)

    @Test
    @Config(qualifiers = "w412dp-h1900dp-xhdpi")
    fun receiptWhole() = details("receipt-whole", complete)

    @Test fun waitingDetails() = details("details-waiting", waiting)

    // ── Home, Handovers, Activity and details in their other states ──────────

    @Test
    fun homeLoading() = draw("home-loading") {
        HomeScreen(HomeUiState(firstName = "Omar", organizationName = "Nordbau GmbH"), homeActions, onRefresh = {}, hour = 9)
    }

    @Test
    fun homeUnknown() = draw("home-unknown") {
        HomeScreen(HomeUiState(isLoading = false, settings = settings, firstName = "Omar", refreshError = AppError.Network), homeActions, onRefresh = {}, hour = 9)
    }

    @Test
    fun homeFirstAsset() = draw("home-first-asset") {
        HomeScreen(
            HomeUiState(isLoading = false, settings = settings, firstName = "Omar", organizationName = "Nordbau GmbH", knowsHandovers = true, hasNoAssets = true),
            homeActions.copy(onAddAsset = {}), onRefresh = {}, hour = 9,
        )
    }

    @Test
    fun homeUnsent() = draw("home-unsent") {
        val refused = of("h2", "Hilti TE 30", "TL-0007", "Sara Haddad", "Omar Said", sync = SyncState.Failed).copy(syncErrorCode = "ASSET_NOT_AVAILABLE")
        HomeScreen(
            busyHome.copy(waiting = listOf(refused, macBook), localPendingActions = 2, unsent = UnsentWork(waiting = 3, refused = 1), refreshError = AppError.Network),
            homeActions, onRefresh = {}, hour = 9,
        )
    }

    @Test
    fun unsentList() = draw("home-unsent-list") {
        UnsentList(
            listOf(
                UnsentItem("h2", "Hilti TE 30", "TL-0007", "Power tool", isAsset = false, state = UnsentState.Refused),
                UnsentItem("a1", "Dell XPS 13", null, "Laptop", isAsset = true, state = UnsentState.Waiting),
            ),
        ) {}
    }

    @Test
    fun handoversInProgress() = list(
        "handovers-progress", HandoverSegment.InProgress,
        listOf(
            of("h5", "Dell XPS 13", "LAP-0031", "Omar Said", "Daniel Meyer").copy(assetCategory = "Laptop"),
            of("h6", "Canon EOS R6", "CAM-0002", "Omar Said", "Lena Fischer", sync = SyncState.Pending).copy(id = null),
            of("h7", "Office key", "KEY-0003", "Sara Haddad", "Omar Said", sync = SyncState.Pending),
        ),
        AppError.Unexpected(),
    )

    @Test
    fun handoversSearch() = draw("handovers-search") {
        HandoversScreen(
            HandoversUiState(isLoading = false, segment = HandoverSegment.Completed, handovers = listOf(finished), myMemberId = me, query = "omar", counts = mapOf(HandoverSegment.Completed to 1)),
            {}, {}, {}, {}, {},
        )
    }

    @Test
    fun activityFeed() = draw("activity-feed") {
        val item = ActivityItem("e1", now.minusSeconds(7_200), HandoverEvent.Completed, "a", "Hilti TE 30", "TL-0007", "Omar Said", "h9", HandoverType.Issue, "HO-2026-000213", PartyRole.Sender, "Daniel Meyer")
        ActivityScreen(
            ActivityUiState(isLoading = false, feed = ActivityFeed(listOf(item), now.minusSeconds(3_600)), refreshError = AppError.Unexpected()),
            {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun refusedAnswer() {
        details("details-refused-answer", refusedAnswer)
        compose.onNodeWithText("Omar’s answer").assertExists()
        compose.onNodeWithText("Receiver’s answer").assertExists()
        compose.onNodeWithText("Omar accepted").assertDoesNotExist()
    }

    private val refusedAnswer: HandoverDetails
        get() = complete.copy(
            handover = macBook.copy(syncState = SyncState.Failed, syncErrorCode = "HANDOVER_EXPIRED"),
            acknowledgements = complete.acknowledgements.map { if (it.party == PartyRole.Receiver) it.copy(acknowledgedAt = null) else it },
        )

    @Test
    fun troubleOnHome() {
        val stuck = of("h2", "Hilti TE 30", "TL-0007", "Omar Said", "Daniel Meyer", sync = SyncState.Failed).copy(id = null, syncErrorCode = "UNEXPECTED")
        draw("home-trouble") {
            HomeScreen(
                busyHome.copy(waiting = listOf(stuck), localPendingActions = 1, unsent = UnsentWork(waiting = 1, refused = 2, unexplained = 1)),
                homeActions, onRefresh = {}, hour = 9,
            )
        }
        compose.onNodeWithText("Hilti TE 30 could not be sent").assertExists()
        compose.onNodeWithText("1 refused, needs you").assertExists()
        compose.onNodeWithText("1 could not be sent").assertExists()
    }

    @Test
    fun troubleAfterSending() {
        success("success-trouble", waiting.copy(handover = macBook.copy(id = null, syncState = SyncState.Failed, syncErrorCode = "UNEXPECTED")), isResponse = false)
        compose.onNodeWithText("Could not be sent").assertExists()
        compose.onNodeWithText("Retry").assertExists()
        compose.onNodeWithText("Edit and resubmit").assertExists()
    }

    @Test
    fun troubleInTheDetails() {
        details("details-trouble", waiting.copy(handover = macBook.copy(id = null, senderMemberId = me, initiatedBy = me, syncState = SyncState.Failed, syncErrorCode = "UNEXPECTED")))
        compose.onNodeWithText("Retry").assertExists()
        compose.onNodeWithText("Edit and resubmit").assertExists()
        compose.onNodeWithText("Refused").assertDoesNotExist()
        // Nothing was sent, so nothing is called sent.
        compose.onAllNodesWithText("Included", substring = true).assertCountEquals(3)
        compose.onNodeWithText("Sent").assertDoesNotExist()
    }

    @Test
    fun aFailedRefreshIsAlwaysSaid() {
        compose.setContent {
            HandoverTheme { HandoversScreen(HandoversUiState(isLoading = false, refreshError = AppError.Unexpected()), {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithText("Could not refresh", substring = true).assertExists()
    }

    @Test
    fun unsentWorkOpensAListThatLeadsToIt() {
        val opened = mutableListOf<String>()
        val item = UnsentItem("h2", "Hilti TE 30", "TL-0007", "Power tool", isAsset = false, state = UnsentState.Refused)
        compose.setContent {
            HandoverTheme(reduceMotion = true) {
                HomeScreen(
                    HomeUiState(isLoading = false, knowsHandovers = true, unsent = UnsentWork(refused = 1), unsentItems = listOf(item)),
                    homeActions.copy(onOpenHandover = { opened += it }), onRefresh = {}, hour = 9,
                )
            }
        }
        compose.onNodeWithText("1 refused, needs you").performClick()
        compose.onNodeWithText("Hilti TE 30").performClick()
        assertEquals(listOf("h2"), opened)
    }

    @Test
    fun handoversLoading() = draw("handovers-loading") { HandoversScreen(HandoversUiState(), {}, {}, {}, {}, {}) }

    @Test
    fun handoversUnknown() {
        draw("handovers-unknown") {
            HandoversScreen(HandoversUiState(isLoading = false, isUnknown = true, refreshError = AppError.Network), {}, {}, {}, {}, {})
        }
        compose.onNodeWithText("Not loaded yet").assertExists()
        compose.onNodeWithText("Nothing needs your action").assertDoesNotExist()
    }

    @Test
    fun aHandoverThatIsNotSentCanBeCancelledWithoutAReason() {
        val cancelled = mutableListOf<String?>()
        val unsent = waiting.copy(handover = macBook.copy(id = null, senderMemberId = me, initiatedBy = me, receiverMemberId = "x", syncState = SyncState.Pending))
        draw("details-not-sent") {
            HandoverDetailsScreen(HandoverDetailsUiState(isLoading = false, details = unsent, settings = settings), DetailsActions(onCancel = { cancelled += it }))
        }
        compose.onNodeWithText("Cancel handover").performScrollTo().performClick()
        compose.onNodeWithText("Reason (optional)").assertDoesNotExist()
        compose.onNodeWithText("It is not sent yet", substring = true).assertExists()
        compose.onAllNodesWithText("Cancel handover").onLast().performClick()
        assertEquals(listOf<String?>(null), cancelled)
    }

    @Test
    fun aTicketNamesItsStateOnce() {
        val refused = of("h2", "Hilti TE 30", "TL-0007", "Omar Said", "Daniel Meyer", sync = SyncState.Failed).copy(id = null, syncErrorCode = "ASSET_NOT_AVAILABLE")
        compose.setContent {
            HandoverTheme(reduceMotion = true) { HandoversScreen(HandoversUiState(isLoading = false, handovers = listOf(refused), myMemberId = me), {}, {}, {}, {}, {}) }
        }
        compose.onAllNodesWithText("Refused", substring = true, useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("needs attention", substring = true).assertDoesNotExist()
    }
}
