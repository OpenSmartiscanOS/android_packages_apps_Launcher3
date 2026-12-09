/*
 * A11 RecentsPsp has no overview actions (screenshot, select, split). RecentsActivity still needs the view
 * (it is wired into the state machine), so it stays in the tree but never shows. Its alpha channels toggle
 * the button rows inside (MultiValueAlpha.setUpdateVisibility), so the root itself stays GONE.
 */
package org.smartiscan.recents

import android.content.Context
import android.util.AttributeSet
import com.android.quickstep.TaskOverlayFactory.OverlayUICallbacks
import com.android.quickstep.views.OverviewActionsView

class SmartiscanActionsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : OverviewActionsView<OverlayUICallbacks>(context, attrs) {

    override fun onFinishInflate() {
        super.onFinishInflate()
        visibility = GONE
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(GONE)
    }
}
