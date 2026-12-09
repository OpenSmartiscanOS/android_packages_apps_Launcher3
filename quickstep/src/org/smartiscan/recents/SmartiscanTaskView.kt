/*
 * A card of the Smartisan recents (A11 RecentsPsp TaskView, layout task.xml): only the thumbnail. A11 has no
 * icon, title or close button on the card (its IconView is always GONE), so the stock icon chip is kept out
 * of sight and out of touch; the app icons are in the strip under the cards instead.
 */
package org.smartiscan.recents

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.android.systemui.shared.recents.model.Task
import com.android.launcher3.R
import com.android.quickstep.views.TaskView
import com.android.quickstep.views.TaskViewIcon

class SmartiscanTaskView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : TaskView(context, attrs, defStyleAttr, defStyleRes) {

    /** A11 btn_pin_task: 60dp at the bottom centre of the card, shown on a locked task. */
    val pin = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        visibility = GONE
        isClickable = true
        setOnClickListener { (parent as? SmartiscanTaskView)?.let { tv -> (tv.parent as? SmartiscanRecentsView)?.togglePin(tv) } }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        hideIcons()
        addView(pin, LayoutParams(0, 0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        pin.setImageDrawable(org.smartiscan.sdk.theme.ThemeManager.from(context).getDrawable("system.recents.pin"))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val m = resources.displayMetrics
        val size = (PIN_DP * 2.5f * minOf(m.widthPixels, m.heightPixels) / 1080f).toInt()
        val lp = pin.layoutParams
        if (lp.width != size) { lp.width = size; lp.height = size; pin.layoutParams = lp }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onTaskListVisibilityChanged(visible: Boolean, changes: Int) {
        super.onTaskListVisibilityChanged(visible, changes)
        refreshPin()
    }

    /** The task of this card. */
    val smartiscanTask: Task? get() = if (taskContainers.isEmpty()) null else taskContainers.first().task

    val isPinned: Boolean get() = SmartiscanPins.isPinned(context, smartiscanTask)

    /** A11 TaskView.bind: pin visible as the flag says, at rest. */
    fun refreshPin() {
        pin.animate().cancel()
        pin.alpha = 1f
        pin.scaleX = 1f
        pin.scaleY = 1f
        pin.translationY = 0f
        pin.visibility = if (isPinned) VISIBLE else GONE
    }

    /**
     * A11 TaskView.switchPinStatusAnim (180 ms, PathInterpolator(0.25, 0.1, 0.25, 1), 30dp): pinning drops the
     * pin in from 30dp above and fades it in; unpinning lifts it 30dp at 1.32x and fades it out.
     */
    fun animatePin(pinned: Boolean) {
        val m = resources.displayMetrics
        val move = 30f * 2.5f * minOf(m.widthPixels, m.heightPixels) / 1080f
        pin.animate().cancel()
        pin.visibility = VISIBLE
        val scale = if (pinned) 1f else 1.32f
        pin.scaleX = scale
        pin.scaleY = scale
        pin.translationY = if (pinned) -move else 0f
        pin.alpha = if (pinned) 0f else 1f
        pin.animate().translationY(if (pinned) 0f else -move).alpha(if (pinned) 1f else 0f)
            .setDuration(PIN_MS).setInterpolator(SmartiscanRecents.EASE).start()
    }

    override fun onFullscreenProgressChanged(fullscreenProgress: Float) {
        super.onFullscreenProgressChanged(fullscreenProgress)
        hideIcons()
    }

    /**
     * Opening a card that is not the running app (A11 composeRecentsLaunchAnimator, 300 ms TOUCH_RESPONSE). A16
     * either merges the start into the running recents transition or opens it on its own transition; in both the
     * new window stays under the recents window (opaque here: the blurred desktop) and shows only at the end. So
     * the A11 motion plays in our window: the card (its screenshot) grows to the full screen, the neighbours are
     * pushed out, strip and broom go; then the task starts without a window animation over the full screen
     * screenshot. The running app's card keeps the stock live tile launch, which grows the real window.
     */
    override fun launchAsStaticTile(): com.android.launcher3.util.RunnableList? {
        val rv = recentsView as? SmartiscanRecentsView
        if (rv == null || !SmartiscanRecents.inUse(context) || isRunningTask) return super.launchAsStaticTile()
        val done = com.android.launcher3.util.RunnableList()
        val start = Runnable {
            rv.playSmartiscanLaunch(this) {
                launchWithoutAnimation(false) { ok ->
                    done.executeAllAndDestroy()
                    // the cards go back to rest once recents is out of sight (or at once if it failed)
                    rv.postDelayed({ rv.resetAfterSmartiscanLaunch() }, if (ok) RESET_AFTER_LAUNCH_MS else 0L)
                }
            }
        }
        if (rv.runningTaskViewId != -1 && rv.recentsAnimationController != null) {
            // the live tile becomes its screenshot and the recents animation ends with recents on top
            rv.switchToScreenshot { rv.finishRecentsAnimation(true) { start.run() } }
        } else {
            start.run()
        }
        return done
    }

    /** No icon menu: touches on the card are the card's (tap, swipe up, pull down). */
    override fun offerTouchToChildren(event: MotionEvent): Boolean = false

    /**
     * By id: the task containers (and so getTaskIcons) exist only after bind. The icon chip turns itself
     * visible whenever one of its alpha channels changes (MultiValueAlpha.setUpdateVisibility), e.g. with
     * setColorTint; the flex split channel is written only by split pairs (GroupedTaskView), so 0 there keeps
     * the chip hidden on a single card.
     */
    private fun hideIcons() {
        (findViewById<View>(R.id.icon) as? TaskViewIcon)?.setFlexSplitAlpha(0f)
    }

    companion object {
        const val PIN_DP = 60f
        const val PIN_MS = 180L
        const val RESET_AFTER_LAUNCH_MS = 500L
    }
}
