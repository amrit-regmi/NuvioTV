package com.nuvio.tv.core.reco

import io.github.jan.supabase.auth.Auth
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Synchronous source of the current account access token, for attaching
 * `Authorization: Bearer <token>` to CineX backend ([RecoBackend]) requests.
 *
 * Reads the Supabase auth session (the same one AuthManager uses). It takes a [Provider]
 * so it can be injected into the OkHttp interceptor and the image loader without a
 * dependency cycle (the Supabase client itself is built on OkHttp).
 *
 * Returns `null` when signed out; callers then send the request unauthenticated.
 */
@Singleton
class RecoAuthTokenProvider @Inject constructor(
    private val auth: Provider<Auth>,
) {
    fun currentToken(): String? = runCatching {
        auth.get().currentAccessTokenOrNull()
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
