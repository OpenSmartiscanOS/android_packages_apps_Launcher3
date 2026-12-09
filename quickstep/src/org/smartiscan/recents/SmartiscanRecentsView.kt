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
import com.android.launcher3.anim.PendingAnimation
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
        onSmartiscanEntry(SmartiscanRecents.entry)
    }

    // ---------------------------------------------------------------- coming in (A11 RecentsPspWindow.show*)

    private var entry = SmartiscanBackdrop.Entry.APP
    private var contentShown = false
    private val entryAnims = ArrayList<android.animation.Animator>()

    private fun cancelEntryAnims() {
        entryAnims.toList().forEach { it.cancel() }
        entryAnims.clear()
        animate().cancel()
    }

    private fun track(a: android.animation.Animator) = a.also { entryAnims += it }

    /**
     * A gesture or key starts. From the desktop the cards are hidden until A11 shows them (desktop swipe past
     * 100 px, or once the key has opened recents); from an app they are there at once. Strip and broom always
     * come in afterwards.
     */
    /**
     * Desktop swipe: Launcher3 starts the panel at full screen scale (the state behind home) and shrinks it with
     * the finger; A11 shows the cards at their size from the start (plus its own 1.1 -> 1). The scale stays 1
     * until recents settles or the gesture goes elsewhere.
     */
    private var holdScale = false

    override fun setScaleX(scaleX: Float) = super.setScaleX(if (holdScale) 1f else scaleX)
    override fun setScaleY(scaleY: Float) = super.setScaleY(if (holdScale) 1f else scaleY)

    fun onSmartiscanEntry(e: SmartiscanBackdrop.Entry) {
        cancelEntryAnims()
        holdScale = e == SmartiscanBackdrop.Entry.SWIPE_HOME
        if (holdScale) { scaleX = 1f; scaleY = 1f }
        entry = e
        contentShown = e == SmartiscanBackdrop.Entry.APP
        alpha = if (contentShown) 1f else 0f
        chrome?.hideForEntry()
    }

    /** Desktop swipe crossed 100 px (A11 updateRecentsBySwipe: showRecentsView / hideRecentsView). */
    fun onHomeSwipeContent(show: Boolean) {
        if (entry != SmartiscanBackdrop.Entry.SWIPE_HOME || show == contentShown) return
        contentShown = show
        cancelEntryAnims()
        animate().alpha(if (show) 1f else 0f).setDuration(300)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
        if (show) {
            playShowFromHomeSwipe()
            chrome?.showForEntry()
        } else {
            chrome?.hideForEntryAnimated()
        }
    }

    /**
     * A11 RecentsView.playShowTaskAnimBySwipeFromHome (ease): the newest card fades in and shrinks from 1.1
     * (300 ms); the next one fades from 0.8 and slides in from 60dp to the left (200 ms after 100 ms).
     */
    private fun playShowFromHomeSwipe() {
        val first = getChildAt(mCurrentPage) as? TaskView
        val second = getChildAt(mCurrentPage + if (mIsRtl) 1 else -1) as? TaskView
        first?.let { tv ->
            track(android.animation.ObjectAnimator.ofPropertyValuesHolder(tv,
                android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1.1f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.1f, 1f)).setDuration(300)
                .apply { interpolator = SmartiscanRecents.EASE; start() })
        }
        second?.let { tv ->
            val from = -SmartiscanRecents.designPx(context, 60f * 2.5f)
            track(android.animation.ObjectAnimator.ofPropertyValuesHolder(tv,
                android.animation.PropertyValuesHolder.ofFloat(View.ALPHA, 0.8f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, from, 0f)).setDuration(200)
                .apply { startDelay = 100; interpolator = SmartiscanRecents.EASE; start() })
        }
    }

    /** Recents settled: the rest of the A11 sequence for the entry. */
    private fun onSmartiscanShown() {
        holdScale = false
        when (entry) {
            SmartiscanBackdrop.Entry.KEY_HOME -> {
                // A11 showByMenu: cards fade in (300 ms), then strip, broom and background
                contentShown = true
                animate().alpha(1f).setDuration(300)
                    .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                    .withEndAction { chrome?.showForEntry() }.start()
            }
            SmartiscanBackdrop.Entry.SWIPE_HOME -> if (!contentShown) {
                // released before 100 px but still in recents
                contentShown = true
                animate().alpha(1f).setDuration(300).start()
                chrome?.showForEntry()
            }
            SmartiscanBackdrop.Entry.APP -> chrome?.showForEntry()
        }
    }

    /** A11 RecentsPsp has no "clear all" page at the end of the cards (the broom does it). */
    override fun setDisallowScrollToClearAll(disallowScrollToClearAll: Boolean) {
        super.setDisallowScrollToClearAll(true)
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (child is TaskView) post { (child as? SmartiscanTaskView)?.refreshPin(); chrome?.onTasksChanged() }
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

    // ---------------------------------------------------------------- dismiss by swipe (A11 RecentsView)

    private var dismissDiffs = IntArray(0)
    private var dismissing: TaskView? = null
    /** Icon strip follow-up of the dismissed card: task id and progress (A11 IconsIndicator). */
    var dismissTaskId = -1
        private set
    var dismissProgress = 0f
        private set

    /**
     * A11 RecentsView.beginTaskDismissAnimation: how far each other card moves when the dragged one goes
     * (page scrolls without it, plus one page when the current or the last page is the one removed).
     */
    fun beginSmartiscanDismiss(tv: TaskView) {
        val count = childCount
        if (count == 0) return
        dismissing = tv
        dismissTaskId = (tv as? SmartiscanTaskView)?.smartiscanTask?.key?.id ?: -1
        dismissProgress = 0f
        translationZ = 0.1f
        val oldScroll = IntArray(count)
        getPageScrolls(oldScroll, false) { v -> v.visibility != GONE }
        val newScroll = IntArray(count)
        getPageScrolls(newScroll, false) { v -> v.visibility != GONE && v !== tv }
        var perPage = 0
        val leftmost = if (mIsRtl) count - 1 else 0
        val rightmost = if (mIsRtl) 0 else count - 1
        if (count > 1) {
            val secondRightmost = if (mIsRtl) 1 else count - 2
            perPage = oldScroll[rightmost] - oldScroll[secondRightmost]
        }
        val dragged = indexOfChild(tv)
        dismissDiffs = IntArray(count)
        for (i in 0 until count) {
            val child = getChildAt(i)
            if (child === tv || child !is TaskView) continue
            // A11: int offset = mIsRtl ? scrollDiffPerPage : 0
            var offset = if (mIsRtl) perPage else 0
            if (mCurrentPage != dragged) {
                if (dragged == mCurrentPage - 1) offset += if (mIsRtl) -perPage else perPage
            } else {
                val last = if (mIsRtl) leftmost else rightmost
                if (mCurrentPage == last) offset += if (mIsRtl) -perPage else perPage
            }
            dismissDiffs[i] = newScroll[i] - oldScroll[i] + offset
        }
    }

    /** Where [tv] goes when the dismissed card is removed (px, 0 if it stays). */
    fun smartiscanDismissDiff(tv: TaskView): Int {
        val i = indexOfChild(tv)
        return if (dismissing != null && i in dismissDiffs.indices) dismissDiffs[i] else 0
    }

    /** Horizontal offset of a card's laid out centre from the screen centre (no translation). */
    fun smartiscanCardRestOffset(tv: TaskView): Float = tv.left + tv.width / 2f - scrollX - width / 2f

    /** A11 updateTaskDismissAnimationAnimation: the others follow by scrollDiff x progress. */
    fun updateSmartiscanDismiss(tv: TaskView, progress: Float) {
        dismissProgress = progress
        chrome?.onCardsMoved()
        for (i in 0 until min(childCount, dismissDiffs.size)) {
            val child = getChildAt(i)
            if (child !== tv && dismissDiffs[i] != 0) child.translationX = dismissDiffs[i] * progress
        }
        updateCurveProperties()
    }

    /**
     * A11 onTaskDismissAnimationAnimationEnd: back to rest, or the task goes. Removal reuses the stock path
     * without its animation (createTaskDismissAnimation, 0 ms): it removes the task, the view and snaps the
     * pages, which leaves the cards where the follow-up put them.
     */
    fun endSmartiscanDismiss(tv: TaskView, remove: Boolean) {
        translationZ = 0f
        dismissing = null
        dismissTaskId = -1
        dismissProgress = 0f
        if (!remove) {
            tv.translationY = 0f
            for (i in 0 until childCount) if (getChildAt(i) !== tv) getChildAt(i).translationX = 0f
            updateCurveProperties()
            return
        }
        val pa = PendingAnimation(1)
        createTaskDismissAnimation(pa, tv, false, true, 1, false, null)
        // as RecentsView.runDismissAnimation; 1 ms: a 0 ms set ends as cancelled (success false, task kept),
        // and end() on a set that never started fires no end listener
        val c = pa.createPlaybackController()
        c.dispatchOnStart()
        c.start()
        post { chrome?.onTasksChanged() }
    }

    // ---------------------------------------------------------------- leaving to the desktop (A11 hideWithAnimation)

    private var hiding: android.animation.Animator? = null
    private var clearing = false

    /**
     * Every way back to the desktop comes here (empty space, back, the last card gone, the broom, a swipe up
     * from the bottom). A11 ActivitySwipeControl.hideWithAnimation plays first, then the stock start of the
     * desktop: at strength 0 the backdrop is the sharp desktop picture, so the real desktop replaces it
     * without a visible change.
     */
    override fun startHome(animated: Boolean, onHomeAnimationComplete: Runnable?) {
        if (!SmartiscanRecents.inUse(context) || !animated || !mContainer.isStarted) {
            super.startHome(animated, onHomeAnimationComplete)
            return
        }
        if (hiding != null) return
        hiding = hideAnimation().apply {
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    hiding = null
                    super@SmartiscanRecentsView.startHome(animated, onHomeAnimationComplete)
                    post { resetSmartiscanExit() }
                }
            })
            start()
        }
    }

    /**
     * A11 hideWithAnimation: the panel fades out (400 ms, accelerate-decelerate); the current card and its
     * neighbours fly off to the left (300 ms, ease; not while the broom clears); strip down and out, broom
     * shrinks (260 ms); background to 0 (300 ms).
     */
    private fun hideAnimation(): android.animation.AnimatorSet {
        val set = android.animation.AnimatorSet()
        val list = ArrayList<android.animation.Animator>()
        list += android.animation.ObjectAnimator.ofFloat(this, View.ALPHA, alpha, 0f).setDuration(400)
            .apply { interpolator = android.view.animation.AccelerateDecelerateInterpolator() }
        if (!clearing) {
            for (i in listOf(mCurrentPage - 1, mCurrentPage, mCurrentPage + 1)) {
                val tv = getChildAt(i) as? TaskView ?: continue
                val loc = IntArray(2)
                tv.getLocationInWindow(loc)
                tv.translationZ = if (i == mCurrentPage) 0.05f else i * 0.01f
                list += android.animation.ObjectAnimator.ofFloat(tv, View.TRANSLATION_X, tv.translationX,
                    tv.translationX - (loc[0] + tv.width)).setDuration(300).apply { interpolator = SmartiscanRecents.EASE }
            }
        }
        chrome?.let { list += it.hideAnimation() }
        SmartiscanBackdrop.get()?.onHidden()
        set.playTogether(list)
        return set
    }

    /** Back at rest for the next time (the window stays created). */
    private fun resetSmartiscanExit() {
        cancelEntryAnims()
        alpha = 1f
        clearing = false
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.translationX = 0f
            c.translationY = 0f
            c.translationZ = 0f
            c.alpha = 1f
        }
        chrome?.resetAfterHide()
    }

    /**
     * The broom (A11 RecentsView.dismissAllTaskWithAnim): only the current card and its neighbours move, by
     * translation Y in px. Unlocked: the current one flies off the top in 400 ms, the neighbours 50 ms later in
     * 350 ms. Locked: a hop of 120 px up (200 ms, PathInterpolator(0, 0, 0.4, 1)) and back down (400 ms after
     * 200 ms, SpringInterpolator(0.5)). Then every unlocked task goes and recents closes, locked ones or not.
     */
    fun clearAll() {
        if (clearing || hiding != null || childCount == 0) return
        clearing = true
        chrome?.onClearAllStarted()
        val list = ArrayList<android.animation.Animator>()
        val hop = SmartiscanRecents.designPx(context, 120f)
        for (i in listOf(mCurrentPage - 1, mCurrentPage, mCurrentPage + 1)) {
            val tv = getChildAt(i) as? SmartiscanTaskView ?: continue
            if (tv.isPinned) {
                list += android.animation.ObjectAnimator.ofFloat(tv, View.TRANSLATION_Y, 0f, -hop).setDuration(200)
                    .apply { interpolator = android.view.animation.PathInterpolator(0f, 0f, 0.4f, 1f) }
                list += android.animation.ObjectAnimator.ofFloat(tv, View.TRANSLATION_Y, -hop, 0f).setDuration(400)
                    .apply { startDelay = 200; interpolator = SPRING }
            } else {
                val loc = IntArray(2)
                tv.getLocationInWindow(loc)
                val current = i == mCurrentPage
                list += android.animation.ObjectAnimator.ofFloat(tv, View.TRANSLATION_Y, 0f, -(loc[1] + tv.height).toFloat())
                    .setDuration(if (current) 400 else 350).apply {
                        startDelay = if (current) 0 else 50
                        interpolator = SmartiscanRecents.EASE
                    }
            }
        }
        android.animation.AnimatorSet().apply {
            playTogether(list)
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) = onClearAllEnd()
            })
            start()
        }
    }

    private fun onClearAllEnd() {
        val remove = ArrayList<Int>()
        for (i in childCount - 1 downTo 0) {
            val tv = getChildAt(i) as? SmartiscanTaskView ?: continue
            tv.translationY = 0f
            tv.alpha = 0f
            if (!tv.isPinned) tv.smartiscanTask?.key?.id?.let { remove += it }
        }
        // A11 also kills background processes except locked and white listed ones (P5.1)
        finishRecentsAnimation(true) {
            val am = com.android.systemui.shared.system.ActivityManagerWrapper.getInstance()
            com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR.execute { remove.forEach { am.removeTask(it) } }
            startHome()
        }
    }

    /**
     * A11 PagedView.requestScrollToTask: the centred card opens; another one is scrolled to (200 ms for a
     * neighbour, 100 ms per page otherwise).
     */
    fun smartiscanOpenFromStrip(tv: TaskView) {
        if (hiding != null || clearing) return
        val target = indexOfChild(tv)
        if (target < 0) return
        if (target == mCurrentPage) {
            tv.launchWithAnimation()
            return
        }
        val d = abs(target - mCurrentPage)
        snapToPage(target, if (d == 1) 200 else d * 100)
    }

    /**
     * A11 launch of a card in our window: the card grows from its place to the full screen (above the 3-button
     * bar), 300 ms TOUCH_RESPONSE, while the neighbours are pushed out (stock createAdjacentPageAnimForTaskLaunch)
     * and strip and broom go (260 ms). [then] runs at the end with the card covering the screen.
     */
    fun playSmartiscanLaunch(tv: TaskView, then: () -> Unit) {
        if (hiding != null) return
        val loc = IntArray(2)
        tv.getLocationInWindow(loc)
        val cardW = tv.width * tv.scaleX
        val cardH = tv.height * tv.scaleY
        val screenW = width.toFloat()
        val screenH = (height - SmartiscanRecents.navBarHeight(context, mContainer.deviceProfile)).toFloat()
        val scale = screenW / cardW
        val dx = screenW / 2f - (loc[0] + cardW / 2f)
        val dy = screenH / 2f - (loc[1] + cardH / 2f)
        tv.translationZ = 1f
        val grow = android.animation.ObjectAnimator.ofPropertyValuesHolder(tv,
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, tv.scaleX, tv.scaleX * scale),
            android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, tv.scaleY, tv.scaleY * scale),
            android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, tv.translationX, tv.translationX + dx),
            android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, tv.translationY, tv.translationY + dy))
        val set = android.animation.AnimatorSet()
        val list = arrayListOf<android.animation.Animator>(grow, createAdjacentPageAnimForTaskLaunch(tv))
        chrome?.hideAnimation()?.let { list += it }
        set.playTogether(list)
        set.duration = SmartiscanRecents.LAUNCH_MS.toLong()
        set.interpolator = com.android.app.animation.Interpolators.TOUCH_RESPONSE
        set.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                hiding = null
                then()
            }
        })
        hiding = set
        set.start()
    }

    /** After a launch (or a failed one): everything back at rest for the next time. */
    fun resetAfterSmartiscanLaunch() {
        for (tv in smartiscanTaskViews()) { tv.scaleX = 1f; tv.scaleY = 1f }
        resetTaskVisuals()
        resetSmartiscanExit()
    }

    /** Opening a task: A11 hideIconsIndicator / hideClearAllButton (260 ms) alongside the launch. */
    fun onLaunchAnimation(out: PendingAnimation) {
        chrome?.hideAnimation()?.forEach { out.add(it) }
        out.addEndListener { post { resetSmartiscanExit() } }
    }

    // ---------------------------------------------------------------- lock (A11 pin), UI only until P5.1

    fun togglePin(tv: SmartiscanTaskView) {
        val task = tv.smartiscanTask ?: return
        val pinned = !SmartiscanPins.isPinned(context, task)
        SmartiscanPins.setPinned(context, task, pinned)
        tv.animatePin(pinned)
        // A11 SmartisanApi.vibrateEffect(VIBRATOR_EFFECT_PIN_APP)
        tv.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
    }

    companion object {
        /** A11 SpringInterpolator(0.5): 2^(-10t) sin((t - 0.125) 2 pi / 0.5) + 1. */
        val SPRING = android.view.animation.Interpolator { t ->
            (Math.pow(2.0, -10.0 * t) * Math.sin((t - 0.125) * 2 * Math.PI / 0.5) + 1).toFloat()
        }
    }

    /**
     * Desktop swipe: Launcher3 adds a hidden stub tile for the desktop and centres it (quick switch from home).
     * A11 has no quick switch on the desktop and shows the newest card in the middle while the finger moves,
     * so the stub is left out, as on the recents key path (which never calls this).
     */
    override fun onGestureAnimationStartOnHome(homeTaskInfo: com.android.wm.shell.shared.GroupedTaskInfo?) {
        if (SmartiscanRecents.inUse(context)) return
        super.onGestureAnimationStartOnHome(homeTaskInfo)
    }

    override fun onStateTransitionStart(toState: RecentsState) {
        if (!toState.isRecentsViewVisible()) holdScale = false
        super.onStateTransitionStart(toState)
        if (!toState.isRecentsViewVisible()) SmartiscanBackdrop.get()?.onHidden()
    }

    override fun onStateTransitionComplete(finalState: RecentsState) {
        super.onStateTransitionComplete(finalState)
        if (finalState == RecentsState.DEFAULT) {
            SmartiscanBackdrop.get()?.onShown()
            onSmartiscanShown()
        }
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
