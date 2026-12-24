package com.shadowsiul.pandalauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import java.text.Collator
import java.util.concurrent.Executors

class AppEntry(
    val component: ComponentName,
    val user: UserHandle,
    val userSerial: Long,
    val label: String,
    val icon: Bitmap,
    val isSystem: Boolean,
    /** One of ApplicationInfo.CATEGORY_*, or -1 when the app declares none. */
    val category: Int,
) {
    val key = keyOf(component.flattenToString(), userSerial)

    companion object {
        fun keyOf(component: String, user: Long) = "$component#$user"
    }
}

/** Every launchable app, across personal and work profiles. Icons are drawn on a background thread. */
class Apps(private val context: Context, private val iconPx: Int) {
    private val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    private val users = context.getSystemService(Context.USER_SERVICE) as UserManager
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = HashMap<String, AppEntry>() // worker thread only
    private var generation = 0 // main thread only

    var list: List<AppEntry> = emptyList()
        private set
    private var byKey: Map<String, AppEntry> = emptyMap()

    var onChanged: (complete: Boolean) -> Unit = {}
    var onPackageGone: (String, Long) -> Unit = { _, _ -> }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            onPackageGone(packageName, users.getSerialNumberForUser(user))
            refresh(packageName)
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) =
            refresh(*names)
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) =
            refresh(*names)
    }

    fun start(homeFirst: Set<String>) {
        launcherApps.registerCallback(callback, main)
        load(homeFirst, emptySet())
    }

    fun stop() {
        launcherApps.unregisterCallback(callback)
        worker.shutdown()
        main.removeCallbacksAndMessages(null)
    }

    fun find(component: String, user: Long): AppEntry? {
        byKey[AppEntry.keyOf(component, user)]?.let { return it }
        // An update can rename an app's main screen: fall back to the same package.
        val pkg = ComponentName.unflattenFromString(component)?.packageName
        return list.firstOrNull { it.component.packageName == pkg && it.userSerial == user }
    }

    private fun refresh(vararg changed: String) = load(emptySet(), changed.toSet())

    private fun load(homeFirst: Set<String>, changed: Set<String>) {
        val mine = ++generation
        if (worker.isShutdown) return
        worker.execute {
            cache.values.removeAll { it.component.packageName in changed }
            val found = ArrayList<Pair<LauncherActivityInfo, Long>>()
            for (user in users.userProfiles) {
                val serial = users.getSerialNumberForUser(user)
                try {
                    launcherApps.getActivityList(null, user).forEach { found += it to serial }
                } catch (e: SecurityException) {
                    // Locked or removed profile: skip it this time.
                }
            }
            fun key(p: Pair<LauncherActivityInfo, Long>) =
                AppEntry.keyOf(p.first.componentName.flattenToString(), p.second)

            // Icons already on the home screen come first, so it fills in right away.
            if (homeFirst.isNotEmpty()) {
                publish(found.filter { key(it) in homeFirst }.mapNotNull { entry(it.first, it.second) }, mine, false)
            }
            val all = found.mapNotNull { entry(it.first, it.second) }
            cache.keys.retainAll(all.map { it.key }.toSet())
            val order = Collator.getInstance()
            publish(all.sortedWith { a, b -> order.compare(a.label, b.label) }, mine, true)
        }
    }

    private fun publish(apps: List<AppEntry>, mine: Int, complete: Boolean) {
        main.post {
            if (mine != generation) return@post
            list = apps
            byKey = apps.associateBy { it.key }
            onChanged(complete)
        }
    }

    private fun entry(info: LauncherActivityInfo, serial: Long): AppEntry? {
        val key = AppEntry.keyOf(info.componentName.flattenToString(), serial)
        cache[key]?.let { return it }
        return try {
            val icon = info.getBadgedIcon(0) ?: return null
            val bitmap = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, iconPx, iconPx)
            icon.draw(Canvas(bitmap))
            val system = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            AppEntry(info.componentName, info.user, serial, info.label?.toString().orEmpty(), bitmap, system, categoryOf(info.applicationInfo))
                .also { cache[key] = it }
        } catch (e: Exception) {
            null // One broken app must not take the whole launcher down.
        }
    }

    // The category field arrived in Android 8 and is looked up by name.
    private fun categoryOf(info: ApplicationInfo): Int {
        @Suppress("DEPRECATION")
        if (info.flags and ApplicationInfo.FLAG_IS_GAME != 0) return 0
        return try {
            ApplicationInfo::class.java.getField("category").getInt(info)
        } catch (e: ReflectiveOperationException) {
            -1
        }
    }

    fun launch(app: AppEntry): Boolean = try {
        launcherApps.startMainActivity(app.component, app.user, null, null)
        true
    } catch (e: Exception) {
        false
    }

    fun showInfo(app: AppEntry) {
        try {
            launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
        } catch (e: Exception) {
            // The app was removed a moment ago.
        }
    }
}
