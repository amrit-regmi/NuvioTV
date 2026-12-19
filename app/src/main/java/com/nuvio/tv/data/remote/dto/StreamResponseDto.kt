package com.nuvio.tv.data.remote.dto

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class StreamResponseDto(
    @Json(name = "streams") val streams: List<StreamDto>? = null,
    // CineX: backend on-demand scrape signal (retry=true -> streams on their way, poll again).
    @Json(name = "notice") val notice: StreamNoticeDto? = null
)

@JsonClass(generateAdapter = true)
data class StreamNoticeDto(
    @Json(name = "type") val type: String? = null,
    @Json(name = "retry") val retry: Boolean? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class StreamDto(
    // CineX: structured descriptor from our backend.
    @Json(name = "streamInfo") val streamInfo: StreamInfoDto? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "url") val url: String? = null,
    @Json(name = "nzbUrl") val nzbUrl: String? = null,
    @Json(name = "servers") val servers: List<String>? = null,
    @Json(name = "fileMustInclude") val fileMustInclude: String? = null,
    @Json(name = "ytId") val ytId: String? = null,
    @Json(name = "infoHash") val infoHash: String? = null,
    @Json(name = "fileIdx") val fileIdx: Int? = null,
    @Json(name = "externalUrl") val externalUrl: String? = null,
    @Json(name = "behaviorHints") val behaviorHints: BehaviorHintsDto? = null,
    @Json(name = "sources") val sources: List<String>? = null,
    @Json(name = "subtitles") val subtitles: List<SubtitleDto>? = null,
    @Json(name = "clientResolve") val clientResolve: StreamClientResolveDto? = null
)

@JsonClass(generateAdapter = true)
data class StreamClientResolveDto(
    @Json(name = "type") val type: String? = null,
    @Json(name = "infoHash") val infoHash: String? = null,
    @Json(name = "fileIdx") val fileIdx: Int? = null,
    // CineX: backend TorBox torrent id (part of the warm-cache key).
    @Json(name = "torrentId") val torrentId: Int? = null,
    @Json(name = "magnetUri") val magnetUri: String? = null,
    @Json(name = "sources") val sources: List<String>? = null,
    @Json(name = "torrentName") val torrentName: String? = null,
    @Json(name = "filename") val filename: String? = null,
    @Json(name = "mediaType") val mediaType: String? = null,
    @Json(name = "mediaId") val mediaId: String? = null,
    @Json(name = "mediaOnlyId") val mediaOnlyId: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "season") val season: Int? = null,
    @Json(name = "episode") val episode: Int? = null,
    @Json(name = "service") val service: String? = null,
    @Json(name = "serviceIndex") val serviceIndex: Int? = null,
    @Json(name = "serviceExtension") val serviceExtension: String? = null,
    @Json(name = "isCached") val isCached: Boolean? = null,
    @Json(name = "stream") val stream: StreamClientResolveStreamDto? = null
)

@JsonClass(generateAdapter = true)
data class StreamClientResolveStreamDto(
    @Json(name = "raw") val raw: StreamClientResolveRawDto? = null
)

@JsonClass(generateAdapter = true)
data class StreamClientResolveRawDto(
    @Json(name = "torrentName") val torrentName: String? = null,
    @Json(name = "filename") val filename: String? = null,
    @Json(name = "size") val size: Long? = null,
    @Json(name = "folderSize") val folderSize: Long? = null,
    @Json(name = "tracker") val tracker: String? = null,
    @Json(name = "indexer") val indexer: String? = null,
    @Json(name = "network") val network: String? = null,
    @Json(name = "parsed") val parsed: StreamClientResolveParsedDto? = null
)

@JsonClass(generateAdapter = true)
data class StreamClientResolveParsedDto(
    @Json(name = "raw_title") val rawTitle: String? = null,
    @Json(name = "parsed_title") val parsedTitle: String? = null,
    @Json(name = "year") val year: Int? = null,
    @Json(name = "resolution") val resolution: String? = null,
    @Json(name = "seasons") val seasons: List<Int>? = null,
    @Json(name = "episodes") val episodes: List<Int>? = null,
    @Json(name = "quality") val quality: String? = null,
    @Json(name = "hdr") val hdr: List<String>? = null,
    @Json(name = "codec") val codec: String? = null,
    @Json(name = "audio") val audio: List<String>? = null,
    @Json(name = "channels") val channels: List<String>? = null,
    @Json(name = "languages") val languages: List<String>? = null,
    @Json(name = "group") val group: String? = null,
    @Json(name = "network") val network: String? = null,
    @Json(name = "edition") val edition: String? = null,
    @Json(name = "duration") val duration: Long? = null,
    @Json(name = "bit_depth") val bitDepth: String? = null,
    @Json(name = "extended") val extended: Boolean? = null,
    @Json(name = "theatrical") val theatrical: Boolean? = null,
    @Json(name = "remastered") val remastered: Boolean? = null,
    @Json(name = "unrated") val unrated: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class BehaviorHintsDto(
    @Json(name = "notWebReady") val notWebReady: Boolean? = null,
    @Json(name = "bingeGroup") val bingeGroup: String? = null,
    @Json(name = "countryWhitelist") val countryWhitelist: List<String>? = null,
    @Json(name = "proxyHeaders") val proxyHeaders: ProxyHeadersDto? = null,
    @Json(name = "videoHash") val videoHash: String? = null,
    @Json(name = "videoSize") val videoSize: Long? = null,
    @Json(name = "filename") val filename: String? = null,
    @Json(name = "audioDelayMs") val audioDelayMs: Double? = null,
    @Json(name = "audioDelayLanguage") val audioDelayLanguage: String? = null,
    // Object, array or string: normalized by toStreamClearKeys.
    @Json(name = "clearKeys") val clearKeys: Any? = null
)

@JsonClass(generateAdapter = true)
data class ProxyHeadersDto(
    @Json(name = "request") val request: Map<String, String>? = null,
    @Json(name = "response") val response: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class SubtitleDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "url") val url: String,
    @Json(name = "lang") val lang: String,
    @Json(name = "label") val label: String? = null,
    @Json(name = "headers") val headers: Map<String, String>? = null
)

// Structured stream descriptor emitted by the backend (catalog-addon `/stream/*`),
// per the API bridge contract "Structured stream object - streamInfo (2026-06-29)".
// The app renders THIS instead of parsing the raw torrent filename, so TV + mobile
// look identical. Additive/non-breaking: legacy name/title/description still present.
// Unknown scalars are null; dynamicRange is mapped to an empty list (never null).
//
// NOTE: keep this as a plain line comment, NOT a KDoc /** */ block. Moshi 1.15.1's
// KSP codegen copies the originating-element KDoc onto the generated adapter and
// feeds it to kotlinpoet-ksp, whose toTypeName() throws PROCESSING_ERROR on bracketed
// KDoc doc-link references such as the previous "[dynamicRange]" / "[]". A line comment
// avoids that code path and lets the adapter generate cleanly.
@JsonClass(generateAdapter = true)
data class StreamInfoDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "year") val year: Int? = null,
    @Json(name = "season") val season: Int? = null,
    @Json(name = "episode") val episode: Int? = null,
    @Json(name = "cacheStatus") val cacheStatus: String? = null,
    @Json(name = "quality") val quality: String? = null,
    @Json(name = "source") val source: String? = null,
    @Json(name = "resolution") val resolution: String? = null,
    @Json(name = "videoCodec") val videoCodec: String? = null,
    @Json(name = "bitDepth") val bitDepth: String? = null,
    @Json(name = "dynamicRange") val dynamicRange: List<String>? = null,
    @Json(name = "audioCodec") val audioCodec: String? = null,
    @Json(name = "audioChannels") val audioChannels: String? = null,
    @Json(name = "audioLanguages") val audioLanguages: List<String>? = null,
    @Json(name = "subtitleLanguages") val subtitleLanguages: List<String>? = null,
    @Json(name = "sizeBytes") val sizeBytes: Long? = null,
    @Json(name = "sizeLabel") val sizeLabel: String? = null,
    @Json(name = "bitrateBps") val bitrateBps: Long? = null,
    @Json(name = "bitrateLabel") val bitrateLabel: String? = null,
    @Json(name = "runtimeMinutes") val runtimeMinutes: Int? = null,
    @Json(name = "runtimeLabel") val runtimeLabel: String? = null
)
