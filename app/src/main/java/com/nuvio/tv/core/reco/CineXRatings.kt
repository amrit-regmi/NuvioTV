package com.nuvio.tv.core.reco

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.tracking.TrackingMediaKind
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingMutationResult
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRatingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CineX: title ratings (1-10 stars) saved to our backend, which feeds recommendations.
 * Plugs into upstream's rating dialog as one more [TrackingRatingProvider]; in private
 * reco mode [com.nuvio.tv.core.tracking.TrackingRatings] always uses it. Titles only:
 * episode ratings are not supported by the backend.
 */
@Singleton
class CineXRatings @Inject constructor(
    private val ratingService: RecoRatingService,
    private val authManager: AuthManager,
    private val tmdbService: TmdbService
) : TrackingRatingProvider {
    override val providerId: TrackingProviderId = TrackingProviderId.CINEX

    // key -> stars (null = fetched, not rated). Missing key = not fetched yet.
    private val cache = MutableStateFlow<Map<String, Int?>>(emptyMap())
    override val changes: Flow<Any?> = cache
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val tmdbIds = ConcurrentHashMap<String, Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun supports(media: TrackingMediaReference): Boolean =
        BuildConfig.RECO_MODE == "private" &&
            authManager.currentUserId != null &&
            media.episode == null &&
            (media.ids.tmdb != null || media.ids.imdb != null)

    override fun rating(media: TrackingMediaReference): Double? {
        val key = key(media)
        val known = cache.value
        if (key !in known && inFlight.add(key)) {
            scope.launch {
                try {
                    val stars = tmdbId(media)?.let { ratingService.fetchExistingRating(it, kind(media)) }
                    cache.update { it + (key to stars) }
                } finally {
                    inFlight.remove(key)
                }
            }
        }
        return known[key]?.toDouble()
    }

    override suspend fun rate(profileId: Int, media: TrackingMediaReference, rating: Int?): TrackingMutationResult {
        // The backend has no "remove rating"; report it as not done.
        val stars = rating ?: return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        val tmdb = tmdbId(media) ?: return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        val ok = ratingService.submitRating(tmdb, kind(media), stars).isSuccess
        if (ok) cache.update { it + (key(media) to stars) }
        return TrackingMutationResult(attemptedCount = 1, notFoundCount = if (ok) 0 else 1)
    }

    private fun kind(media: TrackingMediaReference): String =
        if (media.kind == TrackingMediaKind.MOVIE) "movie" else "tv"

    private fun key(media: TrackingMediaReference): String =
        "${authManager.currentUserId}:${media.stableKey}"

    private suspend fun tmdbId(media: TrackingMediaReference): Int? {
        media.ids.tmdb?.let { return it.toInt() }
        val imdb = media.ids.imdb ?: return null
        tmdbIds[imdb]?.let { return it }
        val type = if (media.kind == TrackingMediaKind.MOVIE) "movie" else "series"
        val resolved = runCatching { tmdbService.ensureTmdbId(imdb, type)?.toIntOrNull() }.getOrNull() ?: return null
        tmdbIds[imdb] = resolved
        return resolved
    }
}
