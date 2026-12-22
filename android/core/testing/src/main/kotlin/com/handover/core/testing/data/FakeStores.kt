package com.handover.core.testing.data

import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.preferences.Appearance
import com.handover.core.data.preferences.AppearanceStore
import com.handover.core.data.preferences.OnboardingStore
import com.handover.core.data.preferences.PendingInviteStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeOnboardingStore(initiallyCompleted: Boolean = false) : OnboardingStore {
    val completed = MutableStateFlow(initiallyCompleted)
    override val isOnboardingCompleted: Flow<Boolean> = completed
    override suspend fun markOnboardingCompleted() {
        completed.value = true
    }
}

class FakeAppearanceStore(initial: Appearance = Appearance.System) : AppearanceStore {
    override val appearance = MutableStateFlow(initial)
    override suspend fun setAppearance(appearance: Appearance) {
        this.appearance.value = appearance
    }
}

class FakeActiveOrganizationStore(initial: String? = null) : ActiveOrganizationStore {
    val value = MutableStateFlow(initial)
    override val activeOrganizationId: Flow<String?> = value
    override suspend fun setActiveOrganizationId(organizationId: String?) {
        value.value = organizationId
    }
}

class FakePendingInviteStore(initial: String? = null, referrerChecked: Boolean = false) : PendingInviteStore {
    val token = MutableStateFlow(initial)
    var referrerChecked = referrerChecked
        private set
    override val pendingInviteToken: Flow<String?> = token
    override suspend fun setPendingInviteToken(token: String?) {
        this.token.value = token
    }
    override suspend fun isInstallReferrerChecked(): Boolean = referrerChecked
    override suspend fun markInstallReferrerChecked() {
        referrerChecked = true
    }
}
