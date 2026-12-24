package com.shadowsiul.pandalauncher

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

class WidgetHost(context: Context) : AppWidgetHost(context, 1024) {
    var onProviders: () -> Unit = {}
    override fun onCreateView(context: Context, id: Int, info: AppWidgetProviderInfo?): AppWidgetHostView =
        WidgetView(context)
    override fun onProvidersChanged() = onProviders()
}

/** A live widget that still notices a long press, even when its own buttons and lists take the touch. */
class WidgetView(context: Context) : AppWidgetHostView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private val longPress = Runnable { performLongClick() }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE ->
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        super.dispatchTouchEvent(ev)
        return true
    }

    // The timer above handles long presses. This stops View from starting a second one.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent) = true

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val d = resources.displayMetrics.density
        val wDp = (w / d).toInt()
        val hDp = (h / d).toInt()
        // Lets the widget choose the layout that suits its new size.
        post {
            @Suppress("DEPRECATION")
            if (appWidgetInfo != null) updateAppWidgetSize(Bundle(), wDp, hDp, wDp, hDp)
        }
    }
}

object WidgetSizes {
    /** Cells a widget should start with: what it asks for on Android 12+, otherwise worked out from its minimum size. */
    fun span(info: AppWidgetProviderInfo, cellW: Float, cellH: Float, cols: Int, rows: Int): Pair<Int, Int> {
        val w = target(info, "targetCellWidth") ?: cells(info.minWidth, cellW)
        val h = target(info, "targetCellHeight") ?: cells(info.minHeight, cellH)
        return w.coerceIn(1, cols) to h.coerceIn(1, rows)
    }

    private fun cells(px: Int, cell: Float) = if (cell > 0) ceil(px / cell - 0.1f).toInt() else 1

    // Public fields added in Android 12, looked up by name so older versions still run this code.
    private fun target(info: AppWidgetProviderInfo, name: String): Int? = try {
        AppWidgetProviderInfo::class.java.getField(name).getInt(info).takeIf { it > 0 }
    } catch (e: ReflectiveOperationException) {
        null
    }
}

/** Draws the previews apps provide as a layout (Android 12+) or generate themselves (Android 15+). */
object WidgetPreviews {
    /** A view showing the widget's own preview, or null when it only has a picture or nothing at all. */
    fun create(context: Context, info: AppWidgetProviderInfo): View? = try {
        val view = PreviewView(context)
        val generated = generated(context, info)
        val layout = number(info, "previewLayout")
        when {
            generated != null -> {
                view.setAppWidget(-1, info)
                view.updateAppWidget(generated)
            }
            layout != 0 -> {
                // With no content yet, a widget view shows its initial layout: point that at the preview.
                view.setAppWidget(-1, info.clone().apply { initialLayout = layout })
                view.updateAppWidget(null)
            }
            else -> view.failed = true
        }
        view.takeUnless { it.failed }
    } catch (e: Exception) {
        null // A broken preview just falls back to the app's picture or icon.
    }

    private fun generated(context: Context, info: AppWidgetProviderInfo): RemoteViews? {
        val homeScreen = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        if (number(info, "generatedPreviewCategories") and homeScreen == 0) return null
        return AppWidgetManager::class.java
            .getMethod("getWidgetPreview", ComponentName::class.java, UserHandle::class.java, Int::class.javaPrimitiveType)
            .invoke(AppWidgetManager.getInstance(context), info.provider, info.profile, homeScreen) as? RemoteViews
    }

    // Public fields that older Android versions don't have, so they are looked up by name.
    private fun number(info: AppWidgetProviderInfo, name: String): Int = try {
        AppWidgetProviderInfo::class.java.getField(name).getInt(info)
    } catch (e: ReflectiveOperationException) {
        0
    }

    private class PreviewView(context: Context) : AppWidgetHostView(context) {
        var failed = false
        override fun getErrorView(): View {
            failed = true
            return super.getErrorView()
        }
    }
}

/** Lays its child out at full size, then shrinks the picture of it to fit. Never takes touches. */
class ShrinkBox(context: Context) : ViewGroup(context) {
    private var fullW = 1
    private var fullH = 1

    fun show(view: View?, w: Int, h: Int) {
        removeAllViews()
        if (view == null) return
        fullW = maxOf(1, w)
        fullH = maxOf(1, h)
        (view.parent as? ViewGroup)?.removeView(view)
        addView(view, LayoutParams(fullW, fullH))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(fullW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(fullH, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val scale = minOf(1f, (r - l) / fullW.toFloat(), (b - t) / fullH.toFloat())
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, 0, fullW, fullH)
            c.pivotX = 0f
            c.pivotY = 0f
            c.scaleX = scale
            c.scaleY = scale
            c.translationX = ((r - l) - fullW * scale) / 2
            c.translationY = ((b - t) - fullH * scale) / 2
        }
    }
}

/** Every widget installed, grouped by app. Tapping one adds it. */
@SuppressLint("ViewConstructor")
class WidgetPicker(
    context: Context,
    private val spanOf: (AppWidgetProviderInfo) -> Pair<Int, Int>,
    private val cellSize: () -> Pair<Float, Float>,
    private val onPick: (AppWidgetProviderInfo) -> Unit,
) : SlidePanel(context) {

    private sealed class Row {
        class Header(val title: String) : Row()
        class Widget(val info: AppWidgetProviderInfo, val label: String) : Row() {
            private var previewTried = false
            private var preview: View? = null

            /** Built once, the first time the row is seen. */
            fun preview(context: Context): View? {
                if (!previewTried) {
                    previewTried = true
                    preview = WidgetPreviews.create(context, info)
                }
                return preview
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var rows: List<Row> = emptyList()

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun isEnabled(position: Int) = rows[position] is Row.Widget
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View =
            when (val row = rows[position]) {
                is Row.Header -> (convertView as? TextView ?: header()).apply { text = row.title }
                is Row.Widget -> (convertView as? WidgetRow ?: WidgetRow(context)).apply { bind(row) }
            }
    }

    private val listView = ListView(context).apply {
        divider = null
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        setPadding(dp(16), 0, dp(16), 0)
        setOnItemClickListener { _, _, position, _ -> (rows[position] as? Row.Widget)?.let { onPick(it.info) } }
    }
    override val scroller: AbsListView get() = listView

    init {
        addView(TextView(context).apply {
            text = context.getString(R.string.widgets)
            textSize = 24f
            setTextColor(context.getColor(R.color.ink))
            setPadding(dp(24), dp(20), dp(24), dp(8))
        })
        addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        listView.adapter = adapter
    }

    private fun header() = TextView(context).apply {
        textSize = 14f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(context.getColor(R.color.accent))
        setPadding(dp(8), dp(20), dp(8), dp(6))
    }

    override fun onOpened() = reload()

    fun shutdown() {
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    fun reload() {
        val pm = context.packageManager
        val widgets = AppWidgetManager.getInstance(context)
        val users = context.getSystemService(Context.USER_SERVICE) as UserManager
        val byApp = users.userProfiles.flatMap { widgets.getInstalledProvidersForProfile(it) }.groupBy { info ->
            try {
                pm.getApplicationInfo(info.provider.packageName, 0).loadLabel(pm).toString()
            } catch (e: Exception) {
                info.provider.packageName // The app exists only in the work profile.
            }
        }
        rows = byApp.toSortedMap(String.CASE_INSENSITIVE_ORDER).flatMap { (app, infos) ->
            listOf(Row.Header(app)) + infos.map { Row.Widget(it, it.loadLabel(pm).orEmpty()) }.sortedBy { it.label }
        }
        adapter.notifyDataSetChanged()
    }

    private inner class WidgetRow(context: Context) : LinearLayout(context) {
        private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        private val live = ShrinkBox(context)
        private val name = TextView(context).apply {
            textSize = 16f
            setTextColor(context.getColor(R.color.ink))
        }
        private val size = TextView(context).apply {
            textSize = 13f
            setTextColor(context.getColor(R.color.ink_soft))
        }

        init {
            setGravity(Gravity.CENTER_VERTICAL)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            // Without this, buttons inside a preview would stop the list from noticing taps on the row.
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            addView(FrameLayout(context).apply {
                addView(image)
                addView(live)
            }, LayoutParams(dp(112), dp(80)))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(16), 0, 0, 0)
                addView(name)
                addView(size)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }

        fun bind(row: Row.Widget) {
            val (w, h) = spanOf(row.info)
            name.text = row.label
            size.text = context.getString(R.string.widget_size, w, h)
            image.setImageDrawable(null)
            tag = row
            val view = row.preview(context)
            val (cellW, cellH) = cellSize()
            live.show(view, (w * cellW).toInt(), (h * cellH).toInt())
            if (view != null || worker.isShutdown) return
            worker.execute {
                val preview: Drawable? = try {
                    row.info.loadPreviewImage(context, 0) ?: row.info.loadIcon(context, 0)
                } catch (e: Exception) {
                    null
                }
                main.post { if (tag === row) image.setImageDrawable(preview) }
            }
        }
    }
}

/** Handles around a widget for changing its size. Works in whole cells. */
@SuppressLint("ViewConstructor")
class ResizeFrame(
    context: Context,
    private val page: CellLayout,
    private val pageX: Int,
    private val pageY: Int,
    private var item: HomeItem,
    private val tryResize: (HomeItem) -> Boolean,
    private val onDone: () -> Unit,
) : View(context) {
    private enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.handle)
        style = Paint.Style.STROKE
        strokeWidth = dp(2).toFloat()
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.handle) }
    private var edge: Edge? = null

    private fun frame(): RectF = page.cellBounds(item.x, item.y, item.w, item.h)
        .apply { offset(pageX.toFloat(), pageY.toFloat()) }

    override fun onDraw(canvas: Canvas) {
        val f = frame()
        val r = dp(8).toFloat()
        canvas.drawRoundRect(f, dp(16).toFloat(), dp(16).toFloat(), line)
        canvas.drawCircle(f.left, f.centerY(), r, dot)
        canvas.drawCircle(f.right, f.centerY(), r, dot)
        canvas.drawCircle(f.centerX(), f.top, r, dot)
        canvas.drawCircle(f.centerX(), f.bottom, r, dot)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                edge = edgeAt(ev.x, ev.y)
                if (edge == null) onDone()
            }
            MotionEvent.ACTION_MOVE -> edge?.let { drag(it, ev.x, ev.y) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> edge = null
        }
        return true
    }

    private fun edgeAt(x: Float, y: Float): Edge? {
        val f = frame()
        val reach = dp(32).toFloat()
        return listOf(
            Edge.LEFT to Pair(f.left, f.centerY()), Edge.RIGHT to Pair(f.right, f.centerY()),
            Edge.TOP to Pair(f.centerX(), f.top), Edge.BOTTOM to Pair(f.centerX(), f.bottom),
        ).map { (e, p) -> e to maxOf(abs(p.first - x), abs(p.second - y)) }
            .filter { it.second <= reach }.minByOrNull { it.second }?.first
    }

    private fun drag(edge: Edge, x: Float, y: Float) {
        val col = ((x - pageX - page.paddingLeft) / page.cellW).roundToInt()
        val row = ((y - pageY - page.paddingTop) / page.cellH).roundToInt()
        val right = item.x + item.w
        val bottom = item.y + item.h
        val next = when (edge) {
            Edge.LEFT -> col.coerceIn(0, right - 1).let { item.copy(x = it, w = right - it) }
            Edge.TOP -> row.coerceIn(0, bottom - 1).let { item.copy(y = it, h = bottom - it) }
            Edge.RIGHT -> item.copy(w = col.coerceIn(item.x + 1, page.cols) - item.x)
            Edge.BOTTOM -> item.copy(h = row.coerceIn(item.y + 1, page.rows) - item.y)
        }
        if (next != item && tryResize(next)) {
            item = next
            invalidate()
        }
    }
}
