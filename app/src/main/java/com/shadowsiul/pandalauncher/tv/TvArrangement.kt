package com.shadowsiul.pandalauncher.tv

/** An app as the home screen needs it. [key] is its package and activity, and stays the same across updates. */
data class TvApp(val key: String, val label: String, val isSystem: Boolean) {
    val packageName get() = key.substringBefore('/')
}

/** What the user has arranged. Pure logic, unit tested. */
data class Home(val favorites: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {

    /** Favorites in the user's order. One whose app is missing right now keeps its place for later. */
    fun favoriteApps(all: List<TvApp>): List<TvApp> {
        val byKey = all.associateBy { it.key }
        return favorites.mapNotNull { byKey[it] }
    }

    fun otherApps(all: List<TvApp>): List<TvApp> = all.filter { it.key !in favorites && it.key !in hidden }

    fun addFavorite(key: String) = if (key in favorites) this else copy(favorites = favorites + key, hidden = hidden - key)

    fun removeFavorite(key: String) = copy(favorites = favorites - key)

    fun hide(key: String) = copy(favorites = favorites - key, hidden = hidden + key)

    /** Swaps a favorite with the one shown [by] places along. Stays put at the ends. */
    fun move(key: String, by: Int, all: List<TvApp>): Home {
        val shown = favoriteApps(all).map { it.key }
        val from = shown.indexOf(key)
        val other = shown.getOrNull(from + by)
        if (from < 0 || other == null) return this
        return copy(favorites = favorites.map { if (it == key) other else if (it == other) key else it })
    }

    companion object {
        /** Apps people usually open first on a TV, by package name. */
        private val POPULAR = listOf(
            "com.google.android.youtube.tv", "com.liskovsoft.smarttubetv", "org.smarttube", "com.google.android.youtube",
            "com.netflix.ninja", "com.netflix.mediaclient", "com.amazon.amazonvideo.livingroom", "com.amazon.avod",
            "com.disney.disneyplus", "com.wbd.stream", "com.hulu", "com.plexapp.android", "org.jellyfin.androidtv",
            "org.xbmc.kodi", "org.videolan.vlc", "com.spotify.tv.android",
        )

        /** Something useful to begin with. Empty if none of the usual apps are installed. */
        fun starter(all: List<TvApp>): Home {
            val found = POPULAR.mapNotNull { name ->
                all.firstOrNull { it.packageName == name || it.packageName.startsWith("$name.") }?.key
            }
            return Home(favorites = found.distinct().take(5))
        }

        /** One entry per app: its TV version where it has one, then in alphabetical order. */
        fun tidy(tv: List<TvApp>, regular: List<TvApp>): List<TvApp> {
            val tvPackages = tv.map { it.packageName }.toSet()
            return (tv + regular.filter { it.packageName !in tvPackages }).distinctBy { it.key }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        }
    }
}
