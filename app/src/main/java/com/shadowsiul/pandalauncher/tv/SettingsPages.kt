package com.shadowsiul.pandalauncher.tv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Opens Android's settings pages on TVs. There, the usual shortcuts often lead to a placeholder that only says
 * "You don't have an app that can do this", or to the maker's own menu, while the real page still exists.
 */
object SettingsPages {
    private val PACKAGES = listOf("com.android.tv.settings", "com.google.android.tv.settings", "com.android.settings")

    /** Every page another app may open, as package/activity. */
    fun all(context: Context): List<String> = PACKAGES.flatMap { name ->
        try {
            context.packageManager.getPackageInfo(name, PackageManager.GET_ACTIVITIES).activities.orEmpty()
                .filter { it.exported && it.isEnabled && it.permission == null }.map { "${it.packageName}/${it.name}" }
        } catch (e: PackageManager.NameNotFoundException) {
            emptyList()
        }
    }.distinct()

    /** Tries the shortcut if it leads somewhere real, then a page with this [word] in its name. False if neither opens. */
    fun open(activity: Activity, intent: Intent, word: String): Boolean {
        val answers = activity.packageManager.queryIntentActivities(intent, 0)
            .map { "${it.activityInfo.packageName}/${it.activityInfo.name}" }.filterNot { PageNames.isPlaceholder(it) }
        return answers.any { start(activity, Intent(intent), it) } ||
            PageNames.matching(all(activity), word).any { start(activity, Intent(Intent.ACTION_MAIN), it) }
    }

    /** Android's own settings, even where the maker's menu answers to that name. */
    fun openMain(activity: Activity) =
        PageNames.matching(all(activity), "MainSettings").any { start(activity, Intent(Intent.ACTION_MAIN), it) } ||
            open(activity, Intent(Settings.ACTION_SETTINGS), "Settings")

    fun start(activity: Activity, intent: Intent, page: String): Boolean = try {
        activity.startActivity(intent.setComponent(ComponentName(page.substringBefore('/'), page.substringAfter('/'))))
        true
    } catch (e: RuntimeException) { // Not allowed, or not really there.
        false
    }
}

/** Tells settings pages apart by name. Pure logic, unit tested. */
object PageNames {
    fun isPlaceholder(page: String) = page.contains("stub", ignoreCase = true)

    /** Pages named after [word], the plainest name first, so Accessibility comes before AccessibilityShortcut. */
    fun matching(pages: List<String>, word: String) =
        pages.filter { it.substringAfterLast('.').contains(word, ignoreCase = true) && !isPlaceholder(it) }
            .sortedBy { it.substringAfterLast('.').length }

    /** "com.x/.a.AccessibilityShortcutActivity" becomes "Accessibility Shortcut". */
    fun title(page: String) = page.substringAfterLast('.').substringAfterLast('$').removeSuffix("Activity")
        .replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").ifEmpty { page }
}
