package org.smartiscan.recents

import android.content.Context
import android.graphics.PointF
import com.android.quickstep.GestureState.GestureEndTarget
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A11 WindowTransformSwipeHandler drag state and hand-up decision for a swipe up from an app
 * (updateDraggingState / determineHandUpState). One per swipe (FallbackSwipeHandler).
 *
 * A11 sizes the window from the finger travel (Utilities.getDraggingRect): its bottom edge goes
 * 1 → 0.5 → 0.285 → 0.228 of the screen height at travel 0, 0.5, 0.75, 1 × height. Bottom edge above
 * minBottom (0.35 H in the middle column) = TOP, above H − 300 px = CENTER, else BOTTOM. Going from TOP back to
 * CENTER needs the edge 120 px below minBottom. On release: TOP, or an upward fling over 1000 px/s that is more
 * vertical than |vX|/2 → home; CENTER → recents; BOTTOM → back to the app.
 *
 * Our window follows the A16 geometry, so the state comes from the finger travel through the A11 table.
 * TODO(verify): A11 uses the window's centre x in minBottom; the horizontal travel is not passed to the handler
 * here, so the middle column (0.35) is used. Horizontal flings keep the A16 quick switch.
 */
class SmartiscanSwipeEnd(context: Context) {
    private val app = context.applicationContext
    private var state = State.BOTTOM

    private enum class State { BOTTOM, CENTER, TOP }

    /** [travel] = upward finger travel in px (SwipeUpAnimationLogic.updateDisplacement). */
    fun onDisplacement(travel: Float) {
        val m = app.resources.displayMetrics
        val h = max(m.widthPixels, m.heightPixels).toFloat()
        val bottom = windowBottom(travel / h) * h
        val minBottom = MIN_BOTTOM_MIDDLE * h
        state = when {
            bottom < minBottom -> State.TOP
            state == State.TOP && bottom <= minBottom + SmartiscanRecents.designPx(app, TOP_EXIT_PX) -> State.TOP
            bottom < h - SmartiscanRecents.designPx(app, CENTER_PX) -> State.CENTER
            else -> State.BOTTOM
        }
    }

    /**
     * The A11 end target, or null for the stock decision (switch off, or a horizontal fling: quick switch).
     * [velocity] in px/ms, y down positive (AbsSwipeUpHandler).
     */
    fun endTarget(velocity: PointF, homeTarget: GestureEndTarget): GestureEndTarget? {
        if (!SmartiscanRecents.inUse(app)) return null
        val vx = velocity.x * 1000f
        val vy = -velocity.y * 1000f // A11: up is positive
        if (abs(vx) > abs(vy)) return null
        val fling = vy > SmartiscanRecents.designPx(app, HOME_FLING_PX_S) && abs(2 * vy) > abs(vx)
        return when {
            state == State.TOP || fling -> homeTarget
            state == State.CENTER -> GestureEndTarget.RECENTS
            else -> GestureEndTarget.LAST_TASK
        }
    }

    companion object {
        private val MOVING_Y = floatArrayOf(0f, 0.5f, 0.75f, 1f)
        private val WIN_BOTTOM = floatArrayOf(1f, 0.5f, 0.285f, 0.228f)
        /** DRAGGING_MIN_BOTTOM[5], the middle of {0.62,0.5,0.42,0.38,0.36,0.35,0.36,0.38,0.42,0.5,0.62}. */
        private const val MIN_BOTTOM_MIDDLE = 0.35f
        private const val CENTER_PX = 300f
        private const val TOP_EXIT_PX = 120f
        private const val HOME_FLING_PX_S = 1000f

        private fun windowBottom(movingY: Float): Float {
            val y = movingY.coerceIn(0f, 1f)
            for (i in 1 until MOVING_Y.size) {
                if (y <= MOVING_Y[i]) {
                    val t = (y - MOVING_Y[i - 1]) / (MOVING_Y[i] - MOVING_Y[i - 1])
                    return WIN_BOTTOM[i - 1] + (WIN_BOTTOM[i] - WIN_BOTTOM[i - 1]) * min(1f, t)
                }
            }
            return WIN_BOTTOM.last()
        }
    }
}
