package com.handover.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.handover.core.data.preferences.OnboardingStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val onboardingStore: OnboardingStore,
) : ViewModel() {

    /** Called by Skip and Get started. The app moves on once the flag is stored. */
    fun complete() {
        viewModelScope.launch { onboardingStore.markOnboardingCompleted() }
    }
}
