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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The organization the user is working in. Cleared on sign-out. */
interface ActiveOrganizationStore {
    val activeOrganizationId: Flow<String?>
    suspend fun setActiveOrganizationId(organizationId: String?)
}

/** The user id of the account whose data is on this device. Null when there is none, or it is not known yet. */
interface LocalOwnerStore {
    val localDataOwner: Flow<String?>
    suspend fun setLocalDataOwner(userId: String?)
}

/** Whether the first-launch introduction has been shown. Survives sign-out. */
interface OnboardingStore {
    val isOnboardingCompleted: Flow<Boolean>
    suspend fun markOnboardingCompleted()
}

/**
 * An invitation token waiting for the user to act on it: opened from a link (or the Play install
 * referrer) before the user could join, e.g. while signed out. Kept across the sign-in / sign-up
 * detour and app restarts, and cleared once the invitation has been used or dismissed.
 */
interface PendingInviteStore {
    val pendingInviteToken: Flow<String?>
    suspend fun setPendingInviteToken(token: String?)

    /** Whether the Play install referrer was already read (it is read once, on first launch). */
    suspend fun isInstallReferrerChecked(): Boolean
    suspend fun markInstallReferrerChecked()
}

/** Light, dark, or whatever the phone uses. */
enum class Appearance { System, Light, Dark }

/** The chosen [Appearance]. It belongs to the phone, not the account, so it survives sign-out. */
interface AppearanceStore {
    val appearance: Flow<Appearance>
    suspend fun setAppearance(appearance: Appearance)
}

@Singleton
internal class DataStorePreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : ActiveOrganizationStore, LocalOwnerStore, OnboardingStore, PendingInviteStore, AppearanceStore {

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

    override val localDataOwner: Flow<String?> = preferences.map { it[LOCAL_DATA_OWNER] }.distinctUntilChanged()

    override suspend fun setLocalDataOwner(userId: String?) {
        dataStore.edit { prefs -> if (userId == null) prefs.remove(LOCAL_DATA_OWNER) else prefs[LOCAL_DATA_OWNER] = userId }
    }

    override val isOnboardingCompleted: Flow<Boolean> =
        preferences.map { it[ONBOARDING_COMPLETED] ?: false }.distinctUntilChanged()

    override suspend fun markOnboardingCompleted() {
        dataStore.edit { it[ONBOARDING_COMPLETED] = true }
    }

    override val pendingInviteToken: Flow<String?> =
        preferences.map { it[PENDING_INVITE_TOKEN] }.distinctUntilChanged()

    override suspend fun setPendingInviteToken(token: String?) {
        dataStore.edit { prefs ->
            if (token == null) prefs.remove(PENDING_INVITE_TOKEN) else prefs[PENDING_INVITE_TOKEN] = token
        }
    }

    override suspend fun isInstallReferrerChecked(): Boolean = preferences.first()[INSTALL_REFERRER_CHECKED] ?: false

    override suspend fun markInstallReferrerChecked() {
        dataStore.edit { it[INSTALL_REFERRER_CHECKED] = true }
    }

    override val appearance: Flow<Appearance> = preferences
        .map { prefs -> Appearance.entries.firstOrNull { it.name == prefs[APPEARANCE] } ?: Appearance.System }
        .distinctUntilChanged()

    override suspend fun setAppearance(appearance: Appearance) {
        dataStore.edit { it[APPEARANCE] = appearance.name }
    }

    private companion object {
        val ACTIVE_ORGANIZATION_ID = stringPreferencesKey("active_organization_id")
        val LOCAL_DATA_OWNER = stringPreferencesKey("local_data_owner")
        val APPEARANCE = stringPreferencesKey("appearance")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PENDING_INVITE_TOKEN = stringPreferencesKey("pending_invite_token")
        val INSTALL_REFERRER_CHECKED = booleanPreferencesKey("install_referrer_checked")
    }
}
