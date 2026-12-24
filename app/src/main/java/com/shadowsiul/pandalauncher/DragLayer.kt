package com.shadowsiul.pandalauncher

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Root of the launcher. It can take over a touch that is already under way (to drag something that
 * was long-pressed) and it recognises the swipe up that opens the app drawer.
 */
class DragLayer(context: Context) : FrameLayout(context) {
    var touchX = 0f
        private set
    var touchY = 0f
        private set

    /** Whether a swipe up starting at this point may open the drawer. */
    var canPull: (x: Float, y: Float) -> Boolean = { _, _ -> false }
    var onPull: (distance: Float) -> Unit = {}
    var onPullEnd: (velocityY: Float) -> Unit = {}

    private var grabber: ((MotionEvent) -> Unit)? = null
    private var childrenCancelled = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var allowed = false
    private var pulling = false
    private var tracker: VelocityTracker? = null

    val isGrabbed: Boolean get() = grabber != null

    /** Sends the rest of the current touch to [handler], after telling the child views it was cancelled. */
    fun grab(handler: (MotionEvent) -> Unit) {
        grabber = handler
        childrenCancelled = false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        touchX = ev.x
        touchY = ev.y
        val g = grabber ?: return super.dispatchTouchEvent(ev)
        if (!childrenCancelled) {
            childrenCancelled = true
            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        val ending = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL
        if (ending) grabber = null
        g(ev)
        return true
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        return pulling
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) track(ev)
        return true
    }

    private fun track(ev: MotionEvent) {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                t.clear()
                t.addMovement(ev)
                downX = ev.x; downY = ev.y
                pulling = false
                allowed = canPull(ev.x, ev.y)
            }
            MotionEvent.ACTION_MOVE -> {
                val up = downY - ev.y
                if (allowed && !pulling && up > slop && up > abs(ev.x - downX)) pulling = true
                if (pulling) onPull(up - slop)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false
                    t.computeCurrentVelocity(1000)
                    onPullEnd(t.yVelocity)
                }
            }
        }
    }
}
