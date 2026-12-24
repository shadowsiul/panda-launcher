package com.shadowsiul.pandalauncher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** A full-screen sheet that slides up over the home screen and can be swiped back down. */
@SuppressLint("ViewConstructor")
abstract class SlidePanel(context: Context) : LinearLayout(context) {
    var isOpen = false
        private set
    var onProgress: (Float) -> Unit = {}
    protected abstract val scroller: AbsListView

    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var closing = false
    private var tracker: VelocityTracker? = null

    init {
        orientation = VERTICAL
        isClickable = true // Touches must not fall through to the home screen.
        setBackgroundColor(context.getColor(R.color.panel))
        visibility = View.INVISIBLE
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
    }

    open fun onOpened() {}
    open fun onClosed() {}

    /** Follows a finger: 0 is closed, 1 is fully open. */
    fun dragTo(value: Float) {
        animator?.cancel()
        apply(value.coerceIn(0f, 1f))
    }

    fun settle(open: Boolean, animate: Boolean = true) {
        animator?.cancel()
        val wasOpen = isOpen
        isOpen = open
        if (open) {
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
            if (!wasOpen) onOpened()
        } else {
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            hideKeyboard()
        }
        val end = if (open) 1f else 0f
        if (!animate || progress == end) {
            apply(end)
            if (!open) onClosed()
            return
        }
        animator = ValueAnimator.ofFloat(progress, end).apply {
            duration = (120 + 180 * abs(end - progress)).toLong()
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                val v = it.animatedValue as Float
                apply(v)
                if (v == 0f && !isOpen) onClosed()
            }
            start()
        }
    }

    private fun apply(value: Float) {
        progress = value
        visibility = if (value == 0f) View.INVISIBLE else View.VISIBLE
        translationY = (1f - value) * height
        onProgress(value)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        translationY = (1f - progress) * h
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
        findFocus()?.clearFocus()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return closing
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) track(ev)
        return true
    }

    // The panel moves under the finger, so all of this uses screen coordinates.
    private fun track(ev: MotionEvent) {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        val moved = MotionEvent.obtain(ev)
        moved.setLocation(ev.rawX, ev.rawY)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                t.clear()
                downX = ev.rawX; downY = ev.rawY
                closing = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.rawY - downY
                if (!closing && dy > slop && dy > abs(ev.rawX - downX) && !scroller.canScrollVertically(-1)) {
                    closing = true
                }
                if (closing && height > 0) dragTo(1f - (dy - slop) / height)
            }
        }
        t.addMovement(moved)
        moved.recycle()
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (closing) {
                t.computeCurrentVelocity(1000)
                val v = t.yVelocity
                settle(if (abs(v) > dp(500)) v < 0 else progress > 0.6f)
            }
            closing = false
        }
    }

    fun setInsets(top: Int, bottom: Int) {
        setPadding(0, top, 0, 0)
        scroller.setPadding(scroller.paddingLeft, scroller.paddingTop, scroller.paddingRight, bottom + dp(12))
    }
}

/** All apps, with search and tabs. */
@SuppressLint("ViewConstructor")
class AppDrawer(
    context: Context,
    private val iconPx: Int,
    columns: Int,
    private val onLaunch: (AppEntry) -> Unit,
    private val onLongPress: (View, AppEntry) -> Unit,
) : SlidePanel(context) {

    var onSettings: () -> Unit = {}
    var onTabLongPress: (Tab) -> Unit = {}

    private var installed: List<AppEntry> = emptyList()
    private var config = DrawerConfig()
    private var showTabs = true
    private var all: List<AppEntry> = emptyList() // Everything that isn't hidden.
    private var tabs: List<Tab> = emptyList() // Tabs with at least one app in them.
    private var current: String? = null // null is the All tab.
    private var shown: List<AppEntry> = emptyList()

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView as? AppIconView ?: AppIconView(context, iconPx, onWallpaper = false).apply {
                layoutParams = AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, iconPx + dp(44)
                )
            }
            val app = shown[position]
            v.bind(app)
            v.setOnClickListener { onLaunch(app) }
            v.setOnLongClickListener { onLongPress(it, app); true }
            return v
        }
    }

    private val search = EditText(context).apply {
        hint = context.getString(R.string.search_apps)
        setTextColor(context.getColor(R.color.ink))
        setHintTextColor(context.getColor(R.color.ink_soft))
        textSize = 17f
        maxLines = 1
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setBackgroundResource(R.drawable.search_field)
        setPadding(dp(20), dp(13), dp(20), dp(13))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = filter()
        })
        setOnEditorActionListener { _, _, _ ->
            shown.firstOrNull()?.let(onLaunch)
            true
        }
    }

    private val grid = GridView(context).apply {
        numColumns = columns
        clipToPadding = false
        setSelector(android.R.color.transparent)
        isVerticalScrollBarEnabled = false
        setPadding(dp(8), dp(8), dp(8), 0)
    }
    override val scroller: AbsListView get() = grid

    private val tabRow = LinearLayout(context).apply { setPadding(dp(12), 0, dp(12), dp(4)) }
    private val tabBar = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(tabRow)
    }
    private val body = FrameLayout(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var onGrid = false
    private var swiping = false

    private val empty = TextView(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        textSize = 15f
        setTextColor(context.getColor(R.color.ink_soft))
        setPadding(dp(24), dp(48), dp(24), 0)
        visibility = View.GONE
    }

    init {
        addView(LinearLayout(context).apply {
            setGravity(Gravity.CENTER_VERTICAL)
            setPadding(dp(16), dp(12), dp(8), dp(8))
            addView(search, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_tune)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = context.getString(R.string.settings)
                setOnClickListener { onSettings() }
            }, LayoutParams(dp(48), dp(48)))
        })
        addView(tabBar)
        body.addView(grid)
        body.addView(empty)
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        grid.adapter = adapter
    }

    fun setApps(apps: List<AppEntry>, config: DrawerConfig, showTabs: Boolean) {
        installed = apps
        this.config = config
        this.showTabs = showTabs
        all = installed.filter { it.key !in config.hidden }
        val used = all.mapNotNull { config.tabOf(it.key, it.category) }.toSet()
        tabs = if (showTabs) config.tabs.filter { it.id in used } else emptyList()
        if (tabs.none { it.id == current }) current = null
        tabRow.removeAllViews()
        if (tabs.isNotEmpty()) (listOf<Tab?>(null) + tabs).forEach { tabRow.addView(chip(it)) }
        filter()
    }

    private fun chip(tab: Tab?) = TextView(context).apply {
        tag = tab?.id
        text = tab?.name ?: context.getString(R.string.all_apps)
        textSize = 14f
        gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(16), 0, dp(16), 0)
        setBackgroundResource(R.drawable.tab_background)
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(4), 0, dp(4), 0) }
        setOnClickListener { select(tab?.id) }
        if (tab != null) setOnLongClickListener { onTabLongPress(tab); true }
    }

    private fun select(id: String?) {
        if (id == current) return
        current = id
        filter()
        grid.setSelection(0)
    }

    private fun showCurrentTab() {
        for (i in 0 until tabRow.childCount) {
            val v = tabRow.getChildAt(i) as TextView
            val on = v.tag == current
            v.isSelected = on
            v.setTextColor(context.getColor(if (on) R.color.panel else R.color.ink))
            if (on) tabBar.post { tabBar.smoothScrollTo(v.left - (tabBar.width - v.width) / 2, 0) }
        }
    }

    // A sideways swipe over the apps moves to the next or previous tab.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (super.onInterceptTouchEvent(ev)) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.rawX; startY = ev.rawY
                onGrid = ev.y >= body.top
                swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.rawX - startX)
                if (onGrid && tabBar.visibility == View.VISIBLE && dx > slop * 1.5f && dx > 1.5f * abs(ev.rawY - startY)) {
                    swiping = true
                }
            }
        }
        return swiping
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!swiping) return super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP) {
            val dx = ev.rawX - startX
            if (abs(dx) > dp(48)) {
                val order = listOf<String?>(null) + tabs.map { it.id }
                order.getOrElse(order.indexOf(current) + if (dx < 0) 1 else -1) { current }.let(::select)
            }
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swiping = false
        return true
    }

    fun setColumns(columns: Int) {
        grid.numColumns = columns
    }

    private fun filter() {
        val q = search.text.toString().trim()
        // Searching looks through every tab.
        val pool = if (q.isNotEmpty() || current == null) all
        else all.filter { config.tabOf(it.key, it.category) == current }
        shown = searchApps(pool, q) { it.label }
        tabBar.visibility = if (tabs.isEmpty() || q.isNotEmpty()) View.GONE else View.VISIBLE
        showCurrentTab()
        empty.visibility = if (shown.isEmpty() && q.isNotEmpty()) View.VISIBLE else View.GONE
        empty.text = context.getString(R.string.no_apps_match, q)
        adapter.notifyDataSetChanged()
    }

    override fun onClosed() {
        if (search.text.isNotEmpty()) search.setText("")
        select(null)
        grid.setSelection(0)
    }
}

/** Matches at the start of the name first, then the start of any word, then anywhere. */
fun <T> searchApps(all: List<T>, query: String, label: (T) -> String): List<T> {
    if (query.isEmpty()) return all
    fun rank(name: String): Int = when {
        name.startsWith(query, ignoreCase = true) -> 0
        name.split(' ', '-', '.').any { it.startsWith(query, ignoreCase = true) } -> 1
        name.contains(query, ignoreCase = true) -> 2
        else -> 3
    }
    return all.map { it to rank(label(it)) }.filter { it.second < 3 }.sortedBy { it.second }.map { it.first }
}
