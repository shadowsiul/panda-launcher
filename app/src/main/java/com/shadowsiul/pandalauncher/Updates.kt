package com.shadowsiul.pandalauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import org.json.JSONException
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** A published version, as described by the update.json file that GitHub attaches to each release. */
data class Update(val code: Int, val name: String, val apk: String, val size: Long, val sha256: String, val notes: String) {
    companion object {
        /** Null if anything is missing or looks wrong. */
        fun parse(json: String): Update? = try {
            val o = JSONObject(json)
            Update(
                o.getInt("versionCode"), o.getString("versionName"), o.getString("apk"),
                o.getLong("size"), o.getString("sha256").lowercase(), o.optString("notes").trim(),
            ).takeIf {
                // A plain file name, so the download can only come from the same place as update.json.
                it.apk.matches(Regex("[A-Za-z0-9._-]+\\.apk")) && it.size > 0 && it.sha256.matches(Regex("[0-9a-f]{64}"))
            }
        } catch (e: JSONException) {
            null
        }
    }
}

object UpdateRules {
    private const val DAY = 24 * 60 * 60 * 1000L

    /** Once a day. A clock that was set back doesn't stop checks. */
    fun isCheckDue(last: Long, now: Long) = now < last || now - last >= DAY

    /** Copies everything and returns its SHA-256, or null if [keepGoing] said to stop. */
    fun copyHashed(from: InputStream, to: OutputStream, keepGoing: (Long) -> Boolean): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        while (true) {
            if (!keepGoing(done)) return null
            val n = from.read(buffer)
            if (n < 0) break
            to.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            done += n
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Finds, downloads and installs new versions. Android asks before anything is installed. */
class Updater(private val activity: Activity) {
    private val prefs = PandaPrefs(activity)
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    private val alive get() = !activity.isFinishing && !activity.isDestroyed

    /** The quiet daily check. Each version is offered once. After that it waits in settings. */
    fun checkQuietly() {
        val now = System.currentTimeMillis()
        if (!prefs.autoUpdateCheck || busy || !UpdateRules.isCheckDue(prefs.lastUpdateCheck, now)) return
        prefs.lastUpdateCheck = now
        find { result ->
            val update = result.getOrNull() ?: return@find
            if (activity.hasWindowFocus() && update.code > maxOf(installedCode(activity), prefs.offeredUpdate)) offer(update)
        }
    }

    /** The user asked, so always say how it went. */
    fun checkNow() {
        if (busy) return
        toast(R.string.update_checking)
        find { result ->
            val update = result.getOrNull()
            when {
                update != null && update.code > installedCode(activity) -> offer(update)
                update != null -> toast(R.string.update_none)
                result.exceptionOrNull() is FileNotFoundException -> toast(R.string.update_not_published)
                else -> toast(R.string.update_check_failed)
            }
        }
    }

    private fun find(then: (Result<Update>) -> Unit) {
        busy = true
        thread {
            val result = runCatching {
                val connection = connect("update.json")
                try {
                    val text = connection.inputStream.use { it.reader().readText() }
                    Update.parse(text) ?: throw IOException("Unreadable update.json")
                } finally {
                    connection.disconnect()
                }
            }
            main.post {
                busy = false
                if (alive) then(result)
            }
        }
    }

    private fun offer(update: Update) {
        prefs.offeredUpdate = update.code
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_available, update.name))
            .setMessage(update.notes.ifEmpty { activity.getString(R.string.update_no_notes) })
            .setPositiveButton(R.string.update) { _, _ -> download(update) }
            .setNegativeButton(R.string.later, null)
            .show()
    }

    private fun download(update: Update) {
        if (busy) return
        busy = true
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val density = activity.resources.displayMetrics.density
        val box = FrameLayout(activity).apply {
            setPadding((24 * density).toInt(), (16 * density).toInt(), (24 * density).toInt(), 0)
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val stop = AtomicBoolean()
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.update_downloading).setView(box)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> stop.set(true) }.show()
        val app = activity.applicationContext
        thread {
            val result = runCatching {
                install(app, update) { done ->
                    main.post { bar.progress = (done * 100 / update.size).toInt() }
                    !stop.get() && alive
                }
            }
            main.post {
                busy = false
                if (!alive) return@post
                dialog.dismiss()
                if (result.isFailure && !stop.get()) toast(R.string.update_download_failed)
            }
        }
    }

    private fun toast(id: Int) = Toast.makeText(activity, id, Toast.LENGTH_LONG).show()

    companion object {
        /** Every release holds update.json and its APK. To host updates elsewhere, put both files there and change this. */
        private const val SOURCE = "https://github.com/shadowsiul/panda-launcher/releases/latest/download/"

        @Suppress("DEPRECATION") // The replacement needs Android 9.
        fun installedCode(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionCode

        fun installedName(context: Context): String =
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

        private fun connect(file: String) = (URL(SOURCE + file).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            useCaches = false
        }

        /** Streams the APK straight into Android's installer, which only gets the go-ahead if the file is intact. */
        private fun install(context: Context, update: Update, keepGoing: (Long) -> Boolean) {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            params.setSize(update.size)
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    val connection = connect(update.apk)
                    val hash = try {
                        connection.inputStream.use { from ->
                            session.openWrite("panda-launcher.apk", 0, update.size).use { to ->
                                UpdateRules.copyHashed(from, to, keepGoing).also { session.fsync(to) }
                            }
                        }
                    } finally {
                        connection.disconnect()
                    }
                    if (hash != update.sha256) throw IOException("The download was stopped or damaged")
                    // Android fills in the result, so from Android 12 this has to be marked as changeable.
                    val mutable = if (Build.VERSION.SDK_INT >= 31) 0x02000000 else 0 // PendingIntent.FLAG_MUTABLE
                    val report = PendingIntent.getBroadcast(
                        context, id, Intent(context, UpdateReceiver::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                    )
                    session.commit(report.intentSender)
                }
            } catch (e: Exception) {
                try {
                    installer.abandonSession(id)
                } catch (gone: RuntimeException) {
                    // Already closed.
                }
                throw e
            }
        }
    }
}

/** Hears back from Android's installer: first to show its confirmation, then if something went wrong. */
class UpdateReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION") // The replacement needs Android 13.
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: RuntimeException) {
                    toast(context, R.string.update_install_failed)
                }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit // Done, or the user said no.
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                toast(context, R.string.update_wrong_key)
            PackageInstaller.STATUS_FAILURE_STORAGE -> toast(context, R.string.update_no_space)
            else -> toast(context, R.string.update_install_failed)
        }
    }

    private fun toast(context: Context, id: Int) = Toast.makeText(context, id, Toast.LENGTH_LONG).show()
}
