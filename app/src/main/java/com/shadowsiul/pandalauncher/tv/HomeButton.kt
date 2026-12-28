package com.shadowsiul.pandalauncher.tv

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.shadowsiul.pandalauncher.LauncherActivity

/**
 * Brings Panda forward whenever the device's own home screen appears, for projectors whose Home button always
 * opens that one. Off until the user allows it in Android's accessibility settings. It's told which screen
 * was opened, by name. It can't see what is on it.
 */
class HomeButtonService : AccessibilityService() {
    private var homes = emptySet<String>()

    override fun onServiceConnected() {
        homes = TvApps.otherHomes(this).map { it.key }.toSet()
        // The device's own home screen came first while starting up.
        if (TvMode.isOn(this) && SystemClock.elapsedRealtime() < JUST_STARTED) showPanda()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val app = event.packageName?.toString() ?: return
        if (app == packageName) return
        if (gate.opened(app, event.className?.toString().orEmpty(), homes) && TvMode.isOn(this)) showPanda()
    }

    override fun onInterrupt() {}

    private fun showPanda() {
        try {
            startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setComponent(ComponentName(this, LauncherActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: RuntimeException) {
            // Blocked by the device. Its own home screen stays.
        }
    }

    companion object {
        private const val JUST_STARTED = 3 * 60 * 1000L
        val gate = HomeGate()

        /** Whether the user has switched the service on in Android's accessibility settings. */
        fun isAllowed(context: Context): Boolean {
            val on = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val me = ComponentName(context, HomeButtonService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}

/** Decides when to step in. Pure logic, unit tested. */
class HomeGate {
    private var invited: String? = null

    /** The user chose this home screen from Panda's menu, so leave it alone until they go somewhere else. */
    fun invite(packageName: String) {
        invited = packageName
    }

    /** True if Panda should come forward. Other screens of the same app, such as its HDMI input, are left alone. */
    fun opened(packageName: String, screen: String, homes: Set<String>): Boolean {
        if (packageName == invited || packageName in IGNORED) return false
        invited = null
        return "$packageName/$screen" in homes
    }

    private companion object {
        /** Bars, volume and pop-ups that show on top without leaving the current app. */
        val IGNORED = setOf("com.android.systemui", "android")
    }
}
