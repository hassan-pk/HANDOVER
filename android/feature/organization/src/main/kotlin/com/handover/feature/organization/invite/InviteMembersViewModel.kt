package com.handover.feature.organization.invite

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.common.result.AppError
import com.handover.core.common.result.Outcome
import com.handover.core.common.time.Clock
import com.handover.core.common.validation.Validation
import com.handover.core.data.organization.OrganizationRepository
import com.handover.core.model.CreatedInvitation
import com.handover.core.model.Department
import com.handover.core.model.InviteLinkConfig
import com.handover.core.model.MemberRole
import com.handover.core.model.PendingInvitation
import com.handover.core.ui.form.FieldEdits
import com.handover.core.ui.form.afterEdit
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class InviteEmailError { Required, Invalid }

data class PendingInvitationItem(
    val invitation: PendingInvitation,
    val departmentName: String?,
    val isExpired: Boolean,
    val isRevoking: Boolean,
    val isResending: Boolean = false,
    /** Resending is allowed once a minute per invitation (the server enforces it too). */
    val canResend: Boolean = true,
)

/** An invitation to hand to the share sheet. Its token is shown once and never stored. */
data class InvitationToShare(
    val organizationName: String,
    val invitation: CreatedInvitation,
    /** `https://<web>/invite/<token>`: the same link as in the email. */
    val link: String,
)

/** The invitation just created or resent, shown until dismissed; its link can still be shared. */
data class SentInvitation(
    val invitation: CreatedInvitation,
    val isResend: Boolean,
)

data class InviteMembersUiState(
    val organizationName: String = "",
    val role: MemberRole = MemberRole.Member,
    /** Only the owner grants admin; the server refuses it from an admin. */
    val canInviteAdmins: Boolean = true,
    val departmentId: String? = null,
    val departments: List<Department> = emptyList(),
    val emailError: InviteEmailError? = null,
    val isInviting: Boolean = false,
    val error: AppError? = null,
    val pending: List<PendingInvitationItem> = emptyList(),
    val isRefreshing: Boolean = true,
    /** Loading the list failed; what is stored locally is still shown. */
    val refreshError: AppError? = null,
    val toShare: InvitationToShare? = null,
    val sent: SentInvitation? = null,
) {
    val roles: List<MemberRole> get() = if (canInviteAdmins) InvitableRoles else InvitableRoles - MemberRole.Admin
}

/** Invitations cannot grant ownership (the server rejects it too). */
internal val InvitableRoles = listOf(MemberRole.Member, MemberRole.Manager, MemberRole.Admin)

@HiltViewModel
class InviteMembersViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val organizationRepository: OrganizationRepository,
    private val clock: Clock,
    private val inviteLinks: InviteLinkConfig,
) : ViewModel() {

    private val organizationId: String = checkNotNull(savedStateHandle[ORGANIZATION_ID_ARG])
    private val organizationName: String = savedStateHandle[ORGANIZATION_NAME_ARG] ?: ""

    val email = TextFieldState()

    private val form = MutableStateFlow(InviteMembersUiState(organizationName = organizationName))

    private val edits = FieldEdits(viewModelScope).apply {
        watch(email) { form.update { it.copy(emailError = null, error = it.error.afterEdit()) } }
    }

    private val revoking = MutableStateFlow<Set<String>>(emptySet())
    private val resending = MutableStateFlow<Set<String>>(emptySet())
    private val busy = combine(revoking, resending, ::Pair)

    val uiState: StateFlow<InviteMembersUiState> = combine(
        form,
        busy,
        organizationRepository.observeDepartments(organizationId),
        organizationRepository.observePendingInvitations(organizationId),
        organizationRepository.observeMemberships(),
    ) { form, (revoking, resending), departments, invitations, memberships ->
        // Right after creating an organization its membership is not stored yet: that person is the owner.
        val canInviteAdmins = memberships.firstOrNull { it.organizationId == organizationId }?.role != MemberRole.Admin
        val now = clock.now()
        val departmentNames = departments.associate { it.id to it.name }
        form.copy(
            canInviteAdmins = canInviteAdmins,
            role = form.role.takeIf { it != MemberRole.Admin || canInviteAdmins } ?: MemberRole.Member,
            departments = departments,
            // A department archived since it was picked is dropped from the selection.
            departmentId = form.departmentId?.takeIf { it in departmentNames },
            // The email is sent after the invitation is made: say what became of it, as the list below does.
            sent = form.sent?.let { sent ->
                val status = invitations.firstOrNull { it.id == sent.invitation.invitationId }?.emailStatus ?: return@let sent
                sent.copy(invitation = sent.invitation.copy(emailStatus = status))
            },
            pending = invitations.map {
                PendingInvitationItem(
                    invitation = it,
                    departmentName = it.departmentId?.let(departmentNames::get),
                    isExpired = it.expiresAt <= now,
                    isRevoking = it.id in revoking,
                    isResending = it.id in resending,
                    canResend = (it.role != MemberRole.Admin || canInviteAdmins) &&
                        it.emailQueuedAt?.let { queued -> !now.isBefore(queued.plusSeconds(RESEND_INTERVAL_SECONDS)) } ?: true,
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), form.value)

    init {
        refresh()
    }

    fun refresh() {
        form.update { it.copy(isRefreshing = true, refreshError = null) }
        viewModelScope.launch {
            val result = organizationRepository.refreshTeam(organizationId)
            form.update { it.copy(isRefreshing = false, refreshError = (result as? Outcome.Failure)?.error) }
        }
    }

    fun selectRole(role: MemberRole) {
        if (role in InvitableRoles) form.update { it.copy(role = role) }
    }

    fun selectDepartment(departmentId: String?) {
        form.update { it.copy(departmentId = departmentId) }
    }

    fun invite() {
        if (form.value.isInviting) return
        val email = email.text.toString().trim()
        val emailError = when {
            email.isEmpty() -> InviteEmailError.Required
            !Validation.isValidEmail(email) -> InviteEmailError.Invalid
            else -> null
        }
        edits.validated(this.email)
        form.update { it.copy(emailError = emailError, error = null) }
        if (emailError != null) return

        val state = form.value
        // As shown: an admin who had picked Admin sees Member once the app knows their own role.
        val role = if (uiState.value.canInviteAdmins) state.role else uiState.value.role
        form.update { it.copy(isInviting = true) }
        viewModelScope.launch {
            val result = organizationRepository.createInvitation(organizationId, email, role, state.departmentId)
            when (result) {
                is Outcome.Success -> {
                    this@InviteMembersViewModel.email.clearText()
                    form.update { it.copy(isInviting = false, sent = SentInvitation(result.value, isResend = false)) }
                    followEmailDelivery()
                }
                is Outcome.Failure -> form.update { it.copy(isInviting = false, error = result.error) }
            }
        }
    }

    /** Opens the share sheet for the invitation just sent (the fallback when email is not enough). */
    fun shareSent() {
        val sent = form.value.sent ?: return
        form.update { it.copy(toShare = InvitationToShare(organizationName, sent.invitation, inviteLinks.webLink(sent.invitation.token))) }
    }

    fun dismissSent() {
        form.update { it.copy(sent = null) }
    }

    fun onShareHandled() {
        form.update { it.copy(toShare = null) }
    }

    /** Emails the invitation again with a new link (the previous one stops working). */
    fun resend(invitationId: String) {
        if (invitationId in resending.value) return
        resending.update { it + invitationId }
        form.update { it.copy(error = null) }
        viewModelScope.launch {
            val result = organizationRepository.resendInvitation(invitationId)
            resending.update { it - invitationId }
            when (result) {
                is Outcome.Success -> {
                    form.update { it.copy(sent = SentInvitation(result.value, isResend = true)) }
                    followEmailDelivery()
                }
                is Outcome.Failure -> form.update { it.copy(error = result.error) }
            }
        }
    }

    /** The server updates the email status within seconds; pick it up a few times. */
    private fun followEmailDelivery() {
        viewModelScope.launch {
            repeat(DELIVERY_REFRESHES) {
                delay(DELIVERY_REFRESH_INTERVAL_MS)
                organizationRepository.refreshTeam(organizationId)
            }
        }
    }

    fun revoke(invitationId: String) {
        if (invitationId in revoking.value) return
        revoking.update { it + invitationId }
        form.update { it.copy(error = null) }
        viewModelScope.launch {
            val result = organizationRepository.revokeInvitation(invitationId)
            revoking.update { it - invitationId }
            if (result is Outcome.Failure) form.update { it.copy(error = result.error) }
        }
    }

    companion object {
        const val ORGANIZATION_ID_ARG = "organizationId"
        const val ORGANIZATION_NAME_ARG = "organizationName"
        const val RESEND_INTERVAL_SECONDS = 60L
        private const val DELIVERY_REFRESHES = 3
        private const val DELIVERY_REFRESH_INTERVAL_MS = 4_000L
    }
}
