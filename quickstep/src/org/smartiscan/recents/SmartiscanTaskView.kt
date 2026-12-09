/*
 * A card of the Smartisan recents (A11 RecentsPsp TaskView, layout task.xml): only the thumbnail. A11 has no
 * icon, title or close button on the card (its IconView is always GONE), so the stock icon chip is kept out
 * of sight and out of touch; the app icons are in the strip under the cards instead.
 */
package org.smartiscan.recents

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.android.launcher3.R
import com.android.quickstep.views.TaskView
import com.android.quickstep.views.TaskViewIcon

class SmartiscanTaskView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    defStyleRes: Int = 0,
) : TaskView(context, attrs, defStyleAttr, defStyleRes) {

    override fun onFinishInflate() {
        super.onFinishInflate()
        hideIcons()
    }

    override fun onFullscreenProgressChanged(fullscreenProgress: Float) {
        super.onFullscreenProgressChanged(fullscreenProgress)
        hideIcons()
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
}
