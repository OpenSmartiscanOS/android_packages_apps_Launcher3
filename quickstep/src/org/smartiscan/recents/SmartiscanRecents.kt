/*
 * Smartiscan recents (P1.2): the A11 RecentsPsp look on top of the Launcher3 QuickStep fallback recents
 * (RecentsActivity). Everything Smartiscan lives in this package; upstream classes only call the few entry
 * points here, each guarded by [isEnabled] so that the switch off gives the unchanged Launcher3 recents.
 */
package org.smartiscan.recents

import android.content.Context
import android.database.ContentObserver
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.android.launcher3.DeviceProfile
import com.android.launcher3.R
import com.android.launcher3.util.DisplayController
import com.android.launcher3.util.NavigationMode
import com.android.quickstep.OverviewComponentObserver
import com.android.quickstep.RecentsActivity
import kotlin.math.min
import kotlin.math.roundToInt

object SmartiscanRecents {
    /** Settings.Secure switch: 1 (default) = Smartisan recents, 0 = stock Launcher3 recents. */
    const val SETTING = "smartiscan_recents"

    @Volatile private var cached: Boolean? = null
    private var observing = false

    /**
     * Whether the Smartisan recents is on. Read once and then kept up to date by an observer, so it is cheap
     * on the gesture path. When it changes, a created RecentsActivity is finished, so that its layout (chosen
     * in onCreate) and the card geometry ([calculateTaskSize]) never disagree.
     */
    @JvmStatic
    fun isEnabled(context: Context): Boolean {
        cached?.let { return it }
        val app = context.applicationContext
        observe(app)
        return read(app).also { cached = it }
    }

    private fun read(context: Context): Boolean =
        Settings.Secure.getInt(context.contentResolver, SETTING, 1) == 1

    @Synchronized
    private fun observe(app: Context) {
        if (observing) return
        observing = true
        val main = Handler(Looper.getMainLooper())
        app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(SETTING), false,
            object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) {
                    val now = read(app)
                    if (now == cached) return
                    cached = now
                    RecentsActivity.ACTIVITY_TRACKER.getCreatedContext<RecentsActivity>()?.finishAndRemoveTask()
                }
            })
    }

    /** The root layout of RecentsActivity. */
    @JvmStatic
    fun rootLayout(context: Context, stock: Int): Int =
        if (isEnabled(context)) R.layout.smartiscan_recents_activity else stock

    /**
     * Smartisan design pixels (A11 draws for a 1080 px wide screen) to device pixels: design x short side / 1080
     * (AGENTS 3). A11 RecentsPsp uses values-sw432dp (R2 and the 1080x2280 reference, 2.5 px per dp), so an A11
     * value of N dp is N x 2.5 design pixels.
     */
    @JvmStatic
    fun px(dp: DeviceProfile, design: Float): Float {
        val p = dp.deviceProperties
        return design * min(p.widthPx, p.heightPx) / 1080f
    }

    /** A11 dp (values-sw432dp) to device pixels. */
    @JvmStatic
    fun a11dp(dp: DeviceProfile, a11dp: Float): Float = px(dp, a11dp * 2.5f)

    /**
     * The card rect (A11 RecentsPsp values-sw432dp: card width = screen width - 2 x 84dp, 124dp from the top;
     * height = width x (screen height - navigation bar) / screen width, A11 ActivitySwipeControl.init: the
     * navigation bar counts only with the 3-button bar, the thumbnail leaves it out). Called from BaseContainerInterface.calculateTaskSize for the fallback
     * recents only; the same rect is the end of the app-to-card animation, the resting layout and the start
     * of the card-to-app launch. Returns false (stock geometry) when off, on tablets and in landscape.
     */
    @JvmStatic
    fun calculateTaskSize(context: Context, dp: DeviceProfile, outRect: Rect): Boolean {
        if (!isEnabled(context)) return false
        val p = dp.deviceProperties
        if (p.isTablet || p.widthPx > p.heightPx) return false
        val left = a11dp(dp, CARD_SIDE_DP).roundToInt()
        val top = a11dp(dp, CARD_TOP_DP).roundToInt()
        val width = p.widthPx - 2 * left
        val height = (width.toLong() * (p.heightPx - navBarHeight(context, dp)) / p.widthPx).toInt()
        outRect.set(left, top, left + width, top + height)
        return true
    }

    /** Height of the 3-button navigation bar, 0 in gesture navigation (A11 adds it under the strip and broom). */
    @JvmStatic
    fun navBarHeight(context: Context, dp: DeviceProfile): Int =
        if (DisplayController.getNavigationMode(context) == NavigationMode.THREE_BUTTONS) dp.insets.bottom else 0

    /** The card layout of the task view pool: the Smartisan card in the Smartisan panel only. */
    @JvmStatic
    fun taskLayout(recentsView: Any, stock: Int): Int =
        if (recentsView is SmartiscanRecentsView) R.layout.smartiscan_task else stock

    /**
     * Card corner radius (A11 task_corner_radius, values-sw432dp 26.4dp), or -1 for the stock one. Only when
     * our recents is in use: on and the home app is not Launcher3 itself.
     */
    @JvmStatic
    fun taskCornerRadius(context: Context): Float {
        if (!inUse(context)) return -1f
        val m = context.resources.displayMetrics
        return CARD_CORNER_DP * 2.5f * min(m.widthPixels, m.heightPixels) / 1080f
    }

    /** Where the current/last recents was opened from (A11 background strength, SmartiscanBackdrop). */
    @Volatile var entry = SmartiscanBackdrop.Entry.APP
        private set

    @Volatile private var iconRect: android.graphics.RectF? = null

    /**
     * Where the app's icon is on our desktop, asked when a swipe starts in that app (background thread); the home
     * animation flies into it (SmartiscanLauncher HomeSnapshotProvider "icon_rect").
     */
    @JvmStatic
    fun homeIconRect(context: Context): android.graphics.RectF? = if (inUse(context)) iconRect else null

    private fun fetchIconRect(context: Context, pkg: String) {
        val app = context.applicationContext
        com.android.launcher3.util.Executors.THREAD_POOL_EXECUTOR.execute {
            iconRect = try {
                app.contentResolver.call(SmartiscanBackdrop.SNAPSHOT_AUTHORITY_URI, "icon_rect", pkg, null)
                    ?.let { b -> @Suppress("DEPRECATION") b.getParcelable<android.graphics.RectF>("rect") }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** A swipe or recents key starts (FallbackSwipeHandler constructor). */
    @JvmStatic
    fun onGestureStart(context: Context, overHome: Boolean, atomic: Boolean, runningPackage: String?) {
        if (!isEnabled(context)) return
        iconRect = null
        if (!overHome && !atomic && runningPackage != null && inUse(context)) fetchIconRect(context, runningPackage)
        entry = when {
            !overHome -> SmartiscanBackdrop.Entry.APP
            atomic -> SmartiscanBackdrop.Entry.KEY_HOME
            else -> SmartiscanBackdrop.Entry.SWIPE_HOME
        }
        SmartiscanBackdrop.get()?.onEntry(entry)
        panel()?.onSmartiscanEntry(entry)
    }

    /** A11 RECENTS_LAUNCH_DURATION (300 ms) instead of Launcher3 [stock] when the Smartisan recents is in use. */
    @JvmStatic
    fun launchDuration(context: Context, stock: Int): Int = if (inUse(context)) LAUNCH_MS else stock

    /**
     * A11 composeRecentsLaunchAnimator, on top of the stock window animation (TaskViewUtils): the app fades
     * in over the first 200 ms (FloatProp(0, 1, 0, 200, LINEAR)); strip and broom go in 260 ms.
     */
    @JvmStatic
    fun onLaunchWindowAnimator(
        recentsView: com.android.quickstep.views.RecentsView<*, *>,
        taskView: com.android.quickstep.views.TaskView,
        handles: Array<com.android.quickstep.RemoteTargetGluer.RemoteTargetHandle>,
        out: com.android.launcher3.anim.PendingAnimation,
    ) {
        val panel = recentsView as? SmartiscanRecentsView ?: return
        if (!inUse(panel.context)) return
        // The opening window above the recents window (A11 Z_BOOST_BASE): the recents window is opaque here
        // (the blurred desktop), so a window under it would only show at the end.
        for (h in handles) h.taskViewSimulator.setDrawsBelowRecents(false)
        // A11 cards show a screenshot, so the app can fade in over it. The running task's card here is the live
        // tile (a hole onto the app window): fading that window would show the wallpaper, so only other tasks fade.
        if (!taskView.isRunningTask) {
            val fadeIn = com.android.app.animation.Interpolators.clampToProgress(
                com.android.app.animation.Interpolators.LINEAR, 0f, APP_FADE_IN_MS / LAUNCH_MS.toFloat())
            for (h in handles) {
                out.addFloat(h.transformParams, com.android.quickstep.util.TransformParams.TARGET_ALPHA, 0f, 1f, fadeIn)
            }
        }
        panel.onLaunchAnimation(out)
    }

    /**
     * A11 SwipeUpAnim (swipe home into the icon): two spring stages per axis; the first lasts 50 ms, so the
     * second sets the motion: x 455 / 0.99, y 253 / 0.99, scale 450 / 0.99 (stiffness / damping ratio).
     * TODO(verify): the 50 ms first stage (x 459 / 0.96, y 244 / 0.96, scale 306 / 0.9, start at 0.62 x the
     * finger speed, aiming 70% of the way) is not reproduced.
     */
    @JvmStatic
    fun homeSprings(context: Context): FloatArray? =
        if (inUse(context)) floatArrayOf(455f, 0.99f, 253f, 0.99f, 450f) else null

    /**
     * A11 swipe home into an icon: the window stays opaque until it is half way from its size to the icon's, then
     * fades as 1 - decelerate((w - half) / (end - half)) = (1 - x)^2. -1 = stock (no icon, or switch off).
     */
    @JvmStatic
    fun homeWindowAlpha(context: Context, progress: Float, hasIcon: Boolean): Float {
        if (!hasIcon || !inUse(context)) return -1f
        if (progress <= 0.5f) return 1f
        val x = ((progress - 0.5f) / 0.5f).coerceIn(0f, 1f)
        return (1 - x) * (1 - x)
    }

    /** The window starts flying to the desktop from an app (FallbackHomeAnimationFactory.playAtomicAnimation). */
    @JvmStatic
    fun onHomeFlyStart(context: Context, hasIcon: Boolean) {
        if (!inUse(context)) return
        SmartiscanBackdrop.get()?.onHomeFly(hasIcon)
    }

    const val LAUNCH_MS = 300
    const val APP_FADE_IN_MS = 200

    /** BACK in recents (RecentsActivity.onBackPressed): A11 goes to the desktop. True when handled. */
    @JvmStatic
    fun onBack(activity: RecentsActivity): Boolean {
        if (!inUse(activity)) return false
        val p = activity.getOverviewPanel() as? SmartiscanRecentsView ?: return false
        if (!activity.isInState(com.android.quickstep.fallback.RecentsState.DEFAULT)) return false
        p.startHome()
        return true
    }

    /** The Smartisan panel of the created recents activity, if any. */
    @JvmStatic
    fun panel(): SmartiscanRecentsView? =
        RecentsActivity.ACTIVITY_TRACKER.getCreatedContext<RecentsActivity>()?.getOverviewPanel() as? SmartiscanRecentsView

    /** Swipe up on the desktop, [travel] = upward travel in px (FallbackSwipeHandler.onCurrentShiftUpdated). */
    @JvmStatic
    fun onHomeSwipe(context: Context, travel: Float) {
        if (!isEnabled(context)) return
        SmartiscanBackdrop.get()?.onSwipe(travel)
    }

    /** On, and Launcher3 is the recents of another home app (our launcher): the Smartisan look applies. */
    @JvmStatic
    fun inUse(context: Context): Boolean =
        isEnabled(context) && !OverviewComponentObserver.INSTANCE.get(context).isHomeAndOverviewSame

    /** No overview scrim: SmartiscanBackdrop is the background (RecentsState.getScrimColor). */
    @JvmStatic
    fun ownsBackground(context: Context): Boolean = inUse(context)

    /** Gap between cards (A11 recents_page_spacing, 21.6dp). */
    @JvmStatic
    fun pageSpacing(dp: DeviceProfile): Int = a11dp(dp, PAGE_SPACING_DP).roundToInt()

    const val CARD_SIDE_DP = 84f
    const val CARD_TOP_DP = 124f
    const val PAGE_SPACING_DP = 21.6f

    /** A11 PathInterpolator(0.25, 0.1, 0.25, 1) (CSS ease), used all over RecentsPsp. */
    @JvmField val EASE = android.view.animation.PathInterpolator(0.25f, 0.1f, 0.25f, 1f)

    /** A11 design px (1080 wide) to device px. */
    @JvmStatic
    fun designPx(context: Context, v: Float): Float {
        val m = context.resources.displayMetrics
        return v * min(m.widthPixels, m.heightPixels) / 1080f
    }
    const val CARD_CORNER_DP = 26.4f

    /** A11 TaskView: neighbours darken by 40% at the full curve. */
    const val MAX_PAGE_SCRIM_ALPHA = 0.4f
}
