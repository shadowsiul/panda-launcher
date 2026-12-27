package com.shadowsiul.pandalauncher.tv

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.shadowsiul.pandalauncher.R
import com.shadowsiul.pandalauncher.dp
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Picks what's behind the home screen. It lists photos itself, because TVs and projectors
 * usually come without a photo picker.
 */
class BackgroundActivity : Activity() {
    private lateinit var prefs: TvPrefs
    private lateinit var photos: TileGrid
    private lateinit var note: TextView
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false

    private val photoPermission =
        if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else Manifest.permission.READ_EXTERNAL_STORAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = TvPrefs(this)
        window.setBackgroundDrawable(Backgrounds.color(0))
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val scroll = HomeScroll(this)

        val colors = TileGrid(this, 6)
        Backgrounds.COLORS.indices.forEach { number ->
            colors.addView(TileView(this, getString(R.string.tv_color_number, number + 1)).apply {
                onSized = { w, h -> picture = sample(number, w, h) }
                setOnClickListener {
                    prefs.background = number
                    done()
                }
            })
        }
        photos = TileGrid(this, 6)
        photos.addView(TileView(this, getString(R.string.tv_browse_files)).apply { setOnClickListener { browse() } })
        note = text(R.string.tv_photos_none, 15f)

        scroll.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(48), dp(28), dp(48), dp(36))
            addView(text(R.string.tv_background, 26f))
            addView(text(R.string.tv_colors, 16f))
            addView(colors, LinearLayout.LayoutParams(match, wrap))
            addView(text(R.string.tv_photos, 16f))
            addView(photos, LinearLayout.LayoutParams(match, wrap))
            addView(note)
        }, ViewGroup.LayoutParams(match, wrap))
        setContentView(scroll)
        colors.getChildAt(0).requestFocus()

        if (checkSelfPermission(photoPermission) == PackageManager.PERMISSION_GRANTED) findPhotos()
        else if (savedInstanceState == null) requestPermissions(arrayOf(photoPermission), REQUEST_PERMISSION)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun text(id: Int, size: Float) = TextView(this).apply {
        text = getString(id)
        textSize = size
        setTextColor(0xFFB9C4B4.toInt())
        setPadding(0, dp(18), 0, dp(10))
    }

    private fun sample(number: Int, w: Int, h: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Backgrounds.color(number).apply {
                setCornerRadius(Tile.radius(h))
                setBounds(0, 0, w, h)
                draw(Canvas(it))
            }
        }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) findPhotos()
        else note.text = getString(R.string.tv_photos_not_allowed)
    }

    /** The newest photos on the device and any USB drive Android has looked through. */
    private fun findPhotos() = worker.execute {
        val found = ArrayList<Uri>()
        try {
            val all = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            contentResolver.query(
                all, arrayOf(MediaStore.Images.Media._ID), null, null, MediaStore.Images.Media.DATE_ADDED + " DESC"
            )?.use { while (it.moveToNext() && found.size < MAX_PHOTOS) found += ContentUris.withAppendedId(all, it.getLong(0)) }
        } catch (e: RuntimeException) {
            // Some projectors leave out Android's photo list. Browsing for files may still work.
        }
        runOnUiThread {
            if (isDestroyed || found.isEmpty()) return@runOnUiThread
            note.text = getString(R.string.tv_photos_hint)
            for (uri in found) {
                photos.addView(TileView(this, getString(R.string.tv_photo)).apply {
                    onSized = { w, h -> loadSmall(this, uri, w, h) }
                    setOnClickListener { use(uri) }
                })
            }
        }
    }

    private fun loadSmall(tile: TileView, uri: Uri, w: Int, h: Int) {
        if (worker.isShutdown) return
        worker.execute {
            val small = try {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                options.inSampleSize = Backgrounds.sample(options.outWidth, options.outHeight, w, h)
                options.inJustDecodeBounds = false
                val full = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                full?.let { android.media.ThumbnailUtils.extractThumbnail(it, w, h) }
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            if (small != null) runOnUiThread { tile.picture = small }
        }
    }

    private fun browse() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQUEST_FILE)
        } catch (e: RuntimeException) {
            toast(R.string.tv_no_file_app)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_FILE && resultCode == RESULT_OK) data?.data?.let { use(it) }
    }

    @Suppress("DEPRECATION") // The replacement needs Android 11.
    private fun use(uri: Uri) {
        if (busy) return
        busy = true
        note.text = getString(R.string.tv_photo_setting)
        val size = Point().also { windowManager.defaultDisplay.getRealSize(it) }
        val app = applicationContext
        thread {
            val copy = File(app.cacheDir, "photo")
            val worked = try {
                val from = app.contentResolver.openInputStream(uri) ?: throw IOException("Nothing to read")
                from.use { input -> copy.outputStream().use { input.copyTo(it) } }
                val photo = Backgrounds.decode(copy, size.x, size.y) ?: throw IOException("Not a photo")
                Backgrounds.savePhoto(app, photo, size.x, size.y)
                true
            } catch (e: Exception) {
                false
            } catch (e: OutOfMemoryError) {
                false
            }
            copy.delete()
            runOnUiThread {
                busy = false
                if (worked) {
                    prefs.photoNumber++
                    prefs.background = Backgrounds.PHOTO
                    done()
                } else {
                    note.text = getString(R.string.tv_photos_hint)
                    toast(R.string.tv_photo_failed)
                }
            }
        }
    }

    private fun done() {
        setResult(RESULT_OK)
        finish()
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQUEST_PERMISSION = 1
        const val REQUEST_FILE = 2
        const val MAX_PHOTOS = 60
    }
}
