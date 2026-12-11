package com.handover.core.testing.data

import com.handover.core.data.preferences.ActiveOrganizationStore
import com.handover.core.data.preferences.OnboardingStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeOnboardingStore(initiallyCompleted: Boolean = false) : OnboardingStore {
    val completed = MutableStateFlow(initiallyCompleted)
    override val isOnboardingCompleted: Flow<Boolean> = completed
    override suspend fun markOnboardingCompleted() {
        completed.value = true
    }
}

class FakeActiveOrganizationStore(initial: String? = null) : ActiveOrganizationStore {
    val value = MutableStateFlow(initial)
    override val activeOrganizationId: Flow<String?> = value
    override suspend fun setActiveOrganizationId(organizationId: String?) {
        value.value = organizationId
    }
}
