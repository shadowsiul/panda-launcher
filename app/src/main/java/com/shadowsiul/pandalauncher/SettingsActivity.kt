package com.shadowsiul.pandalauncher

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.shadowsiul.pandalauncher.tv.TvMode
import java.io.File

/** Settings shared between the settings screen and the home screen. */
class PandaPrefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Stops anything on the home screen from being moved, added, resized or removed by hand. */
    var locked: Boolean
        get() = prefs.getBoolean("locked", false)
        set(value) = prefs.edit().putBoolean("locked", value).apply()

    /** Double-tapping an empty spot turns the screen off. */
    var doubleTapOff: Boolean
        get() = prefs.getBoolean("double_tap_off", false)
        set(value) = prefs.edit().putBoolean("double_tap_off", value).apply()

    /** The wallpaper slides as you change page. Otherwise it stays as it was in the preview. */
    var scrollWallpaper: Boolean
        get() = prefs.getBoolean("scroll_wallpaper", false)
        set(value) = prefs.edit().putBoolean("scroll_wallpaper", value).apply()

    var theme: AppTheme
        get() = prefs.getString("theme", null).let { saved -> AppTheme.values().firstOrNull { it.name == saved } }
            ?: AppTheme.SYSTEM
        set(value) = prefs.edit().putString("theme", value.name).apply()

    var showTabs: Boolean
        get() = prefs.getBoolean("show_tabs", true)
        set(value) = prefs.edit().putBoolean("show_tabs", value).apply()

    var drawer: DrawerConfig
        get() = DrawerConfig.decode(prefs.getString("drawer", null))
        set(value) = prefs.edit().putString("drawer", value.encode()).apply()

    /** Look for a new version once a day. */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean("auto_update_check", true)
        set(value) = prefs.edit().putBoolean("auto_update_check", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0)
        set(value) = prefs.edit().putLong("last_update_check", value).apply()

    /** The newest version the user has already been told about. */
    var offeredUpdate: Int
        get() = prefs.getInt("offered_update", 0)
        set(value) = prefs.edit().putInt("offered_update", value).apply()

    fun grid(): Pair<Int, Int> {
        if (prefs.contains(COLS)) return prefs.getInt(COLS, 5) to prefs.getInt(ROWS, 6)
        // Never set here: use the size the home screen already has, or the default for this device.
        LayoutStore(homeFile(context)).load()?.let { return it.cols to it.rows }
        return if (context.resources.configuration.smallestScreenWidthDp >= 600) 6 to 6 else 5 to 6
    }

    fun setGrid(cols: Int, rows: Int) =
        prefs.edit().putInt(COLS, cols.coerceIn(COL_RANGE)).putInt(ROWS, rows.coerceIn(ROW_RANGE)).apply()

    companion object {
        val COL_RANGE = 3..8
        val ROW_RANGE = 3..9
        private const val COLS = "cols"
        private const val ROWS = "rows"

        fun homeFile(context: Context) = File(context.filesDir, "home.json")
    }
}

/** Panda Settings, opened from the home screen menu or the app drawer. */
class SettingsActivity : ThemedActivity() {
    private lateinit var prefs: PandaPrefs
    private lateinit var homeStatus: TextView
    private lateinit var updater: Updater
    private var apps: Apps? = null

    /** Bring one part of the screen up to date with the saved settings. */
    private val refreshers = ArrayList<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PandaPrefs(this)
        updater = Updater(this)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(24), dp(8), dp(24))
            addView(text(R.string.settings, 28f, R.color.ink).apply { setPadding(dp(16), dp(8), dp(16), dp(16)) })

            homeStatus = text(R.string.home_app_other, 14f, R.color.ink_soft)
            addView(row(R.string.set_default, homeStatus) { chooseHomeApp() })

            addView(row(R.string.theme, text(prefs.theme.label, 14f, R.color.ink_soft)) { chooseTheme() })
            val tvLayout = text(R.string.tv_layout_hint, 14f, R.color.ink_soft)
            refreshers += { tvLayout.text = getString(TvMode.setting(this@SettingsActivity).label) + ". " + getString(R.string.tv_layout_hint) }
            // The home screen changes over when it next comes into view.
            addView(row(R.string.tv_layout, tvLayout) { TvMode.choose(this@SettingsActivity, 0) { refresh() } })
            addView(toggle(R.string.scroll_wallpaper, { prefs.scrollWallpaper }, { getString(R.string.scroll_wallpaper_hint) }) {
                prefs.scrollWallpaper = !prefs.scrollWallpaper
            })
            addView(toggle(R.string.lock_layout, { prefs.locked }, { getString(R.string.lock_hint) }) {
                prefs.locked = !prefs.locked
            })
            if (ScreenOffService.supported) {
                addView(toggle(R.string.double_tap, ::doubleTapWorks, {
                    getString(
                        if (prefs.doubleTapOff && !doubleTapWorks()) R.string.double_tap_unfinished
                        else R.string.double_tap_hint
                    )
                }, ::switchDoubleTap))
            }

            addView(heading(R.string.app_drawer))
            addView(toggle(R.string.show_tabs, { prefs.showTabs }, { getString(R.string.show_tabs_hint) }) {
                prefs.showTabs = !prefs.showTabs
            })
            val hiddenCount = text(R.string.hidden_none, 14f, R.color.ink_soft)
            refreshers += {
                val n = prefs.drawer.hidden.size
                hiddenCount.text = if (n == 0) getString(R.string.hidden_none) else getString(R.string.hidden_count, n)
            }
            addView(row(R.string.hidden_apps, hiddenCount) { chooseHidden() })
            addView(row(R.string.reset_tabs, text(R.string.reset_tabs_hint, 14f, R.color.ink_soft)) { confirmResetTabs() })

            addView(heading(R.string.grid_size))
            addView(stepper(R.string.columns, PandaPrefs.COL_RANGE, prefs.grid().first) { prefs.setGrid(it, prefs.grid().second) })
            addView(stepper(R.string.rows, PandaPrefs.ROW_RANGE, prefs.grid().second) { prefs.setGrid(prefs.grid().first, it) })
            addView(text(R.string.grid_hint, 14f, R.color.ink_soft).apply {
                setPadding(dp(16), dp(8), dp(16), 0)
                refreshers += { text = getString(if (prefs.locked) R.string.grid_locked else R.string.grid_hint) }
            })

            addView(heading(R.string.updates))
            val version = text(R.string.version, 14f, R.color.ink_soft)
            version.text = getString(R.string.version, Updater.installedName(this@SettingsActivity))
            addView(row(R.string.update_check, version) { updater.checkNow() })
            addView(toggle(R.string.update_auto, { prefs.autoUpdateCheck }, { getString(R.string.update_auto_hint) }) {
                prefs.autoUpdateCheck = !prefs.autoUpdateCheck
            })
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(getColor(R.color.panel))
            addView(list, ViewGroup.LayoutParams(match, wrap))
        })
    }

    override fun onDestroy() {
        apps?.stop()
        super.onDestroy()
    }

    private fun heading(id: Int) = text(id, 14f, R.color.accent).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(16), dp(24), dp(16), dp(4))
    }

    private fun row(title: Int, subtitle: TextView, onTap: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        setBackgroundResource(R.drawable.menu_row)
        addView(text(title, 17f, R.color.ink))
        addView(subtitle)
        setOnClickListener { onTap() }
    }

    private fun chooseTheme() {
        val names = AppTheme.values().map { getString(it.label) }.toTypedArray()
        AlertDialog.Builder(this).setTitle(R.string.theme)
            .setSingleChoiceItems(names, prefs.theme.ordinal) { dialog, which ->
                dialog.dismiss()
                if (which != prefs.theme.ordinal) {
                    prefs.theme = AppTheme.values()[which]
                    recreate() // The home screen does the same when it next comes into view.
                }
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun confirmResetTabs() {
        AlertDialog.Builder(this).setTitle(R.string.reset_tabs).setMessage(R.string.reset_tabs_confirm)
            .setPositiveButton(R.string.reset) { _, _ -> prefs.drawer = prefs.drawer.resetTabs() }
            .setNegativeButton(R.string.cancel, null).show()
    }

    /** The app list is only loaded once someone opens the hidden apps picker. */
    private fun chooseHidden() {
        apps?.let { if (it.list.isNotEmpty()) showHidden(it.list) }
        if (apps != null) return
        apps = Apps(applicationContext, homeStatus.dp(36)).also { a ->
            var shown = false
            a.onChanged = { complete ->
                if (complete && !shown && !isFinishing) {
                    shown = true
                    showHidden(a.list)
                }
            }
            a.start(emptySet())
        }
    }

    private fun showHidden(all: List<AppEntry>) {
        val before = prefs.drawer.hidden
        val sorted = all.sortedBy { it.key !in before } // Hidden ones first, the rest stay alphabetical.
        val listView = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            divider = null
            adapter = object : ArrayAdapter<String>(
                this@SettingsActivity, android.R.layout.simple_list_item_multiple_choice, sorted.map { it.label }
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent) as TextView
                    val icon = BitmapDrawable(resources, sorted[position].icon)
                    v.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
                    v.compoundDrawablePadding = dp(16)
                    return v
                }
            }
            sorted.forEachIndexed { i, app -> setItemChecked(i, app.key in before) }
        }
        AlertDialog.Builder(this).setTitle(R.string.hidden_apps).setView(listView)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val checked = sorted.filterIndexed { i, _ -> listView.isItemChecked(i) }.map { it.key }
                val listed = sorted.map { it.key }.toSet()
                // Keep hidden apps that aren't available right now, such as those in a paused work profile.
                prefs.drawer = prefs.drawer.copy(hidden = (before - listed) + checked)
                refresh()
            }.show()
    }

    override fun onResume() {
        super.onResume()
        val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        val isUs = home?.activityInfo?.packageName == packageName
        homeStatus.text = getString(if (isUs) R.string.home_app_us else R.string.home_app_other)
        refresh()
    }

    private fun refresh() = refreshers.forEach { it() }

    private fun doubleTapWorks() = prefs.doubleTapOff && ScreenOffService.isAllowed(this)

    private fun switchDoubleTap() {
        if (doubleTapWorks()) {
            prefs.doubleTapOff = false
            return
        }
        prefs.doubleTapOff = true
        if (ScreenOffService.isAllowed(this)) return
        AlertDialog.Builder(this)
            .setTitle(R.string.double_tap)
            .setMessage(R.string.double_tap_explain)
            .setPositiveButton(R.string.open_accessibility) { _, _ -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNeutralButton(R.string.app_info) { _, _ ->
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            .setNegativeButton(R.string.cancel) { _, _ ->
                prefs.doubleTapOff = false
                refresh()
            }
            .show()
    }

    private fun chooseHomeApp() = open(Intent(Settings.ACTION_HOME_SETTINGS))

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.not_supported, Toast.LENGTH_LONG).show()
        }
    }

    private fun text(id: Int, size: Float, color: Int) = TextView(this).apply {
        text = getString(id)
        textSize = size
        setTextColor(getColor(color))
    }

    /** A row with a title, an explanation and a switch. Tapping anywhere on it counts. */
    private fun toggle(label: Int, isOn: () -> Boolean, hint: () -> String, onTap: () -> Unit): View {
        val hintView = text(label, 14f, R.color.ink_soft)
        val switch = Switch(this).apply {
            isClickable = false // The whole row handles the tap.
            isFocusable = false
            contentDescription = getString(label)
        }
        refreshers += {
            switch.isChecked = isOn()
            hintView.text = hint()
        }
        return LinearLayout(this).apply {
            setGravity(Gravity.CENTER_VERTICAL)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundResource(R.drawable.menu_row)
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, dp(16), 0)
                addView(text(label, 17f, R.color.ink))
                addView(hintView)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch)
            setOnClickListener {
                onTap()
                refresh()
            }
        }
    }

    /** A row with minus and plus buttons around a number. */
    private fun stepper(label: Int, range: IntRange, start: Int, onChange: (Int) -> Unit): View {
        var value = start
        val number = text(label, 18f, R.color.ink).apply { gravity = Gravity.CENTER }
        fun button(symbol: String, description: Int) = text(label, 22f, R.color.accent).apply {
            text = symbol
            gravity = Gravity.CENTER
            contentDescription = getString(description, getString(label))
            setBackgroundResource(R.drawable.step_button)
        }
        val minus = button("−", R.string.fewer)
        val plus = button("+", R.string.more)
        fun show() {
            number.text = value.toString()
            for ((b, on) in listOf(minus to (value > range.first), plus to (value < range.last))) {
                b.isEnabled = on && !prefs.locked
                b.alpha = if (b.isEnabled) 1f else 0.35f
            }
        }
        fun step(by: Int) {
            value = (value + by).coerceIn(range)
            show()
            onChange(value)
        }
        minus.setOnClickListener { step(-1) }
        plus.setOnClickListener { step(1) }
        refreshers += ::show
        return LinearLayout(this).apply {
            setGravity(Gravity.CENTER_VERTICAL)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(text(label, 17f, R.color.ink), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(minus, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(number, LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(plus, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
    }
}
