package com.shadowsiul.pandalauncher.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import java.io.File
import java.io.IOException

/** The picture behind the home screen. A photo is kept at exactly the screen's size, so it opens fast. */
object Backgrounds {
    const val PHOTO = -1

    /** Built in, so there's always something to choose even without photos. Top left to bottom right. */
    val COLORS = listOf(
        intArrayOf(0xFF1D2A20.toInt(), 0xFF0B100C.toInt()),
        intArrayOf(0xFF16283A.toInt(), 0xFF080D14.toInt()),
        intArrayOf(0xFF33203A.toInt(), 0xFF100A14.toInt()),
        intArrayOf(0xFF3A2418.toInt(), 0xFF120B07.toInt()),
        intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt()),
    )

    fun color(number: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, COLORS.getOrElse(number) { COLORS[0] })

    private fun file(context: Context) = File(context.filesDir, "background.jpg")

    fun loadPhoto(context: Context): Bitmap? = BitmapFactory.decodeFile(file(context).path)

    /** Crops [photo] to the middle, darkens it a little so the tiles stand out, and keeps it. */
    fun savePhoto(context: Context, photo: Bitmap, w: Int, h: Int) {
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = maxOf(w / photo.width.toFloat(), h / photo.height.toFloat())
        val place = Matrix().apply {
            setScale(scale, scale)
            postTranslate((w - photo.width * scale) / 2, (h - photo.height * scale) / 2)
        }
        Canvas(result).apply {
            drawBitmap(photo, place, Paint(Paint.FILTER_BITMAP_FLAG))
            drawColor(0x59000000)
        }
        val next = File(context.filesDir, "background.new")
        val written = next.outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        if (!written || !next.renameTo(file(context))) throw IOException("Couldn't save the photo")
    }

    /** Reads a photo the right way up, no bigger than it needs to be to fill [w] by [h]. */
    fun decode(file: File, w: Int, h: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inSampleSize = sample(options.outWidth, options.outHeight, w, h)
        options.inJustDecodeBounds = false
        val raw = BitmapFactory.decodeFile(file.path, options) ?: return null
        val degrees = try {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: IOException) {
            0f // Not every kind of picture has this information.
        }
        if (degrees == 0f) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { setRotate(degrees) }, true)
    }

    /** How far a photo can be shrunk while loading. Projectors have little memory, so there's a hard limit too. */
    fun sample(photoW: Int, photoH: Int, w: Int, h: Int): Int {
        var sample = 1
        while (
            (minOf(photoW, photoH) / (sample * 2) >= maxOf(w, h)) ||
            (photoW / (sample * 2) >= w && photoH / (sample * 2) >= h) ||
            photoW.toLong() * photoH / (sample * sample) > 8_000_000L
        ) sample *= 2
        return sample
    }
}
