package com.shadowsiul.pandalauncher.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.ScrollView
import com.shadowsiul.pandalauncher.dp

/** One tile. It only ever draws a finished picture and, when selected, an outline. */
@SuppressLint("ViewConstructor")
class TileView(context: Context, val label: String) : View(context) {
    var picture: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Being moved with the arrow buttons. */
    var moving = false
        set(value) {
            field = value
            invalidate()
        }

    /** Called with the tile's size once it's known. */
    var onSized: (Int, Int) -> Unit = { _, _ -> }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3).toFloat()
    }

    init {
        isFocusable = true
        contentDescription = label
        if (android.os.Build.VERSION.SDK_INT >= 26) turnOffSystemHighlight()
    }

    /** Android 8+ tints the selected item. The outline already shows it. */
    private fun turnOffSystemHighlight() {
        try {
            View::class.java.getMethod("setDefaultFocusHighlightEnabled", Boolean::class.javaPrimitiveType).invoke(this, false)
        } catch (e: ReflectiveOperationException) {
            // Only a small difference in looks.
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0 && h > 0) onSized(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val radius = Tile.radius(height)
        val ready = picture
        if (ready != null) {
            canvas.drawBitmap(ready, null, Rect(0, 0, width, height), paint)
        } else {
            paint.color = Tile.CARD
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
            Tile.drawLabel(canvas, label, width, height, height * 0.54f)
        }
        if (isFocused || moving) {
            outline.color = if (moving) 0xFFFFC857.toInt() else Color.WHITE
            val half = outline.strokeWidth / 2
            canvas.drawRoundRect(half, half, width - half, height - half, radius, radius, outline)
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(gainFocus, direction, previous)
        val size = if (gainFocus) 1.08f else 1f
        translationZ = if (gainFocus) dp(4).toFloat() else 0f // In front of its neighbours. No shadow, which is slow.
        animate().scaleX(size).scaleY(size).setDuration(110).start()
        invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }
}

/** Lays tiles out in rows of 16:9 boxes. */
@SuppressLint("ViewConstructor")
class TileGrid(context: Context, columns: Int) : ViewGroup(context) {
    var columns = columns
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val gap = dp(14)

    init {
        clipChildren = false
    }

    private fun tileWidth(width: Int) = (width - gap * (columns - 1)) / columns

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val w = tileWidth(width)
        val h = w * 9 / 16
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(width, if (rows == 0) 0 else rows * h + (rows - 1) * gap)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = tileWidth(r - l)
        val h = w * 9 / 16
        for (i in 0 until childCount) {
            val x = i % columns * (w + gap)
            val y = i / columns * (h + gap)
            getChildAt(i).layout(x, y, x + w, y + h)
        }
    }
}

/** Keeps some space around the selected tile, and shows the very top when the first rows are selected. */
class HomeScroll(context: Context) : ScrollView(context) {
    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        overScrollMode = OVER_SCROLL_NEVER
    }

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        val room = Rect(rect)
        room.inset(0, -dp(40))
        if (room.top < height / 3) room.top = 0
        return super.computeScrollDeltaToGetChildRectOnScreen(room)
    }
}
