package com.shadowsiul.pandalauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

fun View.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

/** An app icon with its name underneath, centred in whatever cell it is given. */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class AppIconView(context: Context, private val iconPx: Int, onWallpaper: Boolean) : TextView(context) {
    var showLabel = true
        set(value) {
            if (field == value) return
            field = value
            text = if (value) contentDescription else ""
            requestLayout()
        }

    init {
        gravity = Gravity.CENTER_HORIZONTAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        textSize = 12f
        includeFontPadding = false
        compoundDrawablePadding = dp(6)
        isClickable = true
        if (onWallpaper) {
            setTextColor(Color.WHITE)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xB0000000.toInt())
        } else {
            setTextColor(context.getColor(R.color.ink))
        }
    }

    fun bind(app: AppEntry?) {
        contentDescription = app?.label.orEmpty()
        text = if (showLabel) app?.label.orEmpty() else ""
        val icon = app?.let { BitmapDrawable(resources, it.icon) }
        icon?.setBounds(0, 0, iconPx, iconPx)
        setCompoundDrawables(null, icon, null, null)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            val label = if (showLabel) compoundDrawablePadding + lineHeight else 0
            val top = maxOf(0, (MeasureSpec.getSize(heightSpec) - iconPx - label) / 2)
            if (paddingTop != top) setPadding(dp(3), top, dp(3), 0)
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        alpha = if (isPressed) 0.7f else 1f
    }
}

class CellParams(var x: Int, var y: Int, var w: Int, var h: Int) :
    ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)

/** One page of the home screen, or the dock: children sit on a fixed grid of cells. */
@SuppressLint("ViewConstructor")
class CellLayout(context: Context, cols: Int, rows: Int) : ViewGroup(context) {
    var cols = cols
        private set
    var rows = rows
        private set
    val cellW: Float get() = (width - paddingLeft - paddingRight) / cols.toFloat()
    val cellH: Float get() = (height - paddingTop - paddingBottom) / rows.toFloat()

    private var highlight: CellParams? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val rect = RectF()

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    fun setGrid(cols: Int, rows: Int) {
        if (cols == this.cols && rows == this.rows) return
        this.cols = cols
        this.rows = rows
        requestLayout()
    }

    fun setHighlight(x: Int, y: Int, w: Int, h: Int) {
        val old = highlight
        if (old != null && old.x == x && old.y == y && old.w == w && old.h == h) return
        highlight = CellParams(x, y, w, h)
        invalidate()
    }

    fun clearHighlight() {
        if (highlight != null) {
            highlight = null
            invalidate()
        }
    }

    fun place(view: View, item: HomeItem) {
        val p = view.layoutParams as? CellParams
        if (view.parent === this && p != null) {
            if (p.x == item.x && p.y == item.y && p.w == item.w && p.h == item.h) return
            p.x = item.x; p.y = item.y; p.w = item.w; p.h = item.h
            view.requestLayout()
        } else {
            (view.parent as? ViewGroup)?.removeView(view)
            addView(view, CellParams(item.x, item.y, item.w, item.h))
        }
    }

    private fun bounds(p: CellParams, w: Int, h: Int, out: RectF) {
        val cw = (w - paddingLeft - paddingRight) / cols.toFloat()
        val ch = (h - paddingTop - paddingBottom) / rows.toFloat()
        out.set(
            paddingLeft + p.x * cw, paddingTop + p.y * ch,
            paddingLeft + (p.x + p.w) * cw, paddingTop + (p.y + p.h) * ch,
        )
    }

    /** Where an item covering these cells is drawn, relative to this view. */
    fun cellBounds(x: Int, y: Int, w: Int, h: Int) =
        RectF().also { bounds(CellParams(x, y, w, h), width, height, it) }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            bounds(c.layoutParams as CellParams, w, h, rect)
            c.measure(
                MeasureSpec.makeMeasureSpec(maxOf(0, rect.width().toInt()), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(maxOf(0, rect.height().toInt()), MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            bounds(c.layoutParams as CellParams, r - l, b - t, rect)
            val x = rect.left.toInt()
            val y = rect.top.toInt()
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val p = highlight ?: return
        bounds(p, width, height, rect)
        rect.inset(dp(4).toFloat(), dp(4).toFloat())
        canvas.drawRoundRect(rect, dp(18).toFloat(), dp(18).toFloat(), fill)
    }
}

/** The swipeable row of home pages. */
class Workspace(context: Context) : ViewGroup(context) {
    var currentPage = 0
        private set
    var onScrolled: (position: Float) -> Unit = {}
    var onEmptyLongPress: () -> Unit = {}
    var onEmptyDoubleTap: () -> Unit = {}

    private val scroller = OverScroller(context)
    private val config = ViewConfiguration.get(context)
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var paging = false
    private var tapping = false // A touch on empty space that hasn't moved yet.
    private val doubleTap = DoubleTap(
        ViewConfiguration.getLongPressTimeout().toLong(), ViewConfiguration.getDoubleTapTimeout().toLong(),
        config.scaledDoubleTapSlop.toFloat(),
    )
    private val longPress = Runnable { if (!paging) onEmptyLongPress() }

    fun page(i: Int) = getChildAt(i) as CellLayout

    fun setPages(count: Int, cols: Int, rows: Int) {
        while (childCount > count) removeViewAt(childCount - 1)
        while (childCount < count) {
            addView(CellLayout(context, cols, rows).apply { setPadding(dp(8), 0, dp(8), 0) })
        }
        for (i in 0 until childCount) page(i).setGrid(cols, rows)
        if (currentPage >= count) goTo(count - 1, false)
        notifyScroll()
    }

    fun goTo(page: Int, animate: Boolean) {
        currentPage = page.coerceIn(0, maxOf(0, childCount - 1))
        val target = currentPage * width
        if (!scroller.isFinished) scroller.abortAnimation()
        if (animate && width > 0) {
            scroller.startScroll(scrollX, 0, target - scrollX, 0, 320)
            postInvalidateOnAnimation()
        } else {
            scrollTo(target, 0)
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        notifyScroll()
    }

    private fun notifyScroll() = onScrolled(if (width > 0) scrollX / width.toFloat() else 0f)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) {
            scroller.abortAnimation()
            scrollTo(currentPage * w, 0)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return paging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // Only reached when no icon or widget took the touch, so this is empty space.
            if (!paging) {
                tapping = true
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
        } else {
            track(ev)
        }
        return true
    }

    private fun track(ev: MotionEvent) {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                paging = !scroller.isFinished // Catch a page that is still moving.
                scroller.abortAnimation()
                tapping = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (maxOf(abs(dx), abs(dy)) > config.scaledTouchSlop) {
                    removeCallbacks(longPress)
                    tapping = false
                }
                if (!paging && abs(dx) > config.scaledTouchSlop && abs(dx) > abs(dy)) {
                    paging = true
                    lastX = ev.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (paging) {
                    val max = (childCount - 1) * width
                    var step = lastX - ev.x
                    if (scrollX + step < 0 || scrollX + step > max) step /= 3 // Rubber band at the ends.
                    scrollBy(step.roundToInt(), 0)
                    lastX = ev.x
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (paging) {
                    t.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    val v = t.xVelocity
                    val here = if (width > 0) scrollX / width.toFloat() else 0f
                    val target = when {
                        ev.actionMasked == MotionEvent.ACTION_CANCEL || abs(v) < dp(400) -> here.roundToInt()
                        v < 0 -> kotlin.math.floor(here).toInt() + 1
                        else -> kotlin.math.ceil(here).toInt() - 1
                    }
                    goTo(target, true)
                }
                paging = false
                if (!tapping || ev.actionMasked == MotionEvent.ACTION_CANCEL) doubleTap.reset()
                else if (doubleTap.tap(ev.downTime, ev.eventTime, ev.x, ev.y)) onEmptyDoubleTap()
                tapping = false
                t.recycle()
                tracker = null
            }
        }
    }
}

/** Dots showing which home page is in view. */
class PageDots(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var count = 1
    private var position = 0f

    fun set(count: Int, position: Float) {
        this.count = count
        this.position = position
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val gap = dp(14).toFloat()
        val left = width / 2f - gap * (count - 1) / 2f
        for (i in 0 until count) {
            val near = (1f - abs(position - i)).coerceIn(0f, 1f)
            paint.color = Color.argb((110 + 145 * near).toInt(), 255, 255, 255)
            canvas.drawCircle(left + i * gap, height / 2f, dp(1) * (2.5f + near), paint)
        }
    }
}
