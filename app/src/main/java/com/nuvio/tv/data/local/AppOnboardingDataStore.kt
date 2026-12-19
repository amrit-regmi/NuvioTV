package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appOnboardingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_onboarding",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Singleton
class AppOnboardingDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager // CineX
) {
    private val dataStore = context.appOnboardingDataStore
    private val hasSeenAuthQrOnFirstLaunchKey = booleanPreferencesKey("has_seen_auth_qr_on_first_launch")

    val hasSeenAuthQrOnFirstLaunch: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[hasSeenAuthQrOnFirstLaunchKey] ?: false
    }

    suspend fun setHasSeenAuthQrOnFirstLaunch(value: Boolean) {
        dataStore.edit { prefs ->
            prefs[hasSeenAuthQrOnFirstLaunchKey] = value
        }
    }

    // CineX: one-time "Personalize your recommendations" nudge, per profile.
    private fun hasSeenPersonalizeNudgeKey(profileId: Int) =
        booleanPreferencesKey("has_seen_personalize_nudge_p$profileId")

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val hasSeenPersonalizeNudge: Flow<Boolean> =
        profileManager.activeProfileId.flatMapLatest { pid ->
            dataStore.data.map { prefs -> prefs[hasSeenPersonalizeNudgeKey(pid)] ?: false }
        }

    suspend fun setHasSeenPersonalizeNudge(value: Boolean) {
        val pid = profileManager.activeProfileId.value
        dataStore.edit { prefs -> prefs[hasSeenPersonalizeNudgeKey(pid)] = value }
    }
}
