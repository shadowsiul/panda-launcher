package com.shadowsiul.pandalauncher.tv

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Finds apps and draws their tiles, all off the main thread so the remote never waits for it. */
class TvApps(private val context: Context) {
    private val packages = context.packageManager
    private val workers = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val pictures = HashMap<String, Bitmap>()

    /** Changes when the tiles need drawing again, so work that was already queued for the old ones is skipped. */
    private val round = AtomicInteger()

    fun load(then: (List<TvApp>) -> Unit) {
        workers.execute {
            val list = try {
                Home.tidy(find(Intent.CATEGORY_LEANBACK_LAUNCHER), find(Intent.CATEGORY_LAUNCHER))
            } catch (e: RuntimeException) {
                null // Android couldn't answer, which happens right after starting up. The old list stays.
            }
            if (list != null) main.post { then(list) }
        }
    }

    private fun find(category: String): List<TvApp> =
        packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).mapNotNull {
            val info = it.activityInfo
            if (info.packageName == context.packageName) return@mapNotNull null
            val label = it.loadLabel(packages).toString().replace(Regex("\\s+"), " ").trim()
            TvApp(
                "${info.packageName}/${info.name}", label.ifEmpty { info.packageName },
                info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }

    /** Hands over the tile picture, at once if it's ready. */
    fun picture(app: TvApp, w: Int, h: Int, then: (Bitmap) -> Unit) {
        pictures[app.key]?.let { if (it.width == w && it.height == h) return then(it) }
        val asked = round.get()
        workers.execute {
            if (asked != round.get()) return@execute
            val picture = try {
                draw(app, w, h)
            } catch (e: Exception) { // Uninstalled a moment ago, or a broken icon. The plain tile stays.
                return@execute
            } catch (e: OutOfMemoryError) {
                return@execute
            }
            main.post {
                if (asked == round.get()) {
                    pictures[app.key] = picture
                    then(picture)
                }
            }
        }
    }

    /** Forget all pictures, or just those of one app that was updated. */
    fun forget(packageName: String? = null) {
        round.incrementAndGet()
        if (packageName == null) pictures.clear() else pictures.keys.removeAll { it.startsWith("$packageName/") }
    }

    /** The whole tile becomes one picture, so moving around only has to put finished pictures on screen. */
    private fun draw(app: TvApp, w: Int, h: Int): Bitmap {
        val component = component(app)
        val tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        val radius = Tile.radius(h)
        val area = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val banner = packages.getActivityBanner(component) ?: packages.getApplicationBanner(app.packageName)
        if (banner != null) {
            val flat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(flat).apply {
                drawColor(Tile.CARD)
                fill(banner, w, h)
                banner.draw(this)
            }
            paint.shader = BitmapShader(flat, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(area, radius, radius, paint)
            return tile
        }
        paint.color = Tile.CARD
        canvas.drawRoundRect(area, radius, radius, paint)
        val size = (h * 0.48f).toInt()
        val left = (w - size) / 2
        val top = (h * 0.14f).toInt()
        packages.getActivityIcon(component).apply {
            setBounds(left, top, left + size, top + size)
            draw(canvas)
        }
        Tile.drawLabel(canvas, app.label, w, h, h * 0.85f)
        return tile
    }

    /** Covers the tile without stretching. */
    private fun fill(picture: Drawable, w: Int, h: Int) {
        val pw = picture.intrinsicWidth
        val ph = picture.intrinsicHeight
        if (pw <= 0 || ph <= 0) return picture.setBounds(0, 0, w, h)
        val scale = maxOf(w / pw.toFloat(), h / ph.toFloat())
        val dw = (pw * scale).toInt() + 1
        val dh = (ph * scale).toInt() + 1
        picture.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
    }

    fun launch(app: TvApp): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_MAIN).setComponent(component(app))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    fun stop() {
        round.incrementAndGet()
        workers.shutdownNow()
    }

    private fun component(app: TvApp) = ComponentName(app.packageName, app.key.substringAfter('/'))

    companion object {
        /** Android's own placeholders and set-up screens. Nothing useful to open, and never to be skipped. */
        private val NOT_HOMES = listOf("FallbackHome", "CryptKeeper", "setupwraith", "provision", "setupwizard")

        /** Other home screens on this device, such as the one it came with. */
        fun otherHomes(context: Context): List<TvApp> {
            val packages = context.packageManager
            return packages.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL
            ).map { TvApp("${it.activityInfo.packageName}/${it.activityInfo.name}", it.loadLabel(packages).toString(), true) }
                .filter { app -> app.packageName != context.packageName && NOT_HOMES.none { app.key.contains(it, ignoreCase = true) } }
        }
    }
}

/** The look shared by finished tiles and ones still waiting for their picture. */
object Tile {
    const val CARD = 0xFF263029.toInt()

    fun radius(h: Int) = h * 0.09f

    fun drawLabel(canvas: Canvas, label: String, w: Int, h: Int, baseline: Float) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF1F5EC.toInt()
            textSize = h * 0.125f
            textAlign = Paint.Align.CENTER
        }
        val short = TextUtils.ellipsize(label, paint, w * 0.86f, TextUtils.TruncateAt.END)
        canvas.drawText(short, 0, short.length, w / 2f, baseline, paint)
    }
}
