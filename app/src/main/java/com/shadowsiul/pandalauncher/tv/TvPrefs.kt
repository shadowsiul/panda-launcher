package com.shadowsiul.pandalauncher.tv

import android.content.Context

class TvPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)

    /** Null until something has been saved. */
    var home: Home?
        get() {
            val favorites = prefs.getString("favorites", null) ?: return null
            return Home(lines(favorites), lines(prefs.getString("hidden", "")).toSet())
        }
        set(value) {
            val home = value ?: return
            prefs.edit().putString("favorites", home.favorites.joinToString("\n"))
                .putString("hidden", home.hidden.joinToString("\n")).apply()
        }

    var columns: Int
        get() = prefs.getInt("columns", 6).coerceIn(COLUMNS)
        set(value) = prefs.edit().putInt("columns", value).apply()

    /** A number from [Backgrounds.COLORS], or [Backgrounds.PHOTO]. */
    var background: Int
        get() = prefs.getInt("background", 0)
        set(value) = prefs.edit().putInt("background", value).apply()

    /** Goes up with every new photo, so the home screen knows to load it. */
    var photoNumber: Int
        get() = prefs.getInt("photo_number", 0)
        set(value) = prefs.edit().putInt("photo_number", value).apply()

    /** The app list from last time, so the home screen can appear before Android has been asked for a new one. */
    var lastApps: List<TvApp>
        get() = lines(prefs.getString("apps", "")).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size == 3) TvApp(parts[0], parts[1], parts[2] == "1") else null
        }
        set(value) = prefs.edit().putString(
            "apps", value.joinToString("\n") { "${it.key}\t${it.label}\t${if (it.isSystem) 1 else 0}" }).apply()

    private fun lines(text: String?) = text.orEmpty().split('\n').filter { it.isNotEmpty() }

    companion object {
        val COLUMNS = 4..8
    }
}
