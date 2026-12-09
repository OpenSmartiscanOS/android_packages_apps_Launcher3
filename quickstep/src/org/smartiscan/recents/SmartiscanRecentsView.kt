/*
 * The Smartisan recents panel (A11 RecentsPsp RecentsView): the stock FallbackRecentsView machinery (task
 * loading, scrolling, live tile, gesture animations) with the A11 card geometry and look.
 */
package org.smartiscan.recents

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import com.android.launcher3.R
import com.android.quickstep.RecentsActivity
import com.android.quickstep.fallback.FallbackRecentsView
import com.android.quickstep.fallback.RecentsState
import com.android.quickstep.views.TaskView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

class SmartiscanRecentsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FallbackRecentsView<RecentsActivity>(context, attrs, defStyleAttr) {

    private var chrome: SmartiscanRecentsChrome? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        chrome = (parent as? android.view.ViewGroup)?.findViewById<SmartiscanRecentsChrome>(R.id.smartiscan_recents_chrome)
            ?.also { it.attach(this); it.onTasksChanged() }
    }

    /** A11 RecentsPsp has no "clear all" page at the end of the cards (the broom does it). */
    override fun setDisallowScrollToClearAll(disallowScrollToClearAll: Boolean) {
        super.setDisallowScrollToClearAll(true)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (child is TaskView) post { chrome?.onTasksChanged() }
    }

    override fun onViewRemoved(child: View) {
        super.onViewRemoved(child)
        if (child is TaskView) post { chrome?.onTasksChanged() }
    }

    /** The cards, in child order. */
    fun smartiscanTaskViews(): Sequence<TaskView> =
        (0 until childCount).asSequence().mapNotNull { getChildAt(it) as? TaskView }

    /** Distance between neighbouring card centres (card width + page spacing). */
    fun smartiscanPageDistance(): Float =
        smartiscanTaskViews().firstOrNull()?.let { it.width + pageSpacing.toFloat() } ?: 0f

    /** Horizontal offset of a card's centre from the screen centre, on screen. */
    fun smartiscanCardOffset(tv: TaskView): Float =
        tv.left + tv.translationX + tv.width / 2f - scrollX - width / 2f

    override fun onStateTransitionStart(toState: RecentsState) {
        super.onStateTransitionStart(toState)
        if (!toState.isRecentsViewVisible()) SmartiscanBackdrop.get()?.onHidden()
    }

    override fun onStateTransitionComplete(finalState: RecentsState) {
        super.onStateTransitionComplete(finalState)
        if (finalState == RecentsState.DEFAULT) SmartiscanBackdrop.get()?.onShown()
    }

    override fun setInsets(insets: Rect) {
        super.setInsets(insets)
        // A11 recents_page_spacing instead of the OverviewProfile spacing
        setPageSpacing(SmartiscanRecents.pageSpacing(mContainer.deviceProfile))
    }

    /**
     * A11 RecentsView.updateCurveProperties / TaskView.updateCurveProperties: each card darkens by up to 40%
     * with its distance from the centre, curve = -cos(pi x) / 2 + 0.5 where x = distance / (half screen +
     * half card + page spacing). No scale (A11 never calls TaskView.setCurveScale; measured: neighbours keep
     * the full card size), no alpha change, no rotation.
     */
    override fun updateCurveProperties() {
        super.updateCurveProperties()
        if (width == 0) return
        val center = width / 2f
        for (i in 0 until childCount) {
            val tv = getChildAt(i) as? TaskView ?: continue
            if (tv.width == 0) continue
            val cardCenter = tv.left + tv.translationX + tv.width / 2f - scrollX
            val reach = center + tv.width / 2f + pageSpacing
            val x = min(1f, abs(cardCenter - center) / reach)
            val curve = (-cos(PI * x) / 2 + 0.5).toFloat()
            tv.setColorTint(curve * SmartiscanRecents.MAX_PAGE_SCRIM_ALPHA, Color.BLACK)
        }
        chrome?.onCardsMoved()
    }
}
