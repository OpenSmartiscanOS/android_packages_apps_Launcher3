/*
 * The Smartisan recents panel (A11 RecentsPsp RecentsView): the stock FallbackRecentsView machinery (task
 * loading, scrolling, live tile, gesture animations) with the A11 card geometry and look.
 */
package org.smartiscan.recents

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import com.android.quickstep.RecentsActivity
import com.android.quickstep.fallback.FallbackRecentsView

class SmartiscanRecentsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FallbackRecentsView<RecentsActivity>(context, attrs, defStyleAttr) {

    override fun setInsets(insets: Rect) {
        super.setInsets(insets)
        // A11 recents_page_spacing instead of the OverviewProfile spacing
        setPageSpacing(SmartiscanRecents.pageSpacing(mContainer.deviceProfile))
    }
}
