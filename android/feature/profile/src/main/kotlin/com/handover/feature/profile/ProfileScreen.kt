package com.handover.feature.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.validation.Validation
import com.handover.core.data.preferences.Appearance
import com.handover.core.designsystem.component.CountUpText
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.component.HoListGroup
import com.handover.core.designsystem.component.HoListRow
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.LoadingState
import com.handover.core.designsystem.component.SectionHeader
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.motion.Entrance
import com.handover.core.designsystem.motion.popIn
import com.handover.core.designsystem.motion.rememberEntrance
import com.handover.core.designsystem.motion.riseIn
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.designsystem.theme.isLargeText
import com.handover.core.model.MemberRole
import com.handover.core.model.Membership
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.account.SignOutDialog
import com.handover.core.ui.labelRes
import com.handover.core.ui.message
import com.handover.core.ui.person.PersonAvatar
import com.handover.core.ui.system.HeroStatusBar
import com.handover.core.ui.system.dockClearance
import java.time.Instant
import kotlinx.serialization.json.add

/** The Profile tab. [onInvitePeople] receives the active organization's id and name. */
@Composable
fun ProfileTab(
    onInvitePeople: (organizationId: String, organizationName: String) -> Unit,
    onJoinOrganization: () -> Unit,
    onDeleteAccount: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val nameEdit by viewModel.nameEdit.collectAsStateWithLifecycle()
    ProfileScreen(
        uiState = uiState,
        onEditName = viewModel::editName,
        onInvitePeople = onInvitePeople,
        onJoinOrganization = onJoinOrganization,
        onSwitchOrganization = viewModel::switchOrganization,
        onAppearance = viewModel::setAppearance,
        onSignOut = viewModel::signOut,
        onDeleteAccount = onDeleteAccount,
    )
    nameEdit?.let { NameDialog(it, viewModel.name, onSave = viewModel::saveName, onDismiss = viewModel::cancelNameEdit) }
}

@Composable
internal fun ProfileScreen(
    uiState: ProfileUiState,
    onEditName: () -> Unit,
    onInvitePeople: (String, String) -> Unit,
    onJoinOrganization: () -> Unit,
    onSwitchOrganization: (String) -> Unit,
    onAppearance: (Appearance) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    if (uiState.isLoading) {
        LoadingState()
        return
    }
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var chooseAppearance by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val entrance = rememberEntrance()
    var heroHeight by remember { mutableIntStateOf(0) }
    val overHero by remember { derivedStateOf { heroHeight == 0 || scroll.value < heroHeight } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = dockClearance())) {
            AccountHero(uiState.fullName, uiState.email, entrance, onEditName, Modifier.onSizeChanged { heroHeight = it.height })
            Totals(uiState.totals, Modifier.sideInsets().padding(horizontal = Spacing.screen, vertical = Spacing.xl).riseIn(entrance, 2))
            Column(Modifier.sideInsets().padding(horizontal = Spacing.screen).riseIn(entrance, 4), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                HoListGroup(rows = organizationRows(uiState, onInvitePeople, onJoinOrganization))
                if (uiState.otherOrganizations.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SectionHeader(stringResource(R.string.profile_switch_organization))
                        HoListGroup(
                            rows = uiState.otherOrganizations.map { membership ->
                                {
                                    HoListRow(
                                        HoIcons.Building,
                                        stringResource(R.string.profile_switch_to, membership.organizationName),
                                        subtitle = stringResource(membership.role.sentenceRes()),
                                        onClick = { onSwitchOrganization(membership.organizationId) },
                                    )
                                }
                            },
                        )
                    }
                }
                HoListGroup(
                    rows = listOf(
                        {
                            HoListRow(
                                HoIcons.Moon,
                                stringResource(R.string.profile_appearance),
                                subtitle = stringResource(uiState.appearance.labelRes()),
                                onClick = { chooseAppearance = true },
                            )
                        },
                        {
                            HoListRow(
                                HoIcons.SignOut,
                                stringResource(R.string.profile_sign_out),
                                showChevron = false,
                                onClick = if (uiState.isSigningOut) null else ({ confirmSignOut = true }),
                            )
                        },
                    ),
                )
                HoButton(stringResource(R.string.profile_delete_account), onDeleteAccount, style = HoButtonStyle.TextDestructive)
            }
        }
        HeroStatusBar(overHero)
    }

    if (chooseAppearance) {
        AppearanceSheet(uiState.appearance, onAppearance, onDismiss = { chooseAppearance = false })
    }
    if (confirmSignOut) {
        SignOutDialog(
            uiState.unsent.waiting, uiState.unsent.refused,
            onSignOut = {
                confirmSignOut = false
                onSignOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

/** Changes the name others see on handovers and receipts. */
@Composable
internal fun NameDialog(state: NameEditState, name: TextFieldState, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        title = { Text(stringResource(R.string.profile_name_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HoTextField(
                    state = name,
                    label = stringResource(R.string.profile_name_label),
                    supportingText = stringResource(R.string.profile_name_hint),
                    error = when (state.nameError) {
                        NameError.Required -> stringResource(R.string.profile_name_required)
                        NameError.TooLong -> stringResource(R.string.profile_name_too_long, Validation.MAX_FULL_NAME_LENGTH)
                        null -> null
                    },
                    enabled = !state.isSaving,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    onKeyboardAction = { onSave() },
                    modifier = Modifier.semantics { contentType = ContentType.PersonFullName },
                )
                state.error?.let { MessageBanner(it.message()) }
            }
        },
        confirmButton = { HoButton(stringResource(R.string.profile_name_save), onSave, fullWidth = false, loading = state.isSaving) },
        dismissButton = {
            HoButton(stringResource(R.string.profile_cancel), onDismiss, style = HoButtonStyle.Text, fullWidth = false, enabled = !state.isSaving)
        },
    )
}

private fun organizationRows(
    uiState: ProfileUiState,
    onInvitePeople: (String, String) -> Unit,
    onJoinOrganization: () -> Unit,
): List<@Composable () -> Unit> = buildList {
    uiState.active?.let { active ->
        add { HoListRow(HoIcons.Building, active.organizationName, subtitle = stringResource(active.role.sentenceRes()), showChevron = false) }
        if (uiState.canInvite) {
            add {
                HoListRow(HoIcons.Team, stringResource(R.string.profile_invite_people), onClick = { onInvitePeople(active.organizationId, active.organizationName) })
            }
        }
    }
    add { HoListRow(HoIcons.Plus, stringResource(R.string.profile_join_organization), onClick = onJoinOrganization) }
}

@Composable
private fun AccountHero(fullName: String?, email: String?, entrance: Entrance, onEditName: () -> Unit, modifier: Modifier = Modifier) {
    val brand = HandoverTheme.brand
    Box(modifier.fillMaxWidth().background(brand.hero).statusBarsPadding().sideInsets()) {
        AccountPortrait(fullName, email, entrance)
        // Without a stored profile there is no name to start from yet.
        if (fullName != null) {
            HoIconButton(
                HoIcons.Edit, stringResource(R.string.profile_name_edit), onEditName,
                Modifier.align(Alignment.TopEnd).padding(top = Spacing.sm, end = Spacing.screen - 2.dp),
                style = HoIconButtonStyle.Glass,
            )
        }
    }
}

/** Keeps content clear of a side navigation bar or a camera cutout in landscape. */
@Composable
private fun Modifier.sideInsets(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

@Composable
private fun AccountPortrait(fullName: String?, email: String?, entrance: Entrance) {
    val brand = HandoverTheme.brand
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = Spacing.xl, bottom = Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        PersonAvatar(
            fullName ?: email.orEmpty(),
            size = 88.dp,
            isMe = true,
            ring = brand.onHero.copy(alpha = 0.3f),
            modifier = Modifier.popIn(entrance, 0).padding(bottom = Spacing.sm).clearAndSetSemantics {},
        )
        fullName?.let {
            Text(it, style = MaterialTheme.typography.headlineMedium, color = brand.onHero, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        }
        email?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = brand.onHeroMuted, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun Totals(totals: ProfileTotals, modifier: Modifier = Modifier) {
    val items = listOf(
        totals.withYou to R.string.profile_with_you,
        totals.received to R.string.profile_received,
        totals.handedOn to R.string.profile_handed_on,
    )
    if (isLargeText()) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            items.forEach { (count, label) -> Total(count, stringResource(label), Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            items.forEach { (count, label) -> Total(count, stringResource(label), Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun Total(count: Int, label: String, modifier: Modifier) {
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.large)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md).semantics(mergeDescendants = true) {},
    ) {
        CountUpText(count, MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceSheet(selected: Appearance, onSelect: (Appearance) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HandoverTheme.brand.raised) {
        Column(Modifier.padding(horizontal = Spacing.screen).padding(bottom = Spacing.xl).selectableGroup()) {
            Text(
                stringResource(R.string.profile_appearance),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(bottom = Spacing.md).semantics { heading() },
            )
            Appearance.entries.forEach { appearance ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(selected == appearance, role = Role.RadioButton) { onSelect(appearance) }
                        .heightIn(min = 60.dp)
                        .padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(appearance.labelRes()), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    RadioButton(selected = selected == appearance, onClick = null)
                }
            }
        }
    }
}

@StringRes
private fun Appearance.labelRes(): Int = when (this) {
    Appearance.System -> R.string.profile_appearance_system
    Appearance.Light -> R.string.profile_appearance_light
    Appearance.Dark -> R.string.profile_appearance_dark
}

@StringRes
private fun MemberRole.sentenceRes(): Int = when (this) {
    MemberRole.Owner -> R.string.profile_you_owner
    MemberRole.Admin -> R.string.profile_you_admin
    MemberRole.Manager -> R.string.profile_you_manager
    MemberRole.Member -> R.string.profile_you_member
}

@Preview
@Composable
private fun ProfilePreview() = HandoverTheme {
    val acme = Membership("m1", "o1", "Acme Ltd", "UTC", MemberRole.Owner, null, Instant.EPOCH)
    ProfileScreen(
        uiState = ProfileUiState(
            isLoading = false,
            fullName = "Sam Lee",
            email = "sam@example.com",
            active = acme,
            otherOrganizations = listOf(acme.copy(organizationId = "o2", organizationName = "Beta Co", role = MemberRole.Member)),
        ),
        onEditName = {}, onInvitePeople = { _, _ -> }, onJoinOrganization = {}, onSwitchOrganization = {}, onAppearance = {}, onSignOut = {}, onDeleteAccount = {},
    )
}
