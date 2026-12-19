package com.nuvio.tv.ui.screens.home

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.feature.FeatureKeys
import com.nuvio.tv.core.reco.RecoItem
import com.nuvio.tv.core.reco.RecoRow
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.legacyKey
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/*
 * CineX: "For You" recommendation rows from our backend, merged into the home rows.
 * Ported from 1.2.x. Stage 1: reco rows join the default catalog order (and upstream's
 * catalog-order screen); the dashboard rowOrder that places them precisely comes later.
 */

private const val TMDB_POSTER_BASE = "https://image.tmdb.org/t/p/w500"

internal fun HomeViewModel.observeRecoRows() {
    if (BuildConfig.RECO_MODE != "private") return
    // Signed out (or not a full account): never show built-in recommendations.
    viewModelScope.launch {
        authManager.authState
            .map { it is AuthState.FullAccount }
            .distinctUntilChanged()
            .collectLatest { isFullAccount ->
                if (!isFullAccount) {
                    recoKeyByReasonAndType = emptyMap()
                    publishRecoRows(emptyList())
                }
            }
    }

    viewModelScope.launch {
        combine(
            authManager.authState.filterIsInstance<AuthState.FullAccount>(),
            profileManager.activeProfileId,
            featureAvailabilityManager.features
                .map { it[FeatureKeys.PERSONALIZATION] ?: true }
                .distinctUntilChanged(),
        ) { account, profileId, personalizationAvailable -> Triple(account, profileId, personalizationAvailable) }
            .distinctUntilChanged()
            .collectLatest { (account, profileId, personalizationAvailable) ->
                // The super admin can switch personalization off per account: then never call reco.
                if (!personalizationAvailable) {
                    publishRecoRows(emptyList())
                    return@collectLatest
                }
                val token = authManager.currentAccessToken() ?: return@collectLatest
                val rows = recommendationRepository.fetchRows(account.userId, token, profileId.toString())
                val catalogRows = rows.mapIndexed { index, row -> row.toCatalogRow(index) }

                // Details pages resolve TMDB ids from tt ids without a network round-trip.
                rows.forEach { row ->
                    row.items.forEach { item ->
                        item.imdb_id?.let { imdbId -> tmdbService.preCacheMapping(imdbId, item.tmdb_id) }
                    }
                }
                // Reco items already carry full metadata: seed the hero/enrichment cache so the
                // hero never shows the "enrichment pending" blank state for them.
                val recoEnriched = catalogRows
                    .flatMap { it.items }
                    .filter { it.background != null || it.description != null || it.imdbRating != null }
                    .associateBy { it.id }
                if (recoEnriched.isNotEmpty()) {
                    _enrichedPreviews.value = _enrichedPreviews.value + recoEnriched
                }
                recoKeyByReasonAndType = rows.mapIndexed { index, row ->
                    val ct = row.recoContentType()
                    "${row.reason_type}|$ct" to catalogRows[index].legacyKey()
                }.groupBy({ it.first }, { it.second })
                publishRecoRows(catalogRows)
                Log.d("RecoRows", "Fetched ${rows.size} reco rows")
            }
    }
}

private fun HomeViewModel.publishRecoRows(rows: List<CatalogRow>) {
    if (rows == _recoRows.value) return
    _recoRows.value = rows
    recoRowKeys = rows.map { it.legacyKey() }
    rebuildCatalogOrder(addonsCache)
    scheduleUpdateCatalogRows()
}

/**
 * Resolves the row's content type, preferring the backend-declared [RecoRow.content_type]
 * over the dominant-kind heuristic over [RecoRow.items]. Returns "movie" or "series".
 */
internal fun RecoRow.recoContentType(): String {
    content_type?.trim()?.lowercase()?.let { ct ->
        when (ct) {
            "movie", "movies" -> return "movie"
            "series", "tv", "show", "shows" -> return "series"
        }
    }
    val dominant = items.groupBy { it.kind }.maxByOrNull { it.value.size }?.key ?: "movie"
    return if (dominant == "series" || dominant == "tv") "series" else "movie"
}

private fun RecoRow.toCatalogRow(index: Int = 0): CatalogRow {
    val contentType = recoContentType()
    val type = if (contentType == "series") ContentType.SERIES else ContentType.MOVIE
    // Strip any backend-appended type suffix (e.g. " — Movies", " — Series") so the
    // rendering layer adds exactly one suffix uniformly for all row types.
    val cleanLabel = label.replace(Regex("""\s*[—–\-]\s*(Movies|Series)\s*$""", RegexOption.IGNORE_CASE), "").trim()
    return CatalogRow(
        addonId = "reco_engine",
        addonName = "For You",
        addonBaseUrl = BuildConfig.RECO_API_BASE_URL,
        catalogId = "${reason_type}_$index",
        catalogName = cleanLabel,
        type = type,
        rawType = contentType,
        items = items.map { it.toMetaPreview() },
        hasMore = false,
    )
}

private fun RecoItem.toMetaPreview(): MetaPreview {
    val type = if (kind == "movie") ContentType.MOVIE else ContentType.SERIES
    val posterUrl = poster_path?.let {
        when {
            it.startsWith("http") -> it
            BuildConfig.RECO_MODE == "private" -> "${BuildConfig.RECO_API_BASE_URL}/image$it"
            else -> "$TMDB_POSTER_BASE$it"
        }
    }
    val logoUrl = logo_path?.let {
        when {
            it.startsWith("http") -> it
            BuildConfig.RECO_MODE == "private" -> "${BuildConfig.RECO_API_BASE_URL}/image$it"
            else -> "$TMDB_POSTER_BASE$it"
        }
    }
    return MetaPreview(
        id = imdb_id ?: "tmdb:$tmdb_id",
        type = type,
        rawType = kind,
        name = title,
        poster = poster ?: posterUrl,
        posterShape = PosterShape.POSTER,
        background = backdrop,
        logo = logoUrl,
        description = overview,
        releaseInfo = year?.toString(),
        imdbRating = vote_average?.toFloat() ?: score.takeIf { it > 0.0 }?.toFloat(),
        genres = genres,
        ageRating = certification?.trim()?.takeIf { it.isNotBlank() },
        status = status?.trim()?.takeIf { it.isNotBlank() },
    )
}
