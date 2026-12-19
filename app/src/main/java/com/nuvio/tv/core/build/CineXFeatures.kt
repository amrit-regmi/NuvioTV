package com.nuvio.tv.core.build

/**
 * CineX: upstream features we do not use. Their screens and entry points are hidden, and the
 * native engines behind them (Usenet, torrent) are not shipped in the APK.
 * Everything here is a compile-time constant, so hidden UI is removed by R8.
 */
object CineXFeatures {
    /** Trakt / Simkl / MDBList trackers and their sync (our backend tracks watching). */
    const val THIRD_PARTY_TRACKERS = false
    /** Settings "Integrations" hub: debrid accounts, Usenet, MDBList, Anime-Skip (backend provides these). */
    const val INTEGRATIONS_SETTINGS = false
    const val WATCH_PARTY = false
    const val USENET = false
    /** Built-in torrent / P2P engine. */
    const val P2P_ENGINE = false
    /** Audio-based subtitle sync (on-device speech recognition). Opt-in setting; model downloaded on demand. */
    const val AUDIO_SUBTITLE_SYNC = true
    /** Plex / Jellyfin / Silo media servers. */
    const val MEDIA_SERVERS = false
    /** Nuvio supporters, donations and membership (nuvio.tv). */
    const val SUPPORTERS = false
    /** Crash reporting to a third party (Sentry). */
    const val CRASH_REPORTING = false
}
