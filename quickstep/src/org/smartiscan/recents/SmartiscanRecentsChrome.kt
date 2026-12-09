/*
 * What A11 RecentsPsp draws around the cards (layout recents_layout.xml): the broom (clear_all_button), the
 * app icon strip at the bottom (IconsIndicator) and the empty state (blank_view). Positions are A11 values in
 * design pixels plus the 3-button navigation bar, laid out here rather than through the drag layer insets.
 */
package org.smartiscan.recents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.launcher3.DeviceProfile
import com.android.launcher3.Insettable
import com.android.launcher3.R
import com.android.quickstep.RecentsModel
import com.android.quickstep.views.RecentsViewContainer
import com.android.quickstep.views.TaskView
import com.android.systemui.shared.recents.model.Task
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import org.smartiscan.sdk.theme.ThemeManager

class SmartiscanRecentsChrome @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs), Insettable {

    private val container: RecentsViewContainer = RecentsViewContainer.containerFromContext(context)
    private val dp: DeviceProfile get() = container.deviceProfile
    private var panel: SmartiscanRecentsView? = null

    val broom = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    val strip = IconStrip(context)
    private val empty = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        visibility = GONE
    }
    private val emptyImage = ImageView(context)
    private val emptyTitle = TextView(context)
    private val emptyDesc = TextView(context)

    init {
        addView(strip)
        addView(broom)
        broom.setOnClickListener { panel?.clearAll() }
        empty.addView(emptyImage)
        empty.addView(emptyTitle)
        empty.addView(emptyDesc)
        addView(empty)
        emptyTitle.setText(R.string.smartiscan_recents_no_task)
        emptyDesc.setText(R.string.smartiscan_recents_no_task_desc)
        for (t in listOf(emptyTitle, emptyDesc)) {
            t.setTextColor(EMPTY_TEXT_COLOR)
            t.gravity = Gravity.CENTER_HORIZONTAL
        }
        emptyTitle.typeface = Typeface.DEFAULT_BOLD
    }

    /** No insets: everything is placed from the screen edges in [onLayout]. */
    override fun setInsets(insets: android.graphics.Rect) {}

    fun attach(panel: SmartiscanRecentsView) {
        this.panel = panel
        strip.panel = panel
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // theme keys (THEME-SPEC system.recents.*); read once per window, the activity is recreated on a theme switch
        val tm = ThemeManager.from(context)
        broom.setImageDrawable(tm.getDrawable("system.recents.clear_all"))
        emptyImage.setImageDrawable(tm.getDrawable("system.recents.empty"))
    }

    private fun px(design: Float) = SmartiscanRecents.px(dp, design)
    private fun a11dp(v: Float) = SmartiscanRecents.a11dp(dp, v)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val broomSize = a11dp(BROOM_DP).roundToInt()
        broom.measure(exactly(broomSize), exactly(broomSize))
        strip.measure(exactly(w), exactly(a11dp(STRIP_DP).roundToInt()))
        val img = a11dp(EMPTY_IMAGE_DP).roundToInt()
        emptyImage.layoutParams = LinearLayout.LayoutParams(img, img)
        emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, a11dp(18f) * resources.configuration.fontScale)
        emptyDesc.setTextSize(TypedValue.COMPLEX_UNIT_PX, a11dp(14f) * resources.configuration.fontScale)
        emptyTitle.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a11dp(15f).roundToInt() }
        emptyDesc.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = a11dp(3f).roundToInt() }
        empty.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val nav = SmartiscanRecents.navBarHeight(context, dp)
        // strip: bottom, above the 3-button bar (A11 bottomMargin = navBarH)
        strip.layout(0, h - nav - strip.measuredHeight, w, h - nav)
        // broom: 128dp from the bottom (values-sw432dp clear_all_button_bottom) + navBarH
        val bb = h - nav - a11dp(BROOM_BOTTOM_DP).roundToInt()
        broom.layout((w - broom.measuredWidth) / 2, bb - broom.measuredHeight, (w + broom.measuredWidth) / 2, bb)
        // empty state: centred in the area above the 3-button bar
        val et = (h - nav - empty.measuredHeight) / 2
        empty.layout((w - empty.measuredWidth) / 2, et, (w + empty.measuredWidth) / 2, et + empty.measuredHeight)
    }

    /** The task list changed: no tasks = empty state, no strip, no broom (A11 RecentsView.updateEmptyMessage). */
    fun onTasksChanged() {
        val count = panel?.smartiscanTaskViews()?.count() ?: 0
        empty.visibility = if (count == 0 && !clearing) VISIBLE else GONE
        strip.visibility = if (count == 0) INVISIBLE else VISIBLE
        broom.visibility = if (count == 0) INVISIBLE else VISIBLE
        strip.onTasksChanged()
    }

    fun onCardsMoved() = strip.invalidate()

    /** Before an entry: strip below its place, broom at scale 0 (A11 hideAllTask). */
    fun hideForEntry() {
        strip.animate().cancel(); broom.animate().cancel()
        strip.translationY = a11dp(STRIP_DP); strip.alpha = 1f
        broom.scaleX = 0f; broom.scaleY = 0f; broom.alpha = 1f
    }

    /** A11 showIconsIndicator (up from 72dp, 300 ms) and showClearAllButton (scale 0 -> 1, 260 ms). */
    fun showForEntry() {
        strip.animate().translationY(0f).alpha(1f).setDuration(300)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
        broom.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
    }

    /** Desktop swipe back under 100 px: A11 hideIconsIndicator / hideClearAllButton (260 ms). */
    fun hideForEntryAnimated() {
        strip.animate().translationY(a11dp(STRIP_DP)).setDuration(260).start()
        broom.animate().scaleX(0f).scaleY(0f).setDuration(260).setInterpolator(SmartiscanRecents.EASE).start()
    }

    /** A11 hideWithAnimation: strip 72dp down and out, broom shrinks (260 ms); empty state at once. */
    fun hideAnimation(): List<android.animation.Animator> {
        empty.alpha = 0f
        val down = a11dp(STRIP_DP)
        return listOf(
            android.animation.ObjectAnimator.ofPropertyValuesHolder(strip,
                android.animation.PropertyValuesHolder.ofFloat(TRANSLATION_Y, strip.translationY, down),
                android.animation.PropertyValuesHolder.ofFloat(ALPHA, strip.alpha, 0f)).setDuration(260),
            android.animation.ObjectAnimator.ofPropertyValuesHolder(broom,
                android.animation.PropertyValuesHolder.ofFloat(SCALE_X, broom.scaleX, 0f),
                android.animation.PropertyValuesHolder.ofFloat(SCALE_Y, broom.scaleY, 0f),
                android.animation.PropertyValuesHolder.ofFloat(ALPHA, broom.alpha, 0f)).setDuration(260)
                .apply { interpolator = SmartiscanRecents.EASE },
        )
    }

    fun resetAfterHide() {
        for (v in listOf(strip, broom, empty)) {
            v.translationY = 0f; v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f
        }
        clearing = false
        onTasksChanged()
    }

    /** The broom started: no empty state while the cards go (A11 setBlankViewVisible(false)). */
    fun onClearAllStarted() {
        clearing = true
        empty.visibility = GONE
    }

    private var clearing = false

    /**
     * A11 IconsIndicator: the app icons in card order (newest on the right), the icon of the centred card in
     * the middle of the screen; icons move with the cards at iconDistance / pageDistance of their speed and
     * shrink by 15% / fade by 60% one page away (same cosine curve as the cards). TODO(verify): A11 computes
     * the distance with an integer division (scrollX / iconDistance), so its highlight may jump per icon
     * while scrolling; compare frames in the gesture stage. Height 72dp, 16dp padding,
     * icons 40dp, 10.4dp apart, background #0cffffff.
     */
    inner class IconStrip(context: Context) : View(context) {
        var panel: SmartiscanRecentsView? = null
        private val icons = HashMap<Int, Drawable>()
        private val loading = HashSet<Int>()

        init {
            setBackgroundColor(STRIP_BACKGROUND)
        }

        private var downX = 0f
        private var downIcon: TaskView? = null
        private var dragging = false
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

        /** Centre x of a card's icon in the strip (same placement as [onDraw], at rest). */
        private fun iconX(p: SmartiscanRecentsView, tv: TaskView): Float {
            val size = height - 2 * a11dp(STRIP_PADDING_DP)
            val pageDistance = p.smartiscanPageDistance().takeIf { it > 0 } ?: return Float.NaN
            return width / 2f + p.smartiscanCardRestOffset(tv) * (size + a11dp(ICON_SPACING_DP)) / pageDistance
        }

        private fun iconAt(x: Float): TaskView? {
            val p = panel ?: return null
            val half = (height - 2 * a11dp(STRIP_PADDING_DP)) / 2f
            return p.smartiscanTaskViews().firstOrNull { abs(iconX(p, it) - x) <= half }
        }

        /**
         * A11 IconsIndicator: a tap on an icon (down and up on the same one) scrolls to its card, or opens it when
         * it is the centred one; a drag moves the cards at 3x the finger (events go to the carousel scaled).
         */
        override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
            val p = panel ?: return false
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downIcon = iconAt(ev.x)
                    dragging = false
                    forward(p, ev)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(ev.x - downX) > slop) dragging = true
                    forward(p, ev)
                }
                android.view.MotionEvent.ACTION_UP -> {
                    forward(p, ev)
                    val tv = downIcon
                    if (!dragging && tv != null && iconAt(ev.x) === tv) p.smartiscanOpenFromStrip(tv)
                    downIcon = null
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    forward(p, ev)
                    downIcon = null
                }
            }
            return true
        }

        /** A11 PagedView.dispatchTouchEvent(ev, 3.0): x relative to the down point times 3, in panel coordinates. */
        private fun forward(p: SmartiscanRecentsView, ev: android.view.MotionEvent) {
            if (ev.actionMasked != android.view.MotionEvent.ACTION_DOWN && !dragging &&
                ev.actionMasked != android.view.MotionEvent.ACTION_UP && ev.actionMasked != android.view.MotionEvent.ACTION_CANCEL) return
            val e = android.view.MotionEvent.obtain(ev)
            val x = downX + (ev.x - downX) * TOUCH_SCALE
            e.setLocation(x + left - p.left, ev.y + top - p.top)
            if (!dragging && ev.actionMasked == android.view.MotionEvent.ACTION_UP) e.action = android.view.MotionEvent.ACTION_CANCEL
            p.onTouchEvent(e)
            e.recycle()
        }

        fun onTasksChanged() {
            val live = HashSet<Int>()
            panel?.smartiscanTaskViews()?.forEach { tv -> task(tv)?.let { live += it.key.id; load(it) } }
            icons.keys.retainAll(live)
            invalidate()
        }

        private fun task(tv: TaskView): Task? = tv.taskContainers.firstOrNull()?.task

        /**
         * A11 IconLoader asks the package manager, which in SmartisanOS gives the theme's icon (the one on the
         * desktop), without the desktop shadow. Here: the theme icon from the SDK (icons/<package>, the same
         * source as our desktop, SmartiscanLauncher IconFactory.rawIcon), off the main thread; apps without a
         * theme icon keep the Launcher3 task icon. TODO(verify): A11 marks icons of other users (dual apps)
         * with its doppelganger badge; not done.
         */
        private fun load(task: Task) {
            val id = task.key.id
            if (id in icons || id in loading) return
            val pkg = task.key.packageName
            loading += id
            val app = context.applicationContext
            com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR.execute {
                val themed = try {
                    pkg?.let { ThemeManager.from(app).getAppIcon(it) }?.mutate()
                } catch (e: Exception) {
                    null
                }
                post {
                    if (themed != null) {
                        loading -= id
                        icons[id] = themed
                        invalidate()
                    } else {
                        loadTaskIcon(task)
                    }
                }
            }
        }

        private fun loadTaskIcon(task: Task) {
            val id = task.key.id
            task.icon?.let { loading -= id; icons[id] = it; invalidate(); return }
            RecentsModel.INSTANCE.get(context).iconCache.getIconInBackground(task) { icon, _, _ ->
                loading -= id
                icons[id] = icon
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val p = panel ?: return
            val size = (height - 2 * a11dp(STRIP_PADDING_DP)).roundToInt()
            if (size <= 0) return
            val iconDistance = size + a11dp(ICON_SPACING_DP)
            val pageDistance = p.smartiscanPageDistance().takeIf { it > 0 } ?: return
            val center = width / 2f
            val top = ((height - size) / 2f).roundToInt()
            // A11 IconsIndicator.updateTaskDismissAnimationAnimation: the dismissed icon shrinks and fades by
            // (1 - progress); past half way the others slide one icon over at twice the speed
            val dp = p.dismissProgress
            val slide = ((dp - 0.5f) * 2f).coerceIn(0f, 1f) * iconDistance
            for (tv in p.smartiscanTaskViews()) {
                val task = task(tv) ?: continue
                // not task.icon while loading: the app's own icon would flash before the theme's
                val icon = icons[task.key.id] ?: continue
                val offset = p.smartiscanCardRestOffset(tv)
                val d = min(1f, abs(offset) / pageDistance)
                val c = (-cos(PI * d) / 2 + 0.5).toFloat()
                val dismissed = task.key.id == p.dismissTaskId
                var scale = 1f - ICON_SCALE_DOWN * c
                if (dismissed) scale *= 1f - dp
                val diff = p.smartiscanDismissDiff(tv)
                val x = center + offset * iconDistance / pageDistance + (if (diff != 0) Math.signum(diff.toFloat()) * slide else 0f)
                if (x + size < 0 || x - size > width) continue
                val half = size * scale / 2f
                icon.setBounds((x - half).roundToInt(), (top + size / 2f - half).roundToInt(),
                    (x + half).roundToInt(), (top + size / 2f + half).roundToInt())
                icon.alpha = ((1f - ICON_FADE * c) * (if (dismissed) 1f - dp else 1f) * 255).roundToInt()
                // A11 IconView.onDraw draws the icon twice (alpha per draw, hasOverlappingRendering false):
                // a neighbour at alpha 0.4 shows about 64% opaque. Kept for the same look.
                icon.draw(canvas)
                icon.draw(canvas)
                icon.alpha = 255
            }
        }
    }

    private fun exactly(v: Int) = MeasureSpec.makeMeasureSpec(v, MeasureSpec.EXACTLY)

    companion object {
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val BROOM_DP = 57.6f
        const val BROOM_BOTTOM_DP = 128f
        const val STRIP_DP = 72f
        const val STRIP_PADDING_DP = 16f
        const val ICON_SPACING_DP = 10.4f
        const val ICON_SCALE_DOWN = 0.15f
        const val ICON_FADE = 0.6f
        const val EMPTY_IMAGE_DP = 120f
        const val TOUCH_SCALE = 3f
        const val STRIP_BACKGROUND = 0x0cffffff
        const val EMPTY_TEXT_COLOR = 0x9affffff.toInt()
    }
}
