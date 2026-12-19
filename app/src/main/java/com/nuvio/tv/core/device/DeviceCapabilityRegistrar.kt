package com.nuvio.tv.core.device

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.data.local.DeviceProfileDataStore
import com.nuvio.tv.data.remote.api.CatalogAddonApi
import com.nuvio.tv.data.remote.api.DeviceProfileUpdateDto
import com.nuvio.tv.domain.model.AuthState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CineX: tells our backend what this TV can play (resolution, HDR, codecs, audio), so the
 * built-in streams are filtered and sorted for it. Runs once per app start, signed-in only,
 * and only when the stream engine is on. Ported from 1.2.x MainActivity.registerDeviceCapabilities.
 */
@Singleton
class DeviceCapabilityRegistrar @Inject constructor(
    @ApplicationContext private val context: Context,
    private val detector: DeviceCapabilityDetector,
    private val deviceProfileDataStore: DeviceProfileDataStore,
    private val catalogAddonApi: CatalogAddonApi,
    private val authManager: AuthManager
) {
    suspend fun detectAndRegister() {
        try {
            val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
            val snapshot = detector.detect(display, context)
            deviceProfileDataStore.applyDetectedIfNotOverridden(snapshot.suggestedProfileId())
            if (!deviceProfileDataStore.isStreamEngineEnabled.first()) return
            // The backend takes the account from the bearer token; never call it signed out.
            if (authManager.authState.value !is AuthState.FullAccount) return
            register(snapshot)
        } catch (e: Exception) {
            Log.w(TAG, "Device capability registration failed", e)
        }
    }

    private suspend fun register(snapshot: DeviceCapabilityDetector.Snapshot) {
        val deviceId = deviceProfileDataStore.getOrCreateDeviceId()
        val maxResolution = when {
            snapshot.supports4k -> "2160p"
            snapshot.supports1080p -> "1080p"
            else -> "720p"
        }
        val hdrTypes = buildList {
            if (snapshot.supportsHdr10) add("HDR10")
            if (snapshot.supportsDolbyVision) add("DolbyVision")
            if (snapshot.supportsHlg) add("HLG")
        }
        val codecs = buildList {
            if (snapshot.supportsHevc) add("H.265")
            if (snapshot.supportsAv1) add("AV1")
            add("H.264")
        }
        val hash = "$deviceId|$maxResolution|${hdrTypes.sorted()}|${codecs.sorted()}|" +
            "${snapshot.audioChannelsLabel}|${snapshot.audioFormats.sorted()}"
        deviceProfileDataStore.updateCapabilitiesHashIfChanged(hash) // stored, not a gate (1.2.x)
        val response = catalogAddonApi.updateDeviceProfile(
            DeviceProfileUpdateDto(
                deviceId = deviceId,
                deviceName = android.os.Build.MODEL,
                maxResolution = maxResolution,
                hdrTypesSupported = hdrTypes,
                supportedCodecs = codecs,
                preferredAudioFormats = snapshot.audioFormats,
                maxAudioChannels = snapshot.audioChannelsLabel,
                downloadSpeedMbps = deviceProfileDataStore.estimateDownloadSpeedMbps().toDouble()
            )
        )
        Log.d(TAG, "Device capability registration: ${response.code()}")
    }

    private companion object {
        const val TAG = "DeviceCapabilities"
    }
}
