package com.nuvio.tv.core.sync

import android.util.Log
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.remote.supabase.SupabaseHomeCatalogSettingsBlob
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "HomeCatalogSettingsSyncService"
private const val HOME_CATALOG_SHARED_SYNC_PLATFORM = "home_catalog_shared"
// CineX: the profile settings blob platform the dashboard reads (same as ProfileSettingsSyncService).
private const val PROFILE_SETTINGS_PLATFORM = "tv"
private const val PAYLOAD_SAMPLE_LIMIT = 5
private const val HIDE_UNRELEASED_CONTENT_KEY = "hide_unreleased_content"

@Serializable
data class SyncCatalogItem(
    @SerialName("addon_id") val addonId: String,
    val type: String,
    @SerialName("catalog_id") val catalogId: String,
    val enabled: Boolean = true,
    val order: Int = 0,
    @SerialName("custom_title") val customTitle: String = "",
    @SerialName("is_collection") val isCollection: Boolean = false,
    @SerialName("collection_id") val collectionId: String = "",
)

@Serializable
data class SyncHomeCatalogPayload(
    @SerialName("hide_unreleased_content") val hideUnreleasedContent: Boolean = false,
    val items: List<SyncCatalogItem> = emptyList(),
)

private data class HomeCatalogSyncScope(
    val userId: String,
    val profileId: Int
)

private data class CachedSharedSettings(
    val scope: HomeCatalogSyncScope,
    val settingsJson: JsonObject
)

internal fun mergeHomeCatalogSettingsJson(
    remoteJson: JsonObject?,
    localJson: JsonObject
): JsonObject = buildJsonObject {
    remoteJson?.forEach { (key, value) -> put(key, value) }
    localJson.forEach { (key, value) -> put(key, value) }
}

/**
 * CineX: one entry of the home row order written by the management dashboard into the shared
 * home-catalog blob (`settings_json.rowOrder`): kind = builtin | reco | addon; id = catalog id
 * (builtin), reco reason_type (reco) or add-on id/url (addon); type = movie | series | both.
 */
@Serializable
data class HomeRowOrderEntry(
    val id: String = "",
    val kind: String = "",
    val type: String = "",
    val enabled: Boolean = true,
)

/**
 * CineX: the dashboard's per-profile home intent. When [hasRowOrderKey] the saved rowOrder is
 * authoritative (an empty list means "show nothing"); otherwise only the master flags apply.
 */
data class HomeRowOrderConfig(
    val hasRowOrderKey: Boolean,
    val rowOrder: List<HomeRowOrderEntry>,
    val useBuiltinCatalog: Boolean,
    val useRecommendations: Boolean,
)

@Singleton
class HomeCatalogSettingsSyncService @Inject constructor(
    private val postgrest: Postgrest,
    private val authManager: AuthManager,
    private val layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val profileManager: ProfileManager,
    private val addonRepository: AddonRepository,
    private val collectionsDataStore: CollectionsDataStore,
    private val syncClientIdentity: SyncClientIdentity,
    private val deviceProfileDataStore: com.nuvio.tv.data.local.DeviceProfileDataStore
) {
    /**
     * CineX: reads the dashboard's rowOrder + master flags for the active profile (1.2.x).
     * null = no dashboard config (or a failed read): the app keeps its default ordering.
     */
    // ---- CineX: dashboard master toggles, read/written by the built-in providers screen ----
    // Home blob (platform home_catalog_shared): useBuiltinCatalog, useRecommendations.
    // Profile settings blob (platform tv, what the dashboard reads): streamProvider
    // ("builtin" | "own" | "addons"), useBuiltinSubtitles. Every write is read-merge-write so all
    // other keys survive.

    private fun homeFlag(settings: JsonObject?, key: String): Boolean =
        (settings?.get(key) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: true

    suspend fun pullUseBuiltinCatalog(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val useBuiltin = homeFlag(fetchRemoteBlob(profileManager.activeProfileId.value)?.settingsJson, "useBuiltinCatalog")
            runCatching { deviceProfileDataStore.setBuiltinCatalogEnabled(useBuiltin) }
            useBuiltin
        }.getOrElse { Log.e(TAG, "Failed to pull useBuiltinCatalog", it); true }
    }

    suspend fun pullUseRecommendations(): Boolean = withContext(Dispatchers.IO) {
        runCatching { homeFlag(fetchRemoteBlob(profileManager.activeProfileId.value)?.settingsJson, "useRecommendations") }
            .getOrElse { Log.e(TAG, "Failed to pull useRecommendations", it); true }
    }

    suspend fun pushUseBuiltinCatalog(enabled: Boolean): Result<Unit> =
        pushHomeFlag("useBuiltinCatalog", enabled).onSuccess {
            runCatching { deviceProfileDataStore.setBuiltinCatalogEnabled(enabled) }
        }

    suspend fun pushUseRecommendations(enabled: Boolean): Result<Unit> = pushHomeFlag("useRecommendations", enabled)

    private suspend fun pushHomeFlag(key: String, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val profileId = profileManager.activeProfileId.value
            val existing = fetchRemoteBlob(profileId)?.settingsJson
            val merged = buildJsonObject {
                existing?.forEach { (k, v) -> put(k, v) }
                put(key, kotlinx.serialization.json.JsonPrimitive(enabled))
            }
            val params = buildJsonObject {
                put("p_profile_id", profileId)
                put("p_settings_json", merged)
                put("p_platform", HOME_CATALOG_SHARED_SYNC_PLATFORM)
                putSyncOriginClientId(syncClientIdentity)
            }
            withJwtRefreshRetry { postgrest.rpc("sync_push_home_catalog_settings", params) }
            Log.d(TAG, "Push $key=$enabled profile=$profileId")
            Result.success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Push $key failed", e)
            Result.failure(e)
        }
    }

    suspend fun pullStreamProviderEnabled(): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            val source = (fetchProfileSettingsBlob(profileManager.activeProfileId.value)?.get("streamProvider")
                as? kotlinx.serialization.json.JsonPrimitive)?.content?.lowercase()
            source != "addons"
        }.getOrElse { Log.e(TAG, "Failed to pull streamProvider", it); null }
    }

    suspend fun pushStreamProviderEnabled(enabled: Boolean): Result<Unit> = pushProfileSetting { existing ->
        val current = (existing?.get("streamProvider") as? kotlinx.serialization.json.JsonPrimitive)?.content?.lowercase()
        // Keep an existing "own" selection when switching on (don't downgrade own -> builtin).
        "streamProvider" to kotlinx.serialization.json.JsonPrimitive(if (enabled) (if (current == "own") "own" else "builtin") else "addons")
    }

    suspend fun pullSubtitleProviderEnabled(): Boolean? = withContext(Dispatchers.IO) {
        runCatching {
            (fetchProfileSettingsBlob(profileManager.activeProfileId.value)?.get("useBuiltinSubtitles")
                as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: true
        }.getOrElse { Log.e(TAG, "Failed to pull useBuiltinSubtitles", it); null }
    }

    suspend fun pushSubtitleProviderEnabled(enabled: Boolean): Result<Unit> = pushProfileSetting {
        "useBuiltinSubtitles" to kotlinx.serialization.json.JsonPrimitive(enabled)
    }

    private suspend fun pushProfileSetting(
        change: (JsonObject?) -> Pair<String, kotlinx.serialization.json.JsonElement>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val profileId = profileManager.activeProfileId.value
            val existing = fetchProfileSettingsBlob(profileId)
            val (key, value) = change(existing)
            val merged = buildJsonObject {
                existing?.forEach { (k, v) -> put(k, v) }
                put(key, value)
            }
            val params = buildJsonObject {
                put("p_profile_id", profileId)
                put("p_settings_json", merged)
                put("p_platform", PROFILE_SETTINGS_PLATFORM)
                putSyncOriginClientId(syncClientIdentity)
            }
            withJwtRefreshRetry { postgrest.rpc("sync_push_profile_settings_blob", params) }
            Log.d(TAG, "Push profile setting $key profile=$profileId")
            Result.success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Push profile setting failed", e)
            Result.failure(e)
        }
    }

    private suspend fun fetchProfileSettingsBlob(profileId: Int): JsonObject? {
        val params = buildJsonObject {
            put("p_profile_id", profileId)
            put("p_platform", PROFILE_SETTINGS_PLATFORM)
        }
        return withJwtRefreshRetry { postgrest.rpc("sync_pull_profile_settings_blob", params) }
            .decodeList<com.nuvio.tv.data.remote.supabase.SupabaseProfileSettingsBlob>()
            .firstOrNull()
            ?.settingsJson
    }

    suspend fun pullRowOrderFromRemote(): HomeRowOrderConfig? = withContext(Dispatchers.IO) {
        try {
            if (!authManager.isAuthenticated) return@withContext null
            val profileId = profileManager.activeProfileId.value
            val settings = fetchRemoteBlob(profileId)?.settingsJson ?: return@withContext null
            // A JSON null rowOrder is treated like a missing one (1.2.x read it as "show nothing").
            val rowOrderJson = settings["rowOrder"]?.takeUnless { it is kotlinx.serialization.json.JsonNull }
            val hasUseBuiltin = settings.containsKey("useBuiltinCatalog")
            val hasUseReco = settings.containsKey("useRecommendations")
            if (rowOrderJson == null && !hasUseBuiltin && !hasUseReco) return@withContext null
            val parsed = rowOrderJson?.let {
                runCatching {
                    json.decodeFromJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(HomeRowOrderEntry.serializer()),
                        it
                    )
                }.getOrNull()
            }
            val cleaned = parsed?.filter { it.id.isNotBlank() && it.kind.isNotBlank() }.orEmpty()
            val useBuiltin = (settings["useBuiltinCatalog"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.let { runCatching { it.content.toBooleanStrictOrNull() }.getOrNull() } ?: true
            val useReco = (settings["useRecommendations"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.let { runCatching { it.content.toBooleanStrictOrNull() }.getOrNull() } ?: true
            // Keep the local mirror fresh so the built-in meta gate is right without opening settings.
            runCatching { deviceProfileDataStore.setBuiltinCatalogEnabled(useBuiltin) }
            Log.d(TAG, "Pull rowOrder profile=$profileId entries=${cleaned.size} useBuiltin=$useBuiltin useReco=$useReco")
            HomeRowOrderConfig(
                hasRowOrderKey = rowOrderJson != null,
                rowOrder = cleaned,
                useBuiltinCatalog = useBuiltin,
                useRecommendations = useReco,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to pull rowOrder", e)
            null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    var isSyncingFromRemote: Boolean = false

    private var pushJob: Job? = null
    @Volatile
    private var cachedSharedSettings: CachedSharedSettings? = null

    private suspend fun <T> withJwtRefreshRetry(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: Exception) {
            if (!authManager.refreshSessionIfJwtExpired(e)) throw e
            block()
        }
    }

    suspend fun pushToRemote(reason: String = "unspecified"): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val profileId = profileManager.activeProfileId.value
            val syncScope = currentScope(profileId)
                ?: return@withContext Result.success(Unit)
            val payload = loadLocalPayload()
            Log.d(TAG, "Push start profile=$profileId reason=$reason ${payload.summary()}")
            pushPayload(syncScope, payload)

            Log.d(TAG, "Push success profile=$profileId reason=$reason")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Push failed reason=$reason", e)
            Result.failure(e)
        }
    }

    suspend fun pullFromRemote(): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val profileId = profileManager.activeProfileId.value
            val syncScope = currentScope(profileId)
                ?: return@withContext Result.success(false)
            val localState = layoutPreferenceDataStore.getHomeCatalogSettingsState()
            Log.d(TAG, "Pull start profile=$profileId ${localState.summary()}")

            if (localState.disabledKeys.any(::hasLegacyHomeCatalogDisabledKeyFormat)) {
                val localPayload = loadLocalPayload()
                if (localPayload.items.isNotEmpty()) {
                    isSyncingFromRemote = true
                    try {
                        layoutPreferenceDataStore.applyCatalogSettingsFromRemote(localPayload)
                    } finally {
                        isSyncingFromRemote = false
                    }
                    Log.i(TAG, "Migrated legacy local keys profile=$profileId ${localPayload.summary()} (no startup push)")
                    return@withContext Result.success(true)
                }
            }

            val localPayload = loadLocalPayload()
            val remoteBlob = fetchRemoteBlob(profileId)
            if (currentScope(profileId) != syncScope) {
                return@withContext Result.success(false)
            }
            cachedSharedSettings = CachedSharedSettings(
                scope = syncScope,
                settingsJson = remoteBlob?.settingsJson ?: buildJsonObject { }
            )
            if (remoteBlob == null) {
                Log.d(TAG, "No remote row profile=$profileId; preserving local (startup is pull-only)")
                return@withContext Result.success(false)
            }

            val remotePayload = decodePayloadPreservingLocalDefaults(remoteBlob.settingsJson, localPayload)
            if (remotePayload == null) {
                Log.w(TAG, "Pull parse failure profile=$profileId")
                return@withContext Result.success(false)
            }
            Log.d(TAG, "Pull remote payload profile=$profileId ${remotePayload.summary()}")

            if (remotePayload.items.isEmpty()) {
                Log.d(TAG, "Remote payload empty profile=$profileId; preserving local (startup is pull-only)")
                return@withContext Result.success(false)
            }

            isSyncingFromRemote = true
            try {
                layoutPreferenceDataStore.applyCatalogSettingsFromRemote(remotePayload)
            } finally {
                isSyncingFromRemote = false
            }

            Log.d(TAG, "Pull apply success profile=$profileId ${remotePayload.summary()}")
            Result.success(true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to pull home catalog settings", e)
            Result.failure(e)
        }
    }

    fun triggerPush() {
        if (isSyncingFromRemote) return
        if (!authManager.isAuthenticated) return
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(500)
            pushToRemote(reason = "triggerPush")
        }
    }

    private suspend fun loadLocalPayload(): SyncHomeCatalogPayload {
        val addons = addonRepository.getInstalledAddons().first().enabledAddons()
        val collections = collectionsDataStore.getCurrentCollections()
        return layoutPreferenceDataStore.exportCatalogSettingsToSyncPayload(addons, collections)
    }

    private suspend fun pushPayload(syncScope: HomeCatalogSyncScope, payload: SyncHomeCatalogPayload) {
        val jsonElement = mergedSharedPayloadJson(syncScope, payload)

        val params = buildJsonObject {
            put("p_profile_id", syncScope.profileId)
            put("p_settings_json", jsonElement)
            put("p_platform", HOME_CATALOG_SHARED_SYNC_PLATFORM)
            putSyncOriginClientId(syncClientIdentity)
        }

        withJwtRefreshRetry {
            postgrest.rpc("sync_push_home_catalog_settings", params)
        }
        cachedSharedSettings = CachedSharedSettings(scope = syncScope, settingsJson = jsonElement)
    }

    private suspend fun fetchRemoteBlob(profileId: Int): SupabaseHomeCatalogSettingsBlob? {
        val params = buildJsonObject {
            put("p_profile_id", profileId)
            put("p_platform", HOME_CATALOG_SHARED_SYNC_PLATFORM)
        }
        val response = withJwtRefreshRetry {
            postgrest.rpc("sync_pull_home_catalog_settings", params)
        }
        return response.decodeList<SupabaseHomeCatalogSettingsBlob>().firstOrNull()
    }

    private fun decodePayloadPreservingLocalDefaults(
        settingsJson: JsonObject,
        localPayload: SyncHomeCatalogPayload
    ): SyncHomeCatalogPayload? = runCatching {
        val decoded = json.decodeFromJsonElement(SyncHomeCatalogPayload.serializer(), settingsJson)
        decoded.copy(
            hideUnreleasedContent = if (settingsJson.containsKey(HIDE_UNRELEASED_CONTENT_KEY)) {
                decoded.hideUnreleasedContent
            } else {
                localPayload.hideUnreleasedContent
            }
        )
    }.getOrNull()

    private suspend fun mergedSharedPayloadJson(
        syncScope: HomeCatalogSyncScope,
        payload: SyncHomeCatalogPayload
    ): JsonObject {
        val localJson = json.encodeToJsonElement(SyncHomeCatalogPayload.serializer(), payload).jsonObject
        // CineX: the management dashboard writes its own keys (rowOrder, useRecommendations,
        // useBuiltinCatalog, ...) into this same blob. Read it fresh before every push so a push
        // never drops or rolls back those keys (the cache is missing before the first pull and
        // stale after a dashboard edit). The cache is only the fallback when the read fails.
        val remoteJson = runCatching { fetchRemoteBlob(syncScope.profileId)?.settingsJson }
            .getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                // No fresh copy and no cached copy: fail the push rather than overwrite the
                // dashboard's keys with nothing.
                val cached = cachedSharedSettings?.takeIf { cached -> cached.scope == syncScope }?.settingsJson
                    ?: throw error
                Log.w(TAG, "Fresh remote read before push failed; using cached blob", error)
                cached
            }
        return mergeHomeCatalogSettingsJson(remoteJson, localJson)
    }

    private fun currentScope(profileId: Int): HomeCatalogSyncScope? {
        val state = authManager.authState.value as? AuthState.FullAccount ?: return null
        if (profileManager.activeProfileId.value != profileId) return null
        return HomeCatalogSyncScope(userId = state.userId, profileId = profileId)
    }

}

private fun LocalHomeCatalogSettingsState.summary(): String {
    val orderSample = orderKeys.take(PAYLOAD_SAMPLE_LIMIT)
    val disabledSample = disabledKeys.take(PAYLOAD_SAMPLE_LIMIT)
    val titleSample = customTitles.keys.take(PAYLOAD_SAMPLE_LIMIT)
    return "localState(order=${orderKeys.size}, disabled=${disabledKeys.size}, titles=${customTitles.size}, orderSample=$orderSample, disabledSample=$disabledSample, titleSample=$titleSample)"
}

private fun SyncHomeCatalogPayload.summary(): String {
    val disabledCount = items.count { !it.enabled }
    val collectionCount = items.count { it.isCollection }
    val sample = items.take(PAYLOAD_SAMPLE_LIMIT).joinToString(separator = " | ") { item ->
        if (item.isCollection) {
            "collection:${item.collectionId},enabled=${item.enabled},order=${item.order}"
        } else {
            "catalog:${item.addonId}/${item.type}/${item.catalogId},enabled=${item.enabled},order=${item.order}"
        }
    }
    return "payload(items=${items.size}, disabled=$disabledCount, collections=$collectionCount, hideUnreleased=$hideUnreleasedContent, sample=[$sample])"
}
