package com.shadowsiul.pandalauncher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Turns the screen off. Android only lets an ordinary app do that through an accessibility service.
 * This one asks for no events and no window content, so it can't see what is on the screen.
 */
class ScreenOffService : AccessibilityService() {
    override fun onServiceConnected() {
        running = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        private const val LOCK_SCREEN = 8 // GLOBAL_ACTION_LOCK_SCREEN, added in Android 9
        private var running: ScreenOffService? = null

        val supported: Boolean get() = Build.VERSION.SDK_INT >= 28

        /** Whether the user has switched the service on in Android's accessibility settings. */
        fun isAllowed(context: Context): Boolean {
            val on = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val me = ComponentName(context, ScreenOffService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        fun turnOff(): Boolean = running?.performGlobalAction(LOCK_SCREEN) ?: false
    }
}

/** Recognises two quick taps in about the same place. Plain Kotlin so it can be unit tested. */
class DoubleTap(private val maxTap: Long, private val maxGap: Long, private val maxDistance: Float) {
    private var lastUp = Long.MIN_VALUE / 2
    private var lastX = 0f
    private var lastY = 0f

    /** Reports a finished tap. True when it completes a double tap. */
    fun tap(down: Long, up: Long, x: Float, y: Float): Boolean {
        if (up - down > maxTap) {
            reset()
            return false
        }
        val near = Math.hypot((x - lastX).toDouble(), (y - lastY).toDouble()) <= maxDistance
        if (down - lastUp <= maxGap && near) {
            reset()
            return true
        }
        lastUp = up
        lastX = x
        lastY = y
        return false
    }

    fun reset() {
        lastUp = Long.MIN_VALUE / 2
    }
}
