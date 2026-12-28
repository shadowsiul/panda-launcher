package com.shadowsiul.pandalauncher.tv

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import com.shadowsiul.pandalauncher.PandaPrefs
import com.shadowsiul.pandalauncher.R
import com.shadowsiul.pandalauncher.Updater
import com.shadowsiul.pandalauncher.dp
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The home screen for TVs and projectors: favorites and all apps as big tiles, used with a remote.
 * LauncherActivity shows this instead of its pages when TvMode is on, and passes on what happens to it.
 */
class TvHome(private val activity: Activity) {
    private val prefs = TvPrefs(activity)
    private val shared = PandaPrefs(activity)
    private val apps = TvApps(activity.applicationContext)
    private val updater = Updater(activity)

    private lateinit var scroll: HomeScroll
    private lateinit var favoritesTitle: TextView
    private lateinit var favorites: TileGrid
    private lateinit var othersTitle: TextView
    private lateinit var others: TileGrid
    private lateinit var optionsButton: TextView

    private var all = emptyList<TvApp>()
    private var home = Home()
    private var moving: String? = null
    private var shownBackground: String? = null

    // ---- Lifecycle ----

    fun create() {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) // It has its own background.
        buildViews()
        showBackground()
        // Last time's list appears straight away. The real one replaces it if anything changed.
        home = prefs.home ?: Home()
        all = prefs.lastApps
        showApps()
        focusFirst()
        reload()
        activity.registerReceiver(appChanges, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        activity.registerReceiver(storageChanges, IntentFilter(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE))
    }

    fun start() {
        showBackground()
        updater.checkQuietly()
    }

    fun stop() = stopMoving()

    fun destroy() {
        activity.unregisterReceiver(appChanges)
        activity.unregisterReceiver(storageChanges)
        apps.stop()
    }

    /** The Home button was pressed while already here. */
    fun homePressed() {
        stopMoving()
        focusFirst()
        scroll.smoothScrollTo(0, 0)
    }

    fun backPressed() {
        if (moving != null) return stopMoving()
        focusFirst() // Home is the bottom of the stack, so Back never leaves it.
        scroll.smoothScrollTo(0, 0)
    }

    private val appChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            apps.forget(intent.data?.schemeSpecificPart ?: return)
            // An update removes the old version first. The new one follows in a moment.
            if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) || intent.action != Intent.ACTION_PACKAGE_REMOVED) {
                reload(redraw = true)
            }
        }
    }

    /** Apps on a USB drive or card became available. */
    private val storageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reload()
    }

    // ---- Views ----

    private fun buildViews() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        scroll = HomeScroll(activity)
        val side = scroll.dp(48)

        val time = TextClock(activity).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 40f
            setTextColor(INK)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            includeFontPadding = false
        }
        val date = TextClock(activity).apply {
            val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd")
            format12Hour = pattern
            format24Hour = pattern
            textSize = 16f
            setTextColor(INK_SOFT)
        }
        val clock = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(time)
            addView(date)
        }
        optionsButton = pill(R.string.tv_options) { showOptions() }
        val header = LinearLayout(activity).apply {
            setGravity(Gravity.CENTER_VERTICAL)
            addView(clock, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(optionsButton)
            addView(pill(R.string.tv_device_settings) { if (!SettingsPages.openMain(activity)) toast(R.string.not_supported) },
                LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = scroll.dp(10) })
        }
        favoritesTitle = heading(R.string.tv_favorites)
        favorites = TileGrid(activity, prefs.columns)
        othersTitle = heading(R.string.tv_apps)
        others = TileGrid(activity, prefs.columns)

        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(side, scroll.dp(28), side, scroll.dp(36))
            addView(header, LinearLayout.LayoutParams(match, wrap))
            addView(favoritesTitle)
            addView(favorites, LinearLayout.LayoutParams(match, wrap))
            addView(othersTitle)
            addView(others, LinearLayout.LayoutParams(match, wrap))
        }
        scroll.addView(page, ViewGroup.LayoutParams(match, wrap))
        @Suppress("DEPRECATION") // The replacement needs Android 11.
        scroll.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        activity.setContentView(scroll)
    }

    private fun heading(id: Int) = TextView(activity).apply {
        text = activity.getString(id)
        textSize = 16f
        setTextColor(INK_SOFT)
        setPadding(0, dp(22), 0, dp(10))
    }

    private fun pill(id: Int, onTap: () -> Unit) = TextView(activity).apply {
        text = activity.getString(id)
        textSize = 15f
        setTextColor(activity.getColorStateList(R.color.tv_pill_text))
        setBackgroundResource(R.drawable.tv_pill)
        setPadding(dp(18), dp(9), dp(18), dp(9))
        isFocusable = true
        setOnClickListener { onTap() }
    }

    /** Only touches the screen when the picture is a different one. */
    private fun showBackground() {
        val number = prefs.background
        val wanted = if (number == Backgrounds.PHOTO) "photo ${prefs.photoNumber}" else "color $number"
        if (wanted == shownBackground) return
        shownBackground = wanted
        if (number != Backgrounds.PHOTO) {
            activity.window.setBackgroundDrawable(Backgrounds.color(number))
            return
        }
        thread {
            val photo = try {
                Backgrounds.loadPhoto(activity.applicationContext)
            } catch (e: OutOfMemoryError) {
                null
            }
            activity.runOnUiThread {
                if (activity.isDestroyed || shownBackground != wanted) return@runOnUiThread
                activity.window.setBackgroundDrawable(photo?.let { BitmapDrawable(activity.resources, it) } ?: Backgrounds.color(0))
            }
        }
    }

    // ---- Apps ----

    /** Asks Android for the current apps. The screen only changes if they did, or if [redraw] says a tile might have. */
    private fun reload(redraw: Boolean = false) = apps.load { list ->
        if (activity.isDestroyed) return@load
        val first = prefs.home == null
        if (first && list.isNotEmpty()) {
            home = Home.starter(list)
            prefs.home = home
        }
        if (list != all) prefs.lastApps = list
        if (list != all || first || redraw) {
            all = list
            showApps()
            if (first) focusFirst()
        }
    }

    private fun showApps() {
        val focused = focusedKey()
        val mine = home.favoriteApps(all)
        fill(favorites, mine)
        fill(others, home.otherApps(all))
        favoritesTitle.visibility = if (mine.isEmpty()) View.GONE else View.VISIBLE
        othersTitle.visibility = if (others.childCount == 0) View.GONE else View.VISIBLE
        if (focused != null) (tile(focused) ?: firstTile() ?: optionsButton).requestFocus()
    }

    private fun fill(grid: TileGrid, list: List<TvApp>) {
        grid.removeAllViews()
        for (app in list) {
            grid.addView(TileView(activity, app.label).apply {
                tag = app.key
                onSized = { w, h -> apps.picture(app, w, h) { picture = it } }
                setOnClickListener { if (this@TvHome.moving != null) stopMoving() else launch(app) }
                setOnLongClickListener { showTileMenu(app); true }
            })
        }
    }

    private fun focusedKey() = (activity.currentFocus as? TileView)?.tag as? String

    private fun tile(key: String): View? =
        listOf(favorites, others).firstNotNullOfOrNull { grid ->
            (0 until grid.childCount).map { grid.getChildAt(it) }.firstOrNull { it.tag == key }
        }

    private fun firstTile(): View? = favorites.getChildAt(0) ?: others.getChildAt(0)

    private fun focusFirst() {
        (firstTile() ?: optionsButton).requestFocus()
    }

    private fun change(next: Home) {
        if (next == home) return
        home = next
        prefs.home = next
        showApps()
    }

    private fun launch(app: TvApp) {
        if (!apps.launch(app)) toast(R.string.app_unavailable)
    }

    // ---- Remote control ----

    /** True if the button was dealt with here. */
    fun key(event: KeyEvent): Boolean {
        val key = moving
        if (key != null) {
            val by = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                KeyEvent.KEYCODE_DPAD_UP -> -prefs.columns
                KeyEvent.KEYCODE_DPAD_DOWN -> prefs.columns
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0
                else -> return false
            }
            if (by == 0) {
                if (event.action == KeyEvent.ACTION_UP) stopMoving()
            } else if (event.action == KeyEvent.ACTION_DOWN) {
                change(home.move(key, by, all))
                (tile(key) as? TileView)?.moving = true
            }
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_UP) {
                val app = focusedKey()?.let { k -> all.firstOrNull { it.key == k } }
                if (app != null) showTileMenu(app) else showOptions()
            }
            return true
        }
        return false
    }

    private fun startMoving(app: TvApp) {
        moving = app.key
        (tile(app.key) as? TileView)?.apply {
            requestFocus()
            moving = true
        }
        toast(R.string.tv_move_hint)
    }

    private fun stopMoving() {
        val key = moving ?: return
        moving = null
        (tile(key) as? TileView)?.moving = false
    }

    // ---- Menus ----

    private fun showTileMenu(app: TvApp) {
        val menu = ArrayList<Pair<Int, () -> Unit>>()
        menu += R.string.tv_open to { launch(app) }
        if (app.key in home.favorites) {
            if (home.favoriteApps(all).size > 1) menu += R.string.tv_move to { startMoving(app) }
            menu += R.string.tv_remove_favorite to { change(home.removeFavorite(app.key)) }
        } else {
            menu += R.string.tv_add_favorite to { change(home.addFavorite(app.key)) }
        }
        menu += R.string.tv_hide to {
            change(home.hide(app.key))
            toast(R.string.tv_hidden_hint)
        }
        val about = Uri.fromParts("package", app.packageName, null)
        menu += R.string.app_info to { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, about)) }
        if (!app.isSystem) menu += R.string.uninstall to { open(Intent(Intent.ACTION_DELETE, about)) }
        choose(app.label, menu.map { activity.getString(it.first) to it.second })
    }

    private fun showOptions(): Unit = choose(
        activity.getString(R.string.tv_options), listOf(
            activity.getString(R.string.tv_background) to { open(Intent(activity, BackgroundActivity::class.java)) },
            activity.getString(R.string.tv_columns_now, prefs.columns) to ::chooseColumns,
            activity.getString(R.string.tv_hidden_apps, home.hidden.count { key -> all.any { it.key == key } }) to ::chooseHidden,
            activity.getString(R.string.tv_make_home) to ::makeHome,
            activity.getString(R.string.tv_other_homes) to ::showOtherHomes,
            activity.getString(R.string.tv_settings_pages) to ::showSettingsPages,
            activity.getString(R.string.tv_update_check_now, Updater.installedName(activity)) to { updater.checkNow() },
            activity.getString(if (shared.autoUpdateCheck) R.string.tv_update_auto_on else R.string.tv_update_auto_off) to {
                shared.autoUpdateCheck = !shared.autoUpdateCheck
                showOptions()
            },
            activity.getString(R.string.tv_layout_now, activity.getString(TvMode.setting(activity).label)) to {
                TvMode.choose(activity, DIALOG) { activity.recreate() }
            },
        )
    )

    private fun choose(title: String, items: List<Pair<String, () -> Unit>>) {
        AlertDialog.Builder(activity, DIALOG).setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun chooseColumns() {
        val sizes = TvPrefs.COLUMNS.toList()
        AlertDialog.Builder(activity, DIALOG).setTitle(R.string.tv_columns)
            .setSingleChoiceItems(sizes.map { it.toString() }.toTypedArray(), sizes.indexOf(prefs.columns)) { dialog, i ->
                dialog.dismiss()
                prefs.columns = sizes[i]
                apps.forget() // Pictures are made to fit the tile.
                favorites.columns = sizes[i]
                others.columns = sizes[i]
            }.show()
    }

    private fun chooseHidden() {
        val sorted = all.sortedBy { it.key !in home.hidden } // Hidden ones first, the rest stay alphabetical.
        if (sorted.isEmpty()) return
        val checked = BooleanArray(sorted.size) { sorted[it].key in home.hidden }
        AlertDialog.Builder(activity, DIALOG).setTitle(R.string.tv_hidden_title)
            .setMultiChoiceItems(sorted.map { it.label }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                var next = home
                sorted.forEachIndexed { i, app ->
                    val was = app.key in next.hidden
                    if (checked[i] && !was) next = next.hide(app.key)
                    if (!checked[i] && was) next = next.copy(hidden = next.hidden - app.key)
                }
                change(next)
            }.show()
    }

    /** Asks Android directly first. Projectors often leave out the settings screen for this. */
    private fun makeHome() {
        if (isHome()) return showHomeWays()
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val roles = activity.getSystemService(RoleManager::class.java)
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME)
                    return
                }
            } catch (e: RuntimeException) {
                // Left out of this device. There are other ways.
            }
        }
        showHomeWays()
    }

    /** Android's question was answered, or it never appeared because the device blocks it. */
    fun answered(requestCode: Int) {
        if (requestCode != REQUEST_HOME) return
        if (isHome()) toast(R.string.tv_home_done) else showHomeWays()
    }

    private fun isHome() = activity.packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
    )?.activityInfo?.packageName == activity.packageName

    private fun showHomeWays() = choose(
        activity.getString(if (isHome()) R.string.tv_home_already else R.string.tv_make_home), listOf(
            activity.getString(
                if (HomeButtonService.isAllowed(activity)) R.string.tv_home_button_on else R.string.tv_home_button_off
            ) to ::takeHomeButton,
            activity.getString(R.string.tv_home_setting) to { openPage(Intent(Settings.ACTION_HOME_SETTINGS), "Home") },
            activity.getString(R.string.tv_home_ask) to { open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) },
        )
    )

    private fun takeHomeButton() {
        val on = HomeButtonService.isAllowed(activity)
        AlertDialog.Builder(activity, DIALOG).setTitle(R.string.tv_home_button)
            .setMessage(if (on) R.string.tv_home_button_stop else R.string.tv_home_button_explain)
            .setPositiveButton(R.string.open_accessibility) { _, _ -> openPage(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Accessibility") }
            .setNeutralButton(R.string.app_info) { _, _ ->
                openPage(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)), "Apps")
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    /** The home screen that came with a projector can be the only way to its HDMI input or picture settings. */
    private fun showOtherHomes() {
        val list = TvApps.otherHomes(activity)
        if (list.isEmpty()) toast(R.string.tv_no_other_homes)
        else choose(activity.getString(R.string.tv_other_homes), list.map { app ->
            app.label to {
                HomeButtonService.gate.invite(app.packageName)
                launch(app)
            }
        })
    }

    /** Makers often hide Android's settings behind their own menu. The separate pages may still open. */
    private fun showSettingsPages() = choose(
        activity.getString(R.string.tv_settings_pages), listOf(
            activity.getString(R.string.tv_page_main) to { if (!SettingsPages.openMain(activity)) toast(R.string.not_supported) },
        ) + listOf(
            Triple(R.string.tv_page_apps, Settings.ACTION_APPLICATION_SETTINGS, "Apps"),
            Triple(R.string.tv_page_accessibility, Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility"),
            Triple(R.string.tv_page_about, Settings.ACTION_DEVICE_INFO_SETTINGS, "About"),
            Triple(R.string.tv_page_developer, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "Development"),
            Triple(R.string.tv_page_wifi, Settings.ACTION_WIFI_SETTINGS, "Network"),
            Triple(R.string.tv_page_bluetooth, Settings.ACTION_BLUETOOTH_SETTINGS, "Accessories"),
            Triple(R.string.tv_page_display, Settings.ACTION_DISPLAY_SETTINGS, "Display"),
            Triple(R.string.tv_page_storage, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage"),
        ).map { (name, action, word) -> activity.getString(name) to { openPage(Intent(action), word) } } +
            (activity.getString(R.string.tv_page_all) to ::showAllPages)
    )

    private fun showAllPages() {
        val pages = SettingsPages.all(activity).sortedBy { PageNames.title(it) }
        if (pages.isEmpty()) return toast(R.string.not_supported)
        choose(activity.getString(R.string.tv_page_all), pages.map { page ->
            PageNames.title(page) to {
                if (!SettingsPages.start(activity, Intent(Intent.ACTION_MAIN), page)) toast(R.string.not_supported)
            }
        })
    }

    /** Ends up in the main settings if the page can't be opened directly, and says what to look for there. */
    private fun openPage(intent: Intent, word: String) {
        if (SettingsPages.open(activity, intent, word)) return
        if (!SettingsPages.openMain(activity)) return toast(R.string.not_supported)
        Toast.makeText(activity, activity.getString(R.string.tv_page_look_for, PageNames.title(word)), Toast.LENGTH_LONG).show()
    }

    private fun open(intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (e: RuntimeException) { // Not there, or not allowed.
            toast(R.string.not_supported)
        }
    }

    private fun toast(id: Int) = Toast.makeText(activity, id, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQUEST_HOME = 20
        const val DIALOG = android.R.style.Theme_DeviceDefault_Dialog_Alert
        const val INK = 0xFFF1F5EC.toInt()
        const val INK_SOFT = 0xFFB9C4B4.toInt()
    }
}
