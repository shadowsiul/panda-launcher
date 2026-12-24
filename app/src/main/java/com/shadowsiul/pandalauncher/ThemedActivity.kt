package com.shadowsiul.pandalauncher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration

enum class AppTheme(val label: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.look_light),
    DARK(R.string.look_dark),
}

/** Shows a screen in the theme picked in settings, whatever the phone itself is using. */
abstract class ThemedActivity : Activity() {
    private lateinit var shownTheme: AppTheme

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        shownTheme = PandaPrefs(base).theme
        val night = when (shownTheme) {
            AppTheme.SYSTEM -> return
            AppTheme.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            AppTheme.DARK -> Configuration.UI_MODE_NIGHT_YES
        }
        val type = base.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()
        applyOverrideConfiguration(Configuration().apply {
            fontScale = 0f // 0 means "leave alone", so the phone's text size still applies.
            uiMode = type or night
        })
    }

    override fun onStart() {
        super.onStart()
        if (PandaPrefs(this).theme != shownTheme) recreate()
    }
}
