package com.nuvio.tv.core.reco

import android.util.Log
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "CineXSimilar"

/**
 * "More like this" from the CineX recommendation engine (`/reco/similar/{kind}/{id}`), as in
 * 1.2.x. Used by the detail page and the post-play overlay in private mode; callers fall back to
 * TMDB when this returns null or an empty list. The shared OkHttpClient's RecoAuthInterceptor
 * attaches the account token.
 */
@Singleton
class CineXSimilarService @Inject constructor(
    private val httpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /**
     * @param kind "movie" or "tv"
     * @param id TMDB numeric id, IMDb id (tt...), or "tmdb:123"
     */
    suspend fun fetchSimilar(kind: String, id: String): List<MetaPreview>? = withContext(Dispatchers.IO) {
        val normalizedId = normalizeId(id) ?: return@withContext null
        val base = RecoBackend.baseUrl.trimEnd('/')
        try {
            val request = Request.Builder().url("$base/reco/similar/$kind/$normalizedId").get().build()
            val body = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                response.body?.string()
            } ?: return@withContext null
            json.decodeFromString<SimilarResponse>(body).items.mapNotNull { item ->
                val tmdbId = item.tmdbId ?: return@mapNotNull null
                val title = item.title ?: return@mapNotNull null
                MetaPreview(
                    id = "tmdb:$tmdbId",
                    type = when (item.kind?.lowercase()) {
                        "tv", "series" -> ContentType.SERIES
                        else -> ContentType.MOVIE
                    },
                    name = title,
                    poster = item.poster ?: item.posterPath?.takeIf { it.isNotBlank() }?.let { "$base/image$it" },
                    posterShape = PosterShape.POSTER,
                    background = item.backdrop,
                    logo = null,
                    description = item.overview,
                    releaseInfo = item.year?.toString(),
                    imdbRating = item.voteAverage?.toFloat(),
                    genres = item.genres.orEmpty()
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "fetchSimilar failed for $kind/$normalizedId: ${e.message}")
            null
        }
    }

    private fun normalizeId(raw: String): String? {
        val id = raw.removePrefix("tmdb:").substringBefore(':')
        return when {
            id.startsWith("tt", ignoreCase = true) -> id.lowercase()
            id.toIntOrNull() != null -> id
            else -> null
        }
    }

    @Serializable
    private data class SimilarResponse(val items: List<SimilarItem> = emptyList())

    @Serializable
    private data class SimilarItem(
        @kotlinx.serialization.SerialName("tmdb_id") val tmdbId: Int? = null,
        val kind: String? = null,
        val title: String? = null,
        val year: Int? = null,
        @kotlinx.serialization.SerialName("poster_path") val posterPath: String? = null,
        val poster: String? = null,
        val backdrop: String? = null,
        val genres: List<String>? = null,
        val overview: String? = null,
        @kotlinx.serialization.SerialName("vote_average") val voteAverage: Double? = null,
    )
}
