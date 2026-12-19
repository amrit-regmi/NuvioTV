package com.nuvio.tv.data.remote.dto

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class SubtitleResponseDto(
    @Json(name = "subtitles") val subtitles: List<SubtitleItemDto>? = null
)

@JsonClass(generateAdapter = true)
data class SubtitleItemDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "url") val url: String? = null,
    @Json(name = "lang") val lang: String? = null,
    @Json(name = "language") val language: String? = null,
    @Json(name = "label") val label: String? = null,
    @Json(name = "headers") val headers: Map<String, String>? = null
)

// CineX: our backend's `/subtitles/best/{type}/{id}.json` = best subtitle per language (<=3,
// server-ordered primary -> secondary -> en). `lang` is ISO-639-2 (eng/swe/fin).
@JsonClass(generateAdapter = true)
data class BestSubtitleResponseDto(
    @Json(name = "best") val best: List<BestSubtitleItemDto>? = null
)

@JsonClass(generateAdapter = true)
data class BestSubtitleItemDto(
    @Json(name = "url") val url: String,
    @Json(name = "lang") val lang: String
)
