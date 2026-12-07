package com.maxstream.tv.core

data class AppSettings(
    val language: String = "ar", val theme: String = "DARK", val accent: String = "CYAN",
    val activeIconColor: String = "CYAN",
    val cardSize: String = "MEDIUM", val cardShape: String = "LANDSCAPE", val sortOrder: String = "PROVIDER", val pageSize: Int = 40,
    val dynamicBackdrop: Boolean = true, val dim: Float = 0.68f,
    // Cinematic home controls introduced in v2.6.0.
    val showHero: Boolean = true, val heroAutoPlay: Boolean = true,
    val heroIntervalSeconds: Int = 7, val pauseHeroOnRemote: Boolean = true,
    val showHeroIndicators: Boolean = true,
    val sidebarExpandOnFocus: Boolean = true, val sidebarAlwaysExpanded: Boolean = false,
    val showClock: Boolean = true, val showPlaylistButton: Boolean = true,
    val restoreHomeFocus: Boolean = true,
    val sections: List<String> = listOf("LIVE", "VOD", "SERIES", "FAVORITES", "SEARCH", "SETTINGS"),
    val hiddenCategories: List<String> = emptyList(), val parentalEnabled: Boolean = false,
    val bufferSeconds: Int = 30, val maxVideoHeight: Int = 0, val externalPlayer: Boolean = false,
    val autoRefreshHours: Int = 0, val tmdbKey: String = "", val subtitleKey: String = "",
    val subtitleLanguage: String = "ar", val subtitleSize: Float = 24f,
    val subtitleColor: String = "WHITE", val subtitleOffsetMs: Long = 0,
    val subtitlePosition: String = "BOTTOM"
)
