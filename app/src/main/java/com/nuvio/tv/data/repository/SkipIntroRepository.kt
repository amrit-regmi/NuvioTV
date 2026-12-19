package com.nuvio.tv.data.repository

import com.nuvio.tv.data.remote.api.CatalogAddonApi
import com.nuvio.tv.data.remote.api.CatalogSkipDto
import com.nuvio.tv.data.remote.api.CatalogSkipSegmentDto
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.AnimeSkipSettingsDataStore
import com.nuvio.tv.data.remote.api.AniSkipApi
import com.nuvio.tv.data.remote.api.AnimeSkipApi
import com.nuvio.tv.data.remote.api.AnimeSkipRequest
import com.nuvio.tv.data.remote.api.AnimeSkipEpisode
import com.nuvio.tv.data.remote.api.AnimeSkipTimestamp
import com.nuvio.tv.data.remote.api.IntroDbApi
import com.nuvio.tv.data.remote.api.IntroDbSegment
import com.nuvio.tv.data.remote.api.IntroDbSegmentsResponse
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull

data class SkipInterval(
    val startTime: Double, // seconds
    val endTime: Double,   // seconds
    val type: String,      // intro/op, recap, outro/ed, movie-credits, post-credits
    val provider: String   // "introdb", "aniskip", "animeskip"
)

internal fun IntroDbSegmentsResponse.toSkipIntervals(movie: Boolean): List<SkipInterval> {
    if (!movie) return listOfNotNull(
        intro.toSkipIntervalOrNull("intro"),
        recap.toSkipIntervalOrNull("recap"),
        outro.toSkipIntervalOrNull("outro")
    )
    val credits = outro.toSkipIntervalOrNull("movie-credits")
    val scene = postCredits.toSkipIntervalOrNull("post-credits")
    // Skipping credits must not also skip the post-credits scene.
    val safeCredits = if (credits != null && scene != null &&
        scene.startTime < credits.endTime && scene.endTime > credits.startTime
    ) {
        credits.copy(endTime = scene.startTime).takeIf { it.endTime > it.startTime }
    } else credits
    return listOfNotNull(safeCredits, scene)
}

private fun IntroDbSegment?.toSkipIntervalOrNull(type: String): SkipInterval? {
    if (this == null) return null
    val start = startSec ?: startMs?.let { it / 1000.0 } ?: return null
    val end = endSec ?: endMs?.let { it / 1000.0 } ?: return null
    if (!start.isFinite() || !end.isFinite() || start < 0 || end <= start) return null
    return SkipInterval(startTime = start, endTime = end, type = type, provider = "introdb")
}

/**
 * Skip-intro timestamps now come EXCLUSIVELY from OUR backend
 * (`GET /catalog-addon/skip/{type}/{id}.json`, id `tt…:S:E`). The backend serves
 * DB-only data (Tor-scraped nightly) and does imdb→MAL resolution server-side, so the
 * app no longer talks to IntroDb / AniSkip / Anime-Skip / ARM directly. Requests go
 * through the shared OkHttpClient + RecoAuthInterceptor (same host = our backend), which
 * attaches the user Bearer token. An empty `{}` body → no skip intervals (graceful).
 */
/**
 * CineX: skip-intro timestamps come only from OUR backend
 * (`GET /catalog-addon/skip/{type}/{id}.json`, id `tt…:S:E`). The backend serves DB-only data
 * (scraped nightly via Tor) and does imdb→MAL resolution itself, so the app never calls
 * IntroDB / AniSkip / Anime-Skip / ARM directly. The shared OkHttpClient attaches the user's
 * bearer token for our host. An empty `{}` body means no intervals.
 * Movies and MAL/Kitsu-only ids: the backend has no data for them, so no intervals (as in 1.2.x).
 */
@Singleton
class SkipIntroRepository @Inject constructor(
    private val catalogAddonApi: CatalogAddonApi
) {
    private val cache = ConcurrentHashMap<String, List<SkipInterval>>()

    suspend fun getMovieSkipIntervals(contentId: String?, videoId: String? = null): List<SkipInterval> = emptyList()

    suspend fun getSkipIntervals(imdbId: String?, season: Int, episode: Int): List<SkipInterval> {
        if (imdbId.isNullOrBlank() || !imdbId.startsWith("tt")) return emptyList()
        val cacheKey = "$imdbId:$season:$episode"
        cache[cacheKey]?.let { return it }
        return fetchFromBackend(type = "series", id = "$imdbId:$season:$episode").also { cache[cacheKey] = it }
    }

    suspend fun getSkipIntervalsForMal(
        malId: String,
        episode: Int,
        imdbId: String? = null,
        imdbSeason: Int? = null,
        imdbEpisode: Int? = null
    ): List<SkipInterval> =
        // Our backend keys on the imdb id; use it when the caller knows it.
        if (imdbId != null && imdbSeason != null && imdbEpisode != null) {
            getSkipIntervals(imdbId, imdbSeason, imdbEpisode)
        } else {
            emptyList()
        }

    suspend fun getSkipIntervalsForKitsu(
        kitsuId: String,
        episode: Int,
        imdbId: String? = null,
        imdbSeason: Int? = null,
        imdbEpisode: Int? = null
    ): List<SkipInterval> =
        // Our backend keys on the imdb id; use it when the caller knows it.
        if (imdbId != null && imdbSeason != null && imdbEpisode != null) {
            getSkipIntervals(imdbId, imdbSeason, imdbEpisode)
        } else {
            emptyList()
        }

    private suspend fun fetchFromBackend(type: String, id: String): List<SkipInterval> {
        return try {
            val response = catalogAddonApi.getSkip(type = type, id = id)
            if (response.isSuccessful) response.body()?.toBackendSkipIntervals() ?: emptyList() else emptyList()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.d("SkipIntro", "backend: no skip data for $type/$id (${e.message})")
            emptyList()
        }
    }

    private fun CatalogSkipDto.toBackendSkipIntervals(): List<SkipInterval> {
        val src = source?.takeIf { it.isNotBlank() } ?: "backend"
        return listOfNotNull(
            intro.toBackendIntervalOrNull("intro", src),
            recap.toBackendIntervalOrNull("recap", src),
            outro.toBackendIntervalOrNull("outro", src)
        )
    }

    private fun CatalogSkipSegmentDto?.toBackendIntervalOrNull(type: String, source: String): SkipInterval? {
        if (this == null) return null
        val s = start ?: return null
        val e = end ?: return null
        if (e <= s) return null
        return SkipInterval(startTime = s, endTime = e, type = type, provider = source)
    }
}

internal fun List<AnimeSkipEpisode>.bestAnimeSkipIntervals(): List<SkipInterval> =
    map { it.timestamps.orEmpty().toAnimeSkipIntervals(it.baseDuration) }
        .filter { it.isNotEmpty() }
        .maxWithOrNull(
            compareBy<List<SkipInterval>>(
                { intervals -> intervals.mapNotNull { segmentCategory(it.type) }.toSet().size },
                { it.size }
            )
        )
        .orEmpty()

/**
 * Anime-Skip timestamps only mark where a segment starts; each one ends where the next begins.
 * The last timestamp has no known end. Only an ending may run to the end of the episode, and only
 * when it starts in the second half of it (if the duration is known); an open-ended intro or recap
 * is dropped, since stretching it would skip the whole episode.
 */
internal fun List<AnimeSkipTimestamp>.toAnimeSkipIntervals(baseDuration: Double? = null): List<SkipInterval> {
    val sorted = sortedBy { it.at }
    return sorted.mapIndexedNotNull { i, ts ->
        val type = when (ts.type.name.lowercase()) {
            "intro", "new intro" -> "op"
            "credits", "new credits" -> "ed"
            "mixed intro" -> "mixed-op"
            "mixed credits" -> "mixed-ed"
            "recap" -> "recap"
            else -> return@mapIndexedNotNull null
        }
        val next = sorted.getOrNull(i + 1)
        val endTime = when {
            next != null -> next.at.takeIf { it > ts.at } ?: return@mapIndexedNotNull null
            segmentCategory(type) == "ending" && (baseDuration == null || ts.at >= baseDuration / 2) ->
                Double.MAX_VALUE
            else -> return@mapIndexedNotNull null
        }
        SkipInterval(startTime = ts.at, endTime = endTime, type = type, provider = "animeskip")
    }
}

internal fun segmentCategory(type: String): String? = when (type.lowercase()) {
    "intro", "op", "mixed-op" -> "opening"
    "outro", "ed", "mixed-ed", "credits", "ending" -> "ending"
    "recap" -> "recap"
    else -> null
}
