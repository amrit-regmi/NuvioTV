package com.nuvio.tv.ui.theme

import androidx.annotation.DrawableRes
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.AppTheme

@get:DrawableRes
val AppTheme.brandWordmarkResource: Int
    // CineX: one wordmark for every theme (upstream's per-theme art is Nuvio-branded).
    get() = R.drawable.app_logo_wordmark
