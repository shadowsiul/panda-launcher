package com.shadowsiul.pandalauncher

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * The home wallpaper as set from Panda, kept as one picture per screen direction.
 *
 * Android only takes one picture and crops it again when a tablet is turned, which moves it. So on tablets the
 * home screen draws these itself. Phones don't turn, and just use the picture that was given to Android.
 */
object OwnWallpaper {
    private fun prefs(context: Context) = context.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)

    private fun file(context: Context, landscape: Boolean) =
        File(context.filesDir, if (landscape) "wallpaper-landscape.jpg" else "wallpaper-portrait.jpg")

    /** Names the picture to show now. Null if there is none, or the wallpaper was since changed somewhere else. */
    @Synchronized
    fun current(context: Context, landscape: Boolean): String? {
        val id = prefs(context).getInt("id", 0)
        if (id == 0) return null
        if (WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM) != id) {
            clear(context)
            return null
        }
        return "$id-$landscape"
    }

    fun load(context: Context, landscape: Boolean): Bitmap? = BitmapFactory.decodeFile(file(context, landscape).path)

    /** Call right after giving Android its copy. */
    @Synchronized
    fun save(context: Context, portrait: Bitmap, landscape: Bitmap) {
        for ((picture, isLandscape) in listOf(portrait to false, landscape to true)) {
            file(context, isLandscape).outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        }
        val id = WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        prefs(context).edit().putInt("id", id).apply()
    }

    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
        file(context, false).delete()
        file(context, true).delete()
    }
}

/** Shows the chosen picture as it will look, to be dragged and zoomed. Remembers each screen direction separately. */
@SuppressLint("ViewConstructor")
class FramingView(context: Context, private val picture: Bitmap) : View(context) {
    private var portrait: Framing? = null
    private var landscape: Framing? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()
    private var lastX = 0f
    private var lastY = 0f

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            change { it.zoomed(d.scaleFactor, d.focusX, d.focusY, picture.width, picture.height, width, height) }
            return true
        }
    })

    /** A direction that hasn't been adjusted starts from the same spot as the other one. */
    private fun framing(isLandscape: Boolean): Framing {
        val own = if (isLandscape) landscape else portrait
        val other = if (isLandscape) portrait else landscape
        return own ?: other?.copy(zoom = 1f) ?: Framing()
    }

    private fun change(how: (Framing) -> Framing) {
        if (width == 0 || height == 0) return
        val isLandscape = width > height
        val next = how(framing(isLandscape))
        if (isLandscape) landscape = next else portrait = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) = draw(canvas, framing(width > height), width, height)

    private fun draw(canvas: Canvas, framing: Framing, w: Int, h: Int) {
        val part = framing.part(picture.width, picture.height, w, h)
        src.set(
            part.left.roundToInt(), part.top.roundToInt(),
            (part.left + part.width).roundToInt(), (part.top + part.height).roundToInt(),
        )
        dst.set(0f, 0f, w.toFloat(), h.toFloat())
        canvas.drawBitmap(picture, src, dst, paint)
    }

    /** The finished picture, exactly the size of the screen. */
    fun render(w: Int, h: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), framing(w > h), w, h) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        pinch.onTouchEvent(ev)
        // Follow the middle of all fingers, so moving with two of them works too.
        val lifted = if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP) ev.actionIndex else -1
        val fingers = (0 until ev.pointerCount).filter { it != lifted }
        val x = fingers.map { ev.getX(it) }.average().toFloat()
        val y = fingers.map { ev.getY(it) }.average().toFloat()
        if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = x - lastX
            val dy = y - lastY
            change { it.moved(dx, dy, picture.width, picture.height, width, height) }
        }
        lastX = x
        lastY = y
        return true
    }
}

/** Picks a photo, frames it and sets it as the wallpaper, cropped to exactly the screen. */
class WallpaperActivity : ThemedActivity() {
    private lateinit var root: FrameLayout
    private lateinit var hint: TextView
    private var framing: FramingView? = null
    private var busy = false

    private val tablet get() = resources.configuration.smallestScreenWidthDp >= 600
    private val picked get() = File(cacheDir, "wallpaper-photo")

    @Suppress("DEPRECATION") // The replacements need Android 11.
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!tablet) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.decorView.systemUiVisibility = 0 // White icons, since the photo is behind them.
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        hint = label(if (tablet) R.string.wallpaper_adjust_tablet else R.string.wallpaper_adjust, 14f)
        val buttons = LinearLayout(this).apply {
            setGravity(Gravity.END)
            addView(button(R.string.wallpaper_other_photo) { if (!busy) choosePhoto() })
            addView(button(R.string.wallpaper_set) { if (!busy && framing != null) chooseScreen() })
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x99000000.toInt())
            addView(hint)
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        root.setOnApplyWindowInsetsListener { _, insets ->
            bar.setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets.consumeSystemWindowInsets()
        }
        setContentView(root)
        when {
            savedInstanceState == null -> choosePhoto()
            // Android closed this screen in the background, or the theme changed.
            savedInstanceState.getBoolean(STATE_PICKED) -> show(null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PICKED, framing != null)
    }

    private fun label(id: Int, size: Float) = TextView(this).apply {
        text = getString(id)
        textSize = size
        setTextColor(Color.WHITE)
        setPadding(dp(20), dp(14), dp(20), dp(2))
    }

    private fun button(id: Int, onTap: () -> Unit) = label(id, 16f).apply {
        setPadding(dp(20), dp(14), dp(20), dp(14))
        setBackgroundResource(R.drawable.menu_row)
        setOnClickListener { onTap() }
    }

    private fun choosePhoto() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQUEST_PHOTO)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.not_supported)
            if (framing == null) finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null) show(uri)
        else if (framing == null && !busy) finish()
    }

    /** Opens a new photo, or the last one again if [uri] is null. */
    private fun show(uri: Uri?) {
        busy = true
        val long = screen(landscape = true).x
        thread {
            val picture = try {
                if (uri != null) {
                    val from = contentResolver.openInputStream(uri) ?: throw IOException("Nothing to read")
                    from.use { input -> picked.outputStream().use { input.copyTo(it) } }
                }
                decode(picked, long)
            } catch (e: Exception) { // Includes photo apps that take back access to the photo.
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            runOnUiThread {
                busy = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (picture == null) {
                    toast(R.string.wallpaper_open_failed)
                    if (framing == null) finish()
                    return@runOnUiThread
                }
                framing?.let { root.removeView(it) }
                framing = FramingView(this, picture).also {
                    root.addView(it, 0, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
        }
    }

    /** Reads a photo the right way up, no bigger than is useful for a screen [long] pixels long. */
    private fun decode(file: File, long: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val w = options.outWidth
        val h = options.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (minOf(w, h) / (sample * 2) >= long || w.toLong() * h / (sample * sample) > MAX_PIXELS) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        val raw = BitmapFactory.decodeFile(file.path, options) ?: return null

        val turn = Matrix()
        val orientation = try {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: IOException) {
            ExifInterface.ORIENTATION_NORMAL // Not every kind of picture has this information.
        }
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> turn.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> turn.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> turn.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { turn.postRotate(90f); turn.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> turn.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { turn.postRotate(270f); turn.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> turn.postRotate(270f)
            else -> return raw
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true)
    }

    @Suppress("DEPRECATION") // The replacement needs Android 11.
    private fun screen(landscape: Boolean): Point {
        val size = Point()
        windowManager.defaultDisplay.getRealSize(size)
        val long = maxOf(size.x, size.y)
        val short = minOf(size.x, size.y)
        return if (landscape) Point(long, short) else Point(short, long)
    }

    private fun chooseScreen() {
        val names = arrayOf(R.string.wallpaper_home, R.string.wallpaper_lock, R.string.wallpaper_both)
        val which = intArrayOf(
            WallpaperManager.FLAG_SYSTEM, WallpaperManager.FLAG_LOCK,
            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
        )
        AlertDialog.Builder(this).setTitle(R.string.wallpaper_set)
            .setItems(names.map { getString(it) }.toTypedArray()) { _, i -> set(which[i]) }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun set(which: Int) {
        val view = framing ?: return
        busy = true
        hint.text = getString(R.string.wallpaper_setting)
        val upright = screen(landscape = false)
        val sideways = screen(landscape = true)
        val isLandscape = view.width > view.height
        val keepBoth = tablet
        val app = applicationContext
        thread {
            val worked = try {
                val now = if (isLandscape) view.render(sideways.x, sideways.y) else view.render(upright.x, upright.y)
                WallpaperManager.getInstance(app).setBitmap(now, null, true, which)
                if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                    if (keepBoth) {
                        val portrait = if (isLandscape) view.render(upright.x, upright.y) else now
                        val landscape = if (isLandscape) now else view.render(sideways.x, sideways.y)
                        OwnWallpaper.save(app, portrait, landscape)
                    } else {
                        OwnWallpaper.clear(app)
                    }
                }
                true
            } catch (e: Exception) {
                false
            } catch (e: OutOfMemoryError) {
                false
            }
            runOnUiThread {
                busy = false
                Toast.makeText(app, if (worked) R.string.wallpaper_done else R.string.wallpaper_failed, Toast.LENGTH_LONG).show()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (worked) {
                    picked.delete()
                    finish()
                } else {
                    hint.text = getString(if (tablet) R.string.wallpaper_adjust_tablet else R.string.wallpaper_adjust)
                }
            }
        }
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQUEST_PHOTO = 1
        const val STATE_PICKED = "picked"
        const val MAX_PIXELS = 16_000_000L
    }
}
