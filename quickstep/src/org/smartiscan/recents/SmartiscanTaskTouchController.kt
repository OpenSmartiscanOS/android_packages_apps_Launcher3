/*
 * Vertical gestures on a card (A11 RecentsPsp TaskView.onTouchEvent / doingSwipeAnimation):
 * - swipe up: the card follows the finger, progress = travel / (card height + card top); released past half,
 *   or flung up faster than 1200 px/s past 5%, it flies off and the task is removed; otherwise it springs
 *   back in 200 ms. A locked card moves only 20% of the travel and always springs back.
 * - pull down: the card follows at 30% of the travel; past 150 px (card translation) the lock toggles once
 *   per gesture; it springs back.
 * Horizontal moves stay with the carousel. Taps stay with the card (launch).
 */
package org.smartiscan.recents

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.android.launcher3.util.TouchController
import com.android.quickstep.RecentsActivity
import com.android.quickstep.fallback.RecentsState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

class SmartiscanTaskTouchController(private val container: RecentsActivity) : TouchController {
    private val view: SmartiscanRecentsView? get() = container.getOverviewPanel() as? SmartiscanRecentsView
    private val slop = ViewConfiguration.get(container).scaledPagingTouchSlop
    private var card: SmartiscanTaskView? = null
    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var progress = 0f
    private var pinChanged = false
    /** Recent raw (time, y) samples: velocity of the last 100 ms (A11 VelocityTracker, px/s, up < 0). */
    private val samples = ArrayDeque<Pair<Long, Float>>()

    private fun sample(ev: MotionEvent) {
        samples.addLast(ev.eventTime to ev.rawY)
        while (samples.size > 2 && ev.eventTime - samples.first().first > VELOCITY_WINDOW_MS) samples.removeFirst()
    }

    private fun velocityY(): Float {
        if (samples.size < 2) return 0f
        val (t0, y0) = samples.first()
        val (t1, y1) = samples.last()
        return if (t1 > t0) (y1 - y0) * 1000f / (t1 - t0) else 0f
    }
    private var anim: ValueAnimator? = null

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                card = null
                swiping = false
                val v = view ?: return false
                // interactive as RecentsDragLayer sees it: focused, or showing the live tile (no focus then)
                val interactive = container.rootView.hasWindowFocus() || container.stateManager.state.hasLiveTile()
                if (anim != null || !container.isInState(RecentsState.DEFAULT) || !interactive) return false
                card = v.smartiscanTaskViews().filterIsInstance<SmartiscanTaskView>()
                    .firstOrNull { v.isTaskViewVisible(it) && container.dragLayer.isEventOverView(it, ev) }
                    ?: return false
                downX = ev.rawX
                downY = ev.rawY
                samples.clear()
                sample(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                val c = card ?: return false
                sample(ev)
                val dx = abs(ev.rawX - downX)
                val dy = abs(ev.rawY - downY)
                if (dy > dx && dy > slop) {
                    swiping = true
                    pinChanged = false
                    progress = 0f
                    downX = ev.rawX
                    downY = ev.rawY
                    view?.beginSmartiscanDismiss(c)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> card = null
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        val c = card ?: return false
        if (!swiping) return false
        // the UP repeats the last position: up to the last move only
        if (ev.actionMasked == MotionEvent.ACTION_MOVE) sample(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                progress = ((downY - ev.rawY) / span(c)).coerceIn(-1f, 1f)
                apply(c, progress)
                if (c.translationY > pullThreshold() && !pinChanged) {
                    pinChanged = true
                    view?.togglePin(c)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (c.translationY > pullThreshold() && (ev.actionMasked == MotionEvent.ACTION_CANCEL || !pinChanged)) {
                    view?.togglePin(c)
                }
                pinChanged = false
                finish(c, velocityY().toInt())
                card = null
                swiping = false
            }
        }
        return true
    }

    private fun span(c: SmartiscanTaskView) = (c.height + c.top).toFloat()

    private fun pullThreshold() = SmartiscanRecents.designPx(container, PULL_PIN_PX)

    /** A11 TaskView.updateSwipePosition + RecentsView.updateTaskDismissAnimationAnimation. */
    private fun apply(c: SmartiscanTaskView, p: Float) {
        var q = p
        if (q > 0 && c.isPinned) q *= PINNED_DAMPING
        if (q < 0) q *= PULL_DAMPING
        c.translationY = -q * span(c)
        view?.updateSmartiscanDismiss(c, max(q, 0f))
    }

    /** A11 doingSwipeAnimation: remove or spring back; durations as A11 (including its int division). */
    private fun finish(c: SmartiscanTaskView, velocityY: Int) {
        if (android.util.Log.isLoggable(TAG, android.util.Log.DEBUG)) {
            android.util.Log.d(TAG, "release progress=$progress v=$velocityY pinned=${c.isPinned}")
        }
        val remove = !c.isPinned && ((velocityY < -1200 && progress > 0.05f && c.translationY < 0) || progress > 0.5f)
        val duration = if (!remove) 200L else {
            val v = abs(velocityY)
            val p = abs(progress)
            // A11: velocityY is an int, v / 3000 is an integer division (kept, user 2026-12-09)
            val deltaV = (1 - (v / 3000)).toDouble().pow(3) * 0.67 + 1
            val deltaP = if (p <= 0.2f) (1 - 5 * p).toDouble().pow(2) * 1.33 + 0.67 else (1 - p).toDouble().pow(8) + 0.5
            max(if (v <= 6000) (200 * deltaP * deltaV).toLong() else 100L, 100L)
        }
        anim = ValueAnimator.ofFloat(progress, if (remove) 1f else 0f).setDuration(duration).apply {
            interpolator = SmartiscanRecents.EASE
            addUpdateListener { apply(c, it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) {
                    anim = null
                    view?.endSmartiscanDismiss(c, remove)
                }
            })
            start()
        }
    }

    override fun dump() = "SmartiscanTaskTouchController card=$card swiping=$swiping progress=$progress"

    override fun onTouchControllerDestroyed() {
        anim?.end()
    }

    companion object {
        private const val TAG = "SmtRecentsTouch"
        /** A11 TaskView: card translation past which a pull toggles the lock (px on a 1080 wide screen). */
        const val PULL_PIN_PX = 150f
        const val PULL_DAMPING = 0.3f
        const val PINNED_DAMPING = 0.2f
        const val VELOCITY_WINDOW_MS = 100L
    }
}
