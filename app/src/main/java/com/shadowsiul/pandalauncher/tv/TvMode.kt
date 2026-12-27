package com.shadowsiul.pandalauncher.tv

import android.app.Activity
import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import com.shadowsiul.pandalauncher.R

/** Decides between the TV layout and the one for phones and tablets. */
object TvMode {
    enum class Setting(val label: Int) { AUTO(R.string.tv_auto), ON(R.string.tv_on), OFF(R.string.tv_off) }

    private fun prefs(context: Context) = context.getSharedPreferences("tv_mode", Context.MODE_PRIVATE)

    fun setting(context: Context): Setting =
        prefs(context).getString("setting", null).let { saved -> Setting.values().firstOrNull { it.name == saved } } ?: Setting.AUTO

    private fun save(context: Context, setting: Setting) =
        prefs(context).edit().putString("setting", setting.name).putBoolean("asked", true).apply()

    fun isOn(context: Context): Boolean = when (setting(context)) {
        Setting.ON -> true
        Setting.OFF -> false
        Setting.AUTO -> {
            val packages = context.packageManager
            val mode = (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType
            looksLikeTv(
                tv = mode == Configuration.UI_MODE_TYPE_TELEVISION || packages.hasSystemFeature(PackageManager.FEATURE_LEANBACK),
                touch = packages.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
                motion = packages.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER),
                phone = packages.hasSystemFeature(PackageManager.FEATURE_TELEPHONY),
            )
        }
    }

    /**
     * Many projectors run ordinary Android, and some even claim to have a touchscreen. Phones and tablets
     * know which way up they are, so without that sensor it isn't one.
     */
    fun looksLikeTv(tv: Boolean, touch: Boolean, motion: Boolean, phone: Boolean) = tv || !touch || (!motion && !phone)

    fun choose(activity: Activity, theme: Int, onChanged: () -> Unit) {
        val now = setting(activity)
        AlertDialog.Builder(activity, theme).setTitle(R.string.tv_layout)
            .setSingleChoiceItems(Setting.values().map { activity.getString(it.label) }.toTypedArray(), now.ordinal) { dialog, i ->
                dialog.dismiss()
                if (i != now.ordinal) {
                    save(activity, Setting.values()[i])
                    onChanged()
                }
            }.show()
    }

    /** For a TV that was taken for a tablet: the first press of an arrow button offers the TV layout, once. */
    fun offer(activity: Activity, event: KeyEvent, onChanged: () -> Unit): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.keyCode !in ARROWS) return false
        if (setting(activity) != Setting.AUTO || prefs(activity).getBoolean("asked", false)) return false
        prefs(activity).edit().putBoolean("asked", true).apply()
        AlertDialog.Builder(activity).setTitle(R.string.tv_ask_title).setMessage(R.string.tv_ask)
            .setPositiveButton(R.string.tv_switch) { _, _ ->
                save(activity, Setting.ON)
                onChanged()
            }
            .setNegativeButton(R.string.tv_no, null).show()
        return true
    }

    private val ARROWS = KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER
}
