package com.handover.core.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The organization the user is working in. Cleared on sign-out. */
interface ActiveOrganizationStore {
    val activeOrganizationId: Flow<String?>
    suspend fun setActiveOrganizationId(organizationId: String?)
}

/** Whether the first-launch introduction has been shown. Survives sign-out. */
interface OnboardingStore {
    val isOnboardingCompleted: Flow<Boolean>
    suspend fun markOnboardingCompleted()
}

@Singleton
internal class DataStorePreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : ActiveOrganizationStore, OnboardingStore {

    // A corrupt or unreadable file falls back to defaults rather than crashing the app.
    private val preferences: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    override val activeOrganizationId: Flow<String?> =
        preferences.map { it[ACTIVE_ORGANIZATION_ID] }.distinctUntilChanged()

    override suspend fun setActiveOrganizationId(organizationId: String?) {
        dataStore.edit { prefs ->
            if (organizationId == null) prefs.remove(ACTIVE_ORGANIZATION_ID) else prefs[ACTIVE_ORGANIZATION_ID] = organizationId
        }
    }

    override val isOnboardingCompleted: Flow<Boolean> =
        preferences.map { it[ONBOARDING_COMPLETED] ?: false }.distinctUntilChanged()

    override suspend fun markOnboardingCompleted() {
        dataStore.edit { it[ONBOARDING_COMPLETED] = true }
    }

    private companion object {
        val ACTIVE_ORGANIZATION_ID = stringPreferencesKey("active_organization_id")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }
}
