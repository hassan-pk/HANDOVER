package com.handover.feature.organization.signup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.handover.core.common.validation.Validation
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoSecureTextField
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.component.HoValueField
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.illustration.ItemArt
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.model.MemberRole
import com.handover.core.model.PublicInvitation
import com.handover.core.ui.FormScreen
import com.handover.core.ui.HeroThread
import com.handover.core.ui.MessageBanner
import com.handover.core.ui.PasswordStrengthMeter
import com.handover.core.ui.message
import com.handover.feature.organization.EXAMPLE_SENDER
import com.handover.feature.organization.Loading
import com.handover.feature.organization.R
import com.handover.feature.organization.asRoleRes
import com.handover.feature.organization.formatDate
import java.time.Instant

/**
 * The invitation of a signed-out user (opened from an email link, a shared link or the Play
 * install referrer): name and password, and they are in. [onSignInInstead] goes to sign-in, with
 * the invited address when the server says it already has an account; [onDismiss] drops the
 * invitation (it cannot be used) and goes to sign-in. With a link that was shared by hand, the
 * address is asked for too and [onConfirmationSent] goes on to "Check your email".
 */
@Composable
fun InviteSignupRoute(
    token: String,
    onSignInInstead: (email: String?) -> Unit,
    onConfirmationSent: (email: String) -> Unit,
    onDismiss: () -> Unit,
    viewModel: InviteSignupViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(token) { viewModel.load(token) }
    LaunchedEffect(uiState.existingAccountEmail) {
        uiState.existingAccountEmail?.let {
            viewModel.onExistingAccountHandled()
            onSignInInstead(it)
        }
    }
    LaunchedEffect(uiState.confirmationSentTo) {
        uiState.confirmationSentTo?.let {
            viewModel.onConfirmationShown()
            onConfirmationSent(it)
        }
    }
    InviteSignupScreen(
        uiState = uiState,
        email = viewModel.email,
        fullName = viewModel.fullName,
        password = viewModel.password,
        onTogglePassword = viewModel::togglePasswordVisibility,
        onJoin = viewModel::join,
        onRetry = viewModel::retry,
        onSignIn = { onSignInInstead(null) },
        onDismiss = onDismiss,
    )
}

@Composable
internal fun InviteSignupScreen(
    uiState: InviteSignupUiState,
    email: TextFieldState,
    fullName: TextFieldState,
    password: TextFieldState,
    onTogglePassword: () -> Unit,
    onJoin: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    val invitation = uiState.invitation
    when {
        uiState.isLoading -> FormScreen(heading = stringResource(R.string.signup_loading)) {
            Loading(Modifier.padding(vertical = Spacing.xxl))
        }
        uiState.loadError != null -> FormScreen(heading = stringResource(R.string.signup_load_failed)) {
            MessageBanner(uiState.loadError.message())
            HoButton(stringResource(R.string.action_try_again), onRetry)
            HoButton(stringResource(R.string.signup_sign_in), onSignIn, style = HoButtonStyle.Text)
        }
        invitation is PublicInvitation.Pending -> SignupForm(uiState, invitation, email, fullName, password, onTogglePassword, onJoin, onSignIn)
        else -> {
            val (title, body) = when (invitation) {
                PublicInvitation.Expired -> R.string.signup_expired_title to R.string.signup_expired_body
                PublicInvitation.Accepted -> R.string.signup_used_title to R.string.signup_used_body
                PublicInvitation.Revoked -> R.string.signup_revoked_title to R.string.signup_revoked_body
                else -> R.string.signup_invalid_title to R.string.signup_invalid_body
            }
            FormScreen(heading = stringResource(title), subtitle = stringResource(body)) {
                HoButton(stringResource(R.string.signup_sign_in), onDismiss)
            }
        }
    }
}

@Composable
private fun SignupForm(
    uiState: InviteSignupUiState,
    invitation: PublicInvitation.Pending,
    email: TextFieldState,
    fullName: TextFieldState,
    password: TextFieldState,
    onTogglePassword: () -> Unit,
    onJoin: () -> Unit,
    onSignIn: () -> Unit,
) {
    val role = stringResource(invitation.role.asRoleRes())
    val confirmFirst = invitation.needsEmailConfirmation
    FormScreen(
        heading = stringResource(R.string.signup_title, invitation.organizationName),
        subtitle = invitation.invitedByName?.let {
            stringResource(if (confirmFirst) R.string.signup_confirm_subtitle_invited_by else R.string.signup_subtitle_invited_by, it, role)
        } ?: stringResource(if (confirmFirst) R.string.signup_confirm_subtitle else R.string.signup_subtitle, role),
        hero = { HeroThread(invitation.invitedByName ?: EXAMPLE_SENDER, fullName.text.toString(), ItemArt.Key) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (confirmFirst) {
                HoTextField(
                    state = email,
                    label = stringResource(R.string.signup_email),
                    supportingText = invitation.maskedEmail?.let { stringResource(R.string.signup_confirm_email_hint, it) },
                    error = uiState.emailError?.message(invitation.maskedEmail),
                    enabled = !uiState.isSubmitting,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    modifier = Modifier.semantics { contentType = ContentType.EmailAddress + ContentType.Username },
                )
            } else {
                HoValueField(
                    value = invitation.maskedEmail.orEmpty(),
                    label = stringResource(R.string.signup_email),
                    supportingText = stringResource(R.string.signup_email_hint),
                )
            }
            HoTextField(
                state = fullName,
                label = stringResource(R.string.signup_name),
                error = uiState.nameError?.message(),
                enabled = !uiState.isSubmitting,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.semantics { contentType = ContentType.PersonFullName },
            )
            HoSecureTextField(
                state = password,
                label = stringResource(R.string.signup_password),
                supportingText = stringResource(R.string.signup_password_hint),
                error = uiState.passwordError?.message(),
                enabled = !uiState.isSubmitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                onKeyboardAction = { onJoin() },
                textObfuscationMode = if (uiState.isPasswordVisible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
                trailingIcon = {
                    IconButton(onClick = onTogglePassword) {
                        Icon(
                            if (uiState.isPasswordVisible) HoIcons.EyeOff else HoIcons.Eye,
                            contentDescription = stringResource(
                                if (uiState.isPasswordVisible) R.string.signup_hide_password else R.string.signup_show_password,
                            ),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
                modifier = Modifier.semantics { contentType = ContentType.NewPassword },
            )
            PasswordStrengthMeter(password, Validation.MIN_PASSWORD_LENGTH)
        }
        uiState.error?.let { MessageBanner(it.message()) }
        HoButton(
            text = if (confirmFirst) stringResource(R.string.signup_create_account) else stringResource(R.string.signup_join, invitation.organizationName),
            onClick = onJoin,
            loading = uiState.isSubmitting,
        )
        Text(
            stringResource(R.string.join_expires, formatDate(invitation.expiresAt)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HoButton(
            text = stringResource(R.string.signup_have_account),
            onClick = onSignIn,
            style = HoButtonStyle.Text,
            enabled = !uiState.isSubmitting,
        )
    }
}

@Composable
private fun SignupFieldError.message(maskedEmail: String? = null): String = when (this) {
    SignupFieldError.EmailInvalid -> stringResource(R.string.signup_error_email_invalid)
    SignupFieldError.EmailNotInvited -> stringResource(R.string.signup_error_email_not_invited, maskedEmail.orEmpty())
    SignupFieldError.NameRequired -> stringResource(R.string.signup_error_name_required)
    SignupFieldError.NameTooLong -> stringResource(R.string.signup_error_name_too_long)
    SignupFieldError.PasswordTooShort -> stringResource(R.string.signup_error_password_too_short)
    SignupFieldError.PasswordTooLong -> stringResource(R.string.signup_error_password_too_long, Validation.MAX_PASSWORD_BYTES)
}

@Preview
@Composable
private fun InviteSignupPreview() = HandoverTheme {
    InviteSignupScreen(
        uiState = InviteSignupUiState(
            token = "t",
            isLoading = false,
            invitation = PublicInvitation.Pending("Acme Ltd", MemberRole.Manager, "Sam Lee", "a•••@example.com", Instant.parse("2026-12-18T00:00:00Z")),
        ),
        email = TextFieldState(),
        fullName = TextFieldState(),
        password = TextFieldState(),
        onTogglePassword = {}, onJoin = {}, onRetry = {}, onSignIn = {}, onDismiss = {},
    )
}

@Preview
@Composable
private fun InviteSignupSharedLinkPreview() = HandoverTheme {
    InviteSignupScreen(
        uiState = InviteSignupUiState(
            token = "t",
            isLoading = false,
            invitation = PublicInvitation.Pending(
                "Acme Ltd", MemberRole.Manager, "Sam Lee", "a•••@example.com", Instant.parse("2026-12-18T00:00:00Z"), needsEmailConfirmation = true,
            ),
        ),
        email = TextFieldState(),
        fullName = TextFieldState(),
        password = TextFieldState(),
        onTogglePassword = {}, onJoin = {}, onRetry = {}, onSignIn = {}, onDismiss = {},
    )
}
