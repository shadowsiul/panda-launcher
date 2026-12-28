package com.shadowsiul.pandalauncher

import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import com.shadowsiul.pandalauncher.tv.TvHome
import com.shadowsiul.pandalauncher.tv.TvMode
import kotlin.concurrent.thread
import kotlin.math.hypot
import kotlin.math.roundToInt

class LauncherActivity : ThemedActivity() {
    /** Set when this is a TV or projector. Then nothing below is used. */
    private var tv: TvHome? = null

    private lateinit var apps: Apps
    private lateinit var prefs: PandaPrefs
    private lateinit var updater: Updater
    private lateinit var store: LayoutStore
    private lateinit var layout: HomeLayout
    private lateinit var widgetHost: WidgetHost
    private lateinit var widgetManager: AppWidgetManager

    private lateinit var root: DragLayer
    private lateinit var home: LinearLayout
    private lateinit var workspace: Workspace
    private lateinit var dots: PageDots
    private lateinit var dock: CellLayout
    private lateinit var drawer: AppDrawer
    private lateinit var picker: WidgetPicker
    private lateinit var removeBar: TextView

    private val views = HashMap<Long, View>()
    private var resizeFrame: ResizeFrame? = null
    private var popup: PopupWindow? = null
    private var drag: Drag? = null
    private var firstRun = false
    private var appsLoaded = false
    private var pendingWidget = NO_WIDGET
    private var iconPx = 0
    private var myUser = 0L
    private var pagePosition = 0f
    private var shownWallpaper: String? = null

    private val panels get() = listOf(drawer, picker)

    // ---- Lifecycle ----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (TvMode.isOn(this)) {
            tv = TvHome(this).also { it.create() }
            return
        }
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation =
            if (tablet) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        pendingWidget = savedInstanceState?.getInt(STATE_WIDGET, NO_WIDGET) ?: NO_WIDGET

        iconPx = ((if (tablet) 62 else 54) * resources.displayMetrics.density).roundToInt()
        apps = Apps(applicationContext, iconPx)
        prefs = PandaPrefs(this)
        updater = Updater(this)
        store = LayoutStore(PandaPrefs.homeFile(this))
        val saved = store.load()
        firstRun = saved == null
        // Version 1.1 had a separate icon for settings. Clear away any copy of it on the home screen.
        val oldIcon = ComponentName(this, SettingsActivity::class.java).flattenToString()
        saved?.items?.filter { it.component == oldIcon }?.forEach { saved.remove(it.id) }
        saved?.compact()
        layout = saved ?: prefs.grid().let { (cols, rows) -> HomeLayout(cols, rows) }
        widgetManager = AppWidgetManager.getInstance(this)
        widgetHost = WidgetHost(this)
        myUser = (getSystemService(Context.USER_SERVICE) as UserManager)
            .getSerialNumberForUser(android.os.Process.myUserHandle())

        buildViews()
        sync()

        widgetHost.onProviders = { if (picker.isOpen) picker.reload() }
        apps.onChanged = ::onAppsChanged
        apps.onPackageGone = ::onPackageGone
        apps.start(layout.items.filter { it.kind == Kind.APP }.map { AppEntry.keyOf(it.component, it.user) }.toSet())
    }

    override fun onStart() {
        super.onStart()
        if (TvMode.isOn(this) != (tv != null)) return recreate() // Changed in settings.
        tv?.let { return it.start() }
        if (prefs.locked) closeResize()
        applyGridSetting()
        // Fresh storage numbers every time the home screen comes back.
        thread { StorageWidgetProvider.refreshAll(applicationContext) }
        refreshDrawer() // Tabs or hidden apps may have changed in settings.
        placeWallpaper() // So may this.
        showOwnWallpaper()
        updater.checkQuietly()
        try {
            widgetHost.startListening()
        } catch (e: RuntimeException) {
            // Too much widget data at once. Widgets catch up on their next update.
        }
    }

    /** Picks up a grid size changed in Panda Settings while the home screen was in the background. */
    private fun applyGridSetting() {
        val (cols, rows) = prefs.grid()
        if (cols == layout.cols && rows == layout.rows) return
        closeResize()
        layout.resizeGrid(cols, rows)
        layout.compact()
        sync()
        save()
    }

    override fun onStop() {
        super.onStop()
        tv?.let { return it.stop() }
        try {
            widgetHost.stopListening()
        } catch (e: RuntimeException) {
            // Nothing to stop.
        }
    }

    override fun onDestroy() {
        tv?.let {
            it.destroy()
            return super.onDestroy()
        }
        popup?.dismiss()
        apps.stop()
        picker.shutdown()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_WIDGET, pendingWidget)
    }

    /** The Home button was pressed while already on the home screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        tv?.let { return it.homePressed() }
        val wasBusy = closeOverlays()
        if (!wasBusy) workspace.goTo(0, true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        tv?.let { return it.backPressed() }
        closeOverlays() // Home is the bottom of the stack, so Back never leaves it.
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (tv != null) return
        popup?.dismiss()
        closeResize()
        drawer.setColumns(drawerColumns(newConfig))
        showOwnWallpaper()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val home = tv
        if (if (home != null) home.key(event) else currentFocus !is EditText && TvMode.offer(this, event, ::recreate)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun drawerColumns(config: Configuration) = (config.screenWidthDp / 88).coerceIn(4, 10)

    private fun closeOverlays(): Boolean {
        val open = popup != null || resizeFrame != null || panels.any { it.isOpen }
        popup?.dismiss()
        closeResize()
        panels.filter { it.isOpen }.forEach { it.settle(false) }
        return open
    }

    // ---- Views ----

    @Suppress("DEPRECATION") // The replacements need Android 11. These work on every version we support.
    private fun buildViews() {
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        root = DragLayer(this)
        workspace = Workspace(this)
        dots = PageDots(this)
        dock = CellLayout(this, layout.cols, 1).apply { setPadding(dp(8), 0, dp(8), 0) }
        home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(workspace, LinearLayout.LayoutParams(match, 0, 1f))
            addView(dots, LinearLayout.LayoutParams(match, dp(20)))
            addView(dock, LinearLayout.LayoutParams(match, iconPx + dp(28)))
        }
        drawer = AppDrawer(this, iconPx, drawerColumns(resources.configuration), ::open) { v, app -> press(v, null, app) }
        drawer.onSettings = ::openSettings
        drawer.onTabLongPress = ::showTabMenu
        picker = WidgetPicker(this, ::spanOf, { workspace.page(0).let { it.cellW to it.cellH } }, ::addWidget)
        removeBar = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(Color.WHITE)
            visibility = View.GONE
        }
        root.addView(home, FrameLayout.LayoutParams(match, match))
        root.addView(drawer, FrameLayout.LayoutParams(match, match))
        root.addView(picker, FrameLayout.LayoutParams(match, match))
        root.addView(removeBar, FrameLayout.LayoutParams(match, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        workspace.onEmptyLongPress = {
            root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showHomeMenu()
        }
        workspace.onEmptyDoubleTap = {
            if (prefs.doubleTapOff && ScreenOffService.supported && !ScreenOffService.turnOff()) {
                toast(R.string.screen_off_not_allowed)
            }
        }
        workspace.onScrolled = { position ->
            dots.set(workspace.childCount, position)
            pagePosition = position
            placeWallpaper()
        }
        panels.forEach { panel ->
            panel.onProgress = { p ->
                home.alpha = 1f - p
                setDarkBarIcons(p > 0.5f && resources.getBoolean(R.bool.light_panels))
            }
        }
        root.canPull = { x, y ->
            panels.none { it.isOpen } && resizeFrame == null && popup == null && drag == null && !touchesScrollingWidget(x, y)
        }
        root.onPull = { distance -> if (root.height > 0) drawer.dragTo(distance * 1.6f / root.height) }
        root.onPullEnd = { velocity -> drawer.settle(velocity < root.dp(150)) }

        root.setOnApplyWindowInsetsListener { _, insets ->
            // The home screen uses the stable insets so the keyboard doesn't squash it behind the drawer.
            home.setPadding(
                insets.systemWindowInsetLeft, insets.stableInsetTop + root.dp(8),
                insets.systemWindowInsetRight, insets.stableInsetBottom + root.dp(6),
            )
            panels.forEach { it.setInsets(insets.systemWindowInsetTop, insets.systemWindowInsetBottom) }
            removeBar.setPadding(0, insets.systemWindowInsetTop + root.dp(16), 0, root.dp(20))
            insets.consumeSystemWindowInsets()
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        setContentView(root)
        setDarkBarIcons(false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (tv != null) return
        placeWallpaper() // The first pages are set up before there is a window to place it behind.
    }

    /**
     * Android draws the wallpaper. This picks the part to show when the picture is wider than the screen.
     * 0 is what the preview showed: Android's wallpaper picker keeps the extra width for sliding on the right.
     */
    private fun placeWallpaper() {
        val token = window.decorView.windowToken ?: return
        val last = workspace.childCount - 1
        val x = if (prefs.scrollWallpaper && last > 0) (pagePosition / last).coerceIn(0f, 1f) else 0f
        WallpaperManager.getInstance(this).setWallpaperOffsets(token, x, 0.5f)
    }

    /** On tablets, draws a wallpaper set from Panda over Android's copy, which only fits one screen direction. */
    private fun showOwnWallpaper() {
        val landscape = isLandscape()
        val shown = shownWallpaper
        thread {
            val wanted = OwnWallpaper.current(applicationContext, landscape)
            if (wanted == shown) return@thread
            val picture = if (wanted != null) OwnWallpaper.load(applicationContext, landscape) else null
            runOnUiThread {
                if (isDestroyed || landscape != isLandscape()) return@runOnUiThread
                shownWallpaper = wanted
                root.background = picture?.let { BitmapDrawable(resources, it) }
            }
        }
    }

    private fun isLandscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    @Suppress("DEPRECATION")
    private fun setDarkBarIcons(dark: Boolean) {
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (dark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR
        if (root.systemUiVisibility != flags) root.systemUiVisibility = flags
    }

    private fun touchesScrollingWidget(x: Float, y: Float): Boolean {
        val page = workspace.page(workspace.currentPage)
        val (px, py) = locate(workspace)
        for (i in 0 until page.childCount) {
            val v = page.getChildAt(i)
            if (v is WidgetView && x >= px + v.left && x < px + v.right && y >= py + v.top && y < py + v.bottom) {
                return scrolls(v)
            }
        }
        return false
    }

    private fun scrolls(v: View): Boolean = v.canScrollVertically(1) || v.canScrollVertically(-1) ||
        (v is ViewGroup && (0 until v.childCount).any { scrolls(v.getChildAt(it)) })

    /** Top left of [v] in the coordinates of the root view. */
    private fun locate(v: View): IntArray {
        val a = IntArray(2)
        val b = IntArray(2)
        v.getLocationInWindow(a)
        root.getLocationInWindow(b)
        return intArrayOf(a[0] - b[0], a[1] - b[1])
    }

    /** Makes the screen match [layout]. Reuses existing views, so widgets don't flicker. */
    private fun sync() {
        val dragged = drag?.item?.id
        workspace.setPages(layout.pageCount + if (drag != null) 1 else 0, layout.cols, layout.rows)
        dock.setGrid(layout.cols, 1)
        val gone = views.keys.filter { layout[it] == null && it != dragged }
        for (id in gone) views.remove(id)?.let { (it.parent as? ViewGroup)?.removeView(it) }
        for (item in layout.items) {
            if (item.id == dragged) continue
            val view = views.getOrPut(item.id) { createView(item) }
            (view as? AppIconView)?.showLabel = item.page != HomeLayout.DOCK
            (if (item.page == HomeLayout.DOCK) dock else workspace.page(item.page)).place(view, item)
        }
    }

    private fun save() = try {
        store.save(layout)
    } catch (e: java.io.IOException) {
        toast(R.string.save_failed)
    }

    private fun createView(item: HomeItem): View {
        val view: View = when (item.kind) {
            Kind.APP -> AppIconView(this, iconPx, onWallpaper = true).apply {
                bind(apps.find(item.component, item.user))
                setOnClickListener {
                    val app = apps.find(item.component, item.user)
                    if (app != null) open(app) else toast(R.string.app_unavailable)
                }
            }
            Kind.WIDGET -> {
                val info = widgetManager.getAppWidgetInfo(item.widgetId)
                if (info != null) widgetHost.createView(this, item.widgetId, info)
                else TextView(this).apply {
                    text = getString(R.string.widget_unavailable)
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setBackgroundResource(R.drawable.missing_widget)
                }
            }
        }
        view.setOnLongClickListener { v -> layout[item.id]?.let { press(v, it, null) }; true }
        return view
    }

    // ---- Apps ----

    private fun refreshDrawer() {
        if (appsLoaded) drawer.setApps(apps.list, prefs.drawer, prefs.showTabs)
    }

    private fun changeDrawer(change: (DrawerConfig) -> DrawerConfig) {
        prefs.drawer = change(prefs.drawer)
        refreshDrawer()
    }

    private fun chooseTab(app: AppEntry) {
        val config = prefs.drawer
        val tabs = config.tabs
        val names = tabs.map { it.name } + getString(R.string.no_tab) + getString(R.string.new_tab)
        val now = tabs.indexOfFirst { it.id == config.tabOf(app.key, app.category) }.let { if (it < 0) tabs.size else it }
        AlertDialog.Builder(this).setTitle(getString(R.string.move_title, app.label))
            .setSingleChoiceItems(names.toTypedArray(), now) { dialog, which ->
                dialog.dismiss()
                if (which <= tabs.size) changeDrawer { it.assign(app.key, tabs.getOrNull(which)?.id) }
                else askName(R.string.new_tab, "") { name -> changeDrawer { it.assignToNew(app.key, name) } }
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun askName(title: Int, start: String, onName: (String) -> Unit) {
        val field = EditText(this).apply {
            hint = getString(R.string.tab_name)
            maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(20))
            setText(start)
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field)
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                field.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onName)
            }.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    private fun showTabMenu(tab: Tab) = showMenu(
        root.touchX, root.touchY, listOf(
            R.string.rename_tab to { askName(R.string.rename_tab, tab.name) { name -> changeDrawer { it.rename(tab.id, name) } } },
            R.string.delete_tab to { changeDrawer { it.delete(tab.id) } },
        )
    )

    private fun hide(app: AppEntry) {
        changeDrawer { it.hide(app.key) }
        toast(R.string.hidden_hint)
    }

    private fun onAppsChanged(complete: Boolean) {
        if (complete) {
            appsLoaded = true
            refreshDrawer()
            if (firstRun) {
                firstRun = false
                addStarterApps()
            } else {
                dropUninstalledApps()
            }
        }
        for (item in layout.items) (views[item.id] as? AppIconView)?.bind(apps.find(item.component, item.user))
    }

    /** Catches apps that were uninstalled while the launcher wasn't running. */
    private fun dropUninstalledApps() {
        val gone = layout.items.filter {
            it.kind == Kind.APP && it.user == myUser && apps.find(it.component, it.user) == null &&
                !isInstalled(ComponentName.unflattenFromString(it.component)?.packageName)
        }
        if (gone.isNotEmpty()) removeItems(gone)
    }

    private fun isInstalled(pkg: String?): Boolean = try {
        pkg != null && packageManager.getPackageInfo(pkg, 0) != null
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun onPackageGone(pkg: String, user: Long) {
        removeItems(layout.items.filter {
            it.user == user && ComponentName.unflattenFromString(it.component)?.packageName == pkg
        })
    }

    private fun removeItems(items: List<HomeItem>) {
        if (items.isEmpty()) return
        for (item in items) {
            layout.remove(item.id)
            if (item.kind == Kind.WIDGET) widgetHost.deleteAppWidgetId(item.widgetId)
        }
        if (drag == null) layout.compact() // Pages must not shift under a drag.
        sync()
        save()
    }

    private fun addStarterApps() {
        fun appFor(intent: Intent): AppEntry? {
            // The default app if one is set, otherwise the first that can do the job.
            val candidates = listOfNotNull(packageManager.resolveActivity(intent, 0)) +
                packageManager.queryIntentActivities(intent, 0)
            return candidates.firstNotNullOfOrNull { c ->
                apps.list.firstOrNull { it.component.packageName == c.activityInfo.packageName && it.userSerial == myUser }
            }
        }
        fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)

        val used = HashSet<String>()
        fun addRow(page: Int, y: Int, intents: List<Intent>) {
            val found = intents.mapNotNull { appFor(it) }.filter { used.add(it.key) }.take(layout.cols)
            val left = (layout.cols - found.size) / 2
            found.forEachIndexed { i, app ->
                layout.put(
                    HomeItem(layout.nextId(), Kind.APP, app.component.flattenToString(), app.userSerial, page, left + i, y)
                )
            }
        }
        addRow(
            HomeLayout.DOCK, 0, listOf(
                Intent(Intent.ACTION_DIAL), category(Intent.CATEGORY_APP_MESSAGING),
                category(Intent.CATEGORY_APP_BROWSER), Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            )
        )
        addRow(
            0, layout.rows - 1, listOf(
                category(Intent.CATEGORY_APP_GALLERY), category(Intent.CATEGORY_APP_MAPS),
                category(Intent.CATEGORY_APP_MARKET), Intent(Settings.ACTION_SETTINGS),
            )
        )
        sync()
        save()
        toast(R.string.welcome)
    }

    private fun open(app: AppEntry) {
        if (!apps.launch(app)) toast(R.string.app_unavailable)
        else if (drawer.isOpen) root.postDelayed({ drawer.settle(false, animate = false) }, 400)
    }

    // ---- Long press, menus and dragging ----

    private class Drag(val item: HomeItem, val view: View, val isNew: Boolean, val grabX: Float, val grabY: Float) {
        var target: Cell? = null
        var remove = false
        var edge = 0
    }

    /** Something was long-pressed: show its menu, and turn into a drag if the finger moves. */
    private fun press(view: View, item: HomeItem?, app: AppEntry?) {
        if (root.isGrabbed || drag != null) return
        val startX = root.touchX
        val startY = root.touchY
        val locked = prefs.locked
        val entry = app ?: item?.takeIf { it.kind == Kind.APP }?.let { apps.find(it.component, it.user) }
        showMenu(startX, startY, itemMenu(item, entry))
        root.grab { ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (!locked && drag == null && hypot(ev.x - startX, ev.y - startY) > root.dp(12)) {
                        popup?.dismiss()
                        startDrag(view, item, entry, startX, startY)
                    }
                    drag?.let { moveDrag(it, ev.x, ev.y) }
                }
                MotionEvent.ACTION_UP -> drag?.let { endDrag(it, true) }
                MotionEvent.ACTION_CANCEL -> drag?.let { endDrag(it, false) }
            }
        }
    }

    private fun itemMenu(item: HomeItem?, app: AppEntry?): List<Pair<Int, () -> Unit>> {
        val menu = ArrayList<Pair<Int, () -> Unit>>()
        val locked = prefs.locked
        if (!locked && item == null && app != null) menu += R.string.add_to_home to { addApp(app) }
        if (!locked && item?.kind == Kind.WIDGET) menu += R.string.resize to { startResize(item.id) }
        if (!locked && item != null) menu += R.string.remove to { removeItems(listOf(item)) }
        if (item == null && app != null) {
            if (prefs.showTabs) menu += R.string.move_to_tab to { chooseTab(app) }
            menu += R.string.hide to { hide(app) }
        }
        if (app != null) {
            menu += R.string.app_info to { apps.showInfo(app) }
            if (!app.isSystem) menu += R.string.uninstall to { uninstall(app) }
        }
        if (locked) menu += R.string.unlock_layout to { setLocked(false) }
        return menu
    }

    private fun setLocked(locked: Boolean) {
        prefs.locked = locked
        toast(if (locked) R.string.layout_locked else R.string.layout_unlocked)
    }

    private fun openSettings() =
        start(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun showHomeMenu() {
        val menu = ArrayList<Pair<Int, () -> Unit>>()
        if (!prefs.locked) menu += R.string.widgets to { picker.settle(true) }
        menu += listOf(
            R.string.wallpaper to ::showWallpaperMenu,
            R.string.settings to ::openSettings,
        )
        menu += if (prefs.locked) R.string.unlock_layout to { setLocked(false) }
        else R.string.lock_layout to { setLocked(true) }
        showMenu(root.touchX, root.touchY, menu)
    }

    private fun showWallpaperMenu() = showMenu(
        root.touchX, root.touchY, listOf(
            R.string.wallpaper_photo to {
                start(Intent(this, WallpaperActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            R.string.wallpaper_more to { start(Intent(Intent.ACTION_SET_WALLPAPER)) },
        )
    )

    private fun showMenu(x: Float, y: Float, entries: List<Pair<Int, () -> Unit>>) {
        popup?.dismiss()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val window = PopupWindow(list, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        for ((label, action) in entries) {
            list.addView(TextView(this).apply {
                text = getString(label)
                textSize = 16f
                minWidth = dp(180)
                setTextColor(getColor(R.color.ink))
                setPadding(dp(20), dp(13), dp(20), dp(13))
                setBackgroundResource(R.drawable.menu_row)
                setOnClickListener {
                    window.dismiss()
                    action()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        window.setBackgroundDrawable(getDrawable(R.drawable.menu_background))
        window.isOutsideTouchable = true
        window.elevation = root.dp(8).toFloat()
        window.setOnDismissListener { if (popup === window) popup = null }
        list.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val margin = root.dp(12)
        val maxX = maxOf(margin, root.width - list.measuredWidth - margin)
        val maxY = maxOf(margin, root.height - list.measuredHeight - margin)
        val above = y.toInt() - list.measuredHeight - root.dp(40)
        window.showAtLocation(
            root, Gravity.NO_GRAVITY,
            (x.toInt() - list.measuredWidth / 2).coerceIn(margin, maxX),
            (if (above > margin * 3) above else y.toInt() + root.dp(40)).coerceIn(margin, maxY),
        )
        popup = window
    }

    private fun startDrag(source: View, item: HomeItem?, app: AppEntry?, x: Float, y: Float) {
        val view: View
        val left: Float
        val top: Float
        val moving: HomeItem
        if (item != null) {
            view = source
            val at = locate(source)
            left = at[0].toFloat()
            top = at[1].toFloat()
            moving = item
            val w = source.width
            val h = source.height
            (source.parent as? ViewGroup)?.removeView(source)
            root.addView(view, FrameLayout.LayoutParams(w, h))
        } else {
            app ?: return
            moving = HomeItem(layout.nextId(), Kind.APP, app.component.flattenToString(), app.userSerial, 0, 0, 0)
            view = createView(moving)
            views[moving.id] = view
            val page = workspace.page(workspace.currentPage)
            left = x - page.cellW / 2
            top = y - page.cellH / 2
            root.addView(view, FrameLayout.LayoutParams(page.cellW.toInt(), page.cellH.toInt()))
            drawer.settle(false)
        }
        view.scaleX = 1.06f
        view.scaleY = 1.06f
        drag = Drag(moving, view, item == null, x - left, y - top)
        removeBar.text = getString(if (item == null) R.string.cancel else R.string.remove)
        removeBar.setBackgroundColor(getColor(R.color.remove_idle))
        removeBar.visibility = View.VISIBLE
        sync()
    }

    private fun moveDrag(d: Drag, x: Float, y: Float) {
        d.view.translationX = x - d.grabX
        d.view.translationY = y - d.grabY
        d.remove = y < removeBar.height
        removeBar.setBackgroundColor(getColor(if (d.remove) R.color.remove_active else R.color.remove_idle))
        updateTarget(d, x, y)

        val edge = when {
            d.remove -> 0
            x < root.dp(24) -> -1
            x > root.width - root.dp(24) -> 1
            else -> 0
        }
        if (edge != d.edge) {
            d.edge = edge
            root.removeCallbacks(flipPage)
            if (edge != 0) root.postDelayed(flipPage, 500)
        }
    }

    /** Turns the page while something is held at the edge of the screen. */
    private val flipPage = object : Runnable {
        override fun run() {
            val d = drag ?: return
            if (d.edge == 0) return
            workspace.goTo(workspace.currentPage + d.edge, true)
            updateTarget(d, root.touchX, root.touchY)
            root.postDelayed(this, 900)
        }
    }

    private fun updateTarget(d: Drag, x: Float, y: Float) {
        clearHighlights()
        d.target = null
        if (d.remove) return
        val overDock = d.item.kind == Kind.APP && y >= locate(dock)[1]
        val grid = if (overDock) dock else workspace.page(workspace.currentPage)
        val page = if (overDock) HomeLayout.DOCK else workspace.currentPage
        val at = locate(if (overDock) dock else workspace) // The workspace itself doesn't move while pages scroll.
        val w = d.item.w
        val h = d.item.h
        // Use the centre of what's being dragged, since dock and page cells differ in size.
        val centreX = x - d.grabX + d.view.width / 2f - at[0] - grid.paddingLeft
        val centreY = y - d.grabY + d.view.height / 2f - at[1] - grid.paddingTop
        val col = (centreX / grid.cellW - w / 2f).roundToInt().coerceIn(0, layout.cols - w)
        val row = (centreY / grid.cellH - h / 2f).roundToInt().coerceIn(0, grid.rows - h)
        layout.nearestFree(page, col, row, w, h, d.item.id)?.let {
            d.target = it
            grid.setHighlight(it.x, it.y, w, h)
        }
    }

    private fun clearHighlights() {
        dock.clearHighlight()
        for (i in 0 until workspace.childCount) workspace.page(i).clearHighlight()
    }

    private fun endDrag(d: Drag, commit: Boolean) {
        root.removeCallbacks(flipPage)
        clearHighlights()
        removeBar.visibility = View.GONE
        root.removeView(d.view)
        d.view.apply {
            scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f
        }
        drag = null
        val target = d.target
        when {
            !commit -> Unit
            d.remove -> if (!d.isNew) {
                layout.remove(d.item.id)
                if (d.item.kind == Kind.WIDGET) widgetHost.deleteAppWidgetId(d.item.widgetId)
            }
            // The item may have been uninstalled in the middle of the drag.
            target != null && (d.isNew || layout[d.item.id] != null) ->
                layout.put(d.item.copy(page = target.page, x = target.x, y = target.y))
            target == null -> toast(R.string.no_room)
        }
        layout.compact()
        sync()
        layout[d.item.id]?.page?.let {
            if (it != HomeLayout.DOCK && it != workspace.currentPage) workspace.goTo(it, false)
        }
        save()
    }

    private fun addApp(app: AppEntry) {
        val c = layout.firstFree(1, 1, workspace.currentPage)
        layout.put(
            HomeItem(layout.nextId(), Kind.APP, app.component.flattenToString(), app.userSerial, c.page, c.x, c.y)
        )
        placed(c.page)
    }

    private fun placed(page: Int) {
        sync()
        save()
        panels.filter { it.isOpen }.forEach { it.settle(false) }
        workspace.goTo(page, true)
    }

    private fun uninstall(app: AppEntry) = start(
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
    )

    private fun start(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast(R.string.not_supported)
        }
    }

    // ---- Widgets ----

    private fun spanOf(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val page = workspace.page(0)
        return WidgetSizes.span(info, page.cellW, page.cellH, layout.cols, layout.rows)
    }

    private fun addWidget(info: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = id
        if (widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) {
            configureWidget(id)
            return
        }
        // Android asks the user once whether this launcher may show widgets.
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        try {
            startActivityForResult(ask, REQUEST_BIND)
        } catch (e: Exception) {
            cancelWidget(id)
            toast(R.string.not_supported)
        }
    }

    private fun configureWidget(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id) ?: return cancelWidget(id)
        if (info.configure == null) return finishWidget(id, info)
        try {
            widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQUEST_CONFIGURE, allowActivityStart())
        } catch (e: Exception) {
            finishWidget(id, info) // Its settings screen won't open, but the widget may still work.
        }
    }

    /** Android 14+ only opens another app's widget settings if the launcher explicitly allows it. */
    private fun allowActivityStart(): Bundle? {
        if (Build.VERSION.SDK_INT < 34) return null
        val options = ActivityOptions.makeBasic()
        try {
            ActivityOptions::class.java
                .getMethod("setPendingIntentBackgroundActivityStartMode", Int::class.javaPrimitiveType)
                .invoke(options, 1) // MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        } catch (e: ReflectiveOperationException) {
            return null
        }
        return options.toBundle()
    }

    private fun finishWidget(id: Int, info: AppWidgetProviderInfo) {
        pendingWidget = NO_WIDGET
        val (w, h) = spanOf(info)
        val c = layout.firstFree(w, h, workspace.currentPage)
        val user = (getSystemService(Context.USER_SERVICE) as UserManager).getSerialNumberForUser(info.profile)
        layout.put(
            HomeItem(layout.nextId(), Kind.WIDGET, info.provider.flattenToString(), user, c.page, c.x, c.y, w, h, id)
        )
        placed(c.page)
    }

    private fun cancelWidget(id: Int) {
        pendingWidget = NO_WIDGET
        widgetHost.deleteAppWidgetId(id)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        tv?.let { return it.answered(requestCode) }
        val id = pendingWidget
        if (id == NO_WIDGET) return
        // After a restart the views have no size yet, so wait for the first layout.
        root.post {
            val info = widgetManager.getAppWidgetInfo(id)
            when {
                resultCode != RESULT_OK || info == null -> cancelWidget(id)
                requestCode == REQUEST_BIND -> configureWidget(id)
                requestCode == REQUEST_CONFIGURE -> finishWidget(id, info)
            }
        }
    }

    private fun startResize(id: Long) {
        val item = layout[id] ?: return
        closeResize()
        val at = locate(workspace)
        workspace.goTo(item.page, false)
        val frame = ResizeFrame(this, workspace.page(item.page), at[0], at[1], item, ::tryResize, ::closeResize)
        resizeFrame = frame
        root.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun tryResize(next: HomeItem): Boolean {
        if (layout[next.id] == null || !layout.fits(next.page, next.x, next.y, next.w, next.h, next.id)) return false
        layout.put(next)
        sync()
        return true
    }

    private fun closeResize() {
        val frame = resizeFrame ?: return
        resizeFrame = null
        // Posted because this can run while the frame is still handling a touch.
        root.post { root.removeView(frame) }
        save()
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    private companion object {
        const val NO_WIDGET = 0
        const val REQUEST_BIND = 1
        const val REQUEST_CONFIGURE = 2
        const val STATE_WIDGET = "pending_widget"
        const val LIGHT_NAVIGATION_BAR = 0x10 // View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }
}
