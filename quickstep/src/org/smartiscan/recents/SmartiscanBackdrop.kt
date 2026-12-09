/*
 * What is behind the Smartisan recents (A11 RecentsBackground + RealtimeBlurController): the desktop, blurred
 * by amount x 200 px and under a black layer of alpha amount x 178. A11 blurs the real desktop under its system
 * window; an A16 recents activity has no desktop under it when opened from an app (the home task is stopped
 * and has no snapshot), so this draws the picture the Smartiscan launcher keeps (HomeSnapshotProvider) in the
 * recents window itself, the same way for every entry. Without a picture the window shows the wallpaper.
 *
 * The amount ("strength") follows A11 (RecentsPsp ActivitySwipeControl, spec 1.4):
 * - swipe up on the desktop: 0.6 x min(d, 100 px) / 100 with the finger, + 0.4 in 160 ms once d > 100 px;
 * - recents key on the desktop: 0, then 0 -> 1 in 300 ms once the cards have faded in (300 ms);
 * - from an app (key or swipe): 1 from the start.
 */
package org.smartiscan.recents

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.view.animation.AccelerateDecelerateInterpolator
import com.android.launcher3.util.Executors
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.min

class SmartiscanBackdrop @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs), com.android.launcher3.Insettable {

    /** Full screen, under the status and navigation bars too (A11: the whole window is blurred). */
    override fun setInsets(insets: android.graphics.Rect) {}

    enum class Entry { SWIPE_HOME, KEY_HOME, APP }

    /**
     * The picture at its own (1/4) size, scaled up to the window: the blur runs on the small layer, with the
     * radius divided by the scale (the 200 px blur on a full size layer is too slow for software rendering).
     */
    private val pic = object : View(context) {
        var bitmap: Bitmap? = null
        override fun onDraw(canvas: Canvas) {
            bitmap?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        }
        private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    private val dim = View(context).apply { setBackgroundColor(android.graphics.Color.BLACK); alpha = 0f }

    init {
        addView(pic, LayoutParams(0, 0))
        addView(dim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** A11 RecentsBackground amount, 0..1. */
    var strength = 0f
        private set(v) {
            val c = v.coerceIn(0f, 1f)
            if (field == c) return
            field = c
            if (Log.isLoggable(TAG, Log.VERBOSE)) Log.v(TAG, "strength $c entry $entry")
            updateEffect()
        }

    private var entry = Entry.APP
    private var swipeA = 0f
    private var swipeB = 0f
    private var bAnim: ValueAnimator? = null
    private var showAnim: ValueAnimator? = null
    private var rampAnim: ValueAnimator? = null
    private var rampTarget = 0f
    private var rampValue = 0f
    private var firstSwipeUpdate = true

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        current = WeakReference(this)
        // created by the gesture that opens it: start where that entry starts
        onEntry(SmartiscanRecents.entry)
    }

    override fun onDetachedFromWindow() {
        if (current?.get() === this) current = null
        super.onDetachedFromWindow()
    }

    /** Off the main thread: the latest desktop picture. */
    fun reload() {
        val app = context.applicationContext
        Executors.THREAD_POOL_EXECUTOR.execute {
            val b = try {
                app.contentResolver.openFileDescriptor(SNAPSHOT, "r")?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor) }
            } catch (e: Exception) {
                Log.d(TAG, "no desktop picture: $e")
                null
            }
            if (b != null) post { setPicture(b) }
        }
    }

    /** A gesture or key started (FallbackSwipeHandler): where from, and the A11 start strength. */
    fun onEntry(e: Entry) {
        entry = e
        cancelAnims()
        swipeA = 0f
        swipeB = 0f
        rampValue = 0f
        firstSwipeUpdate = true
        strength = if (e == Entry.APP) 1f else 0f
        reload()
    }

    /**
     * Swipe up on the desktop, [d] = upward finger travel in px. A11 ActivitySwipeControl.updateDisplacement /
     * updateRecentsBySwipe: the travel eases in over 200 ms on the first update (unless already faster than
     * 600 px/s, not tracked here), A = 0.6 x min(d, 100) / 100, B goes to 0.4 (or back to 0) in 160 ms when d
     * crosses 100 px (A11 px on a 1080 px wide screen).
     */
    fun onSwipe(d: Float) {
        if (entry != Entry.SWIPE_HOME) return
        val dd = max(0f, d) * 1080f / shortSide()
        rampTarget = dd
        if (firstSwipeUpdate) {
            firstSwipeUpdate = false
            rampAnim = ValueAnimator.ofFloat(0f, 1f).setDuration(DISPLACEMENT_RAMP_MS).apply {
                addUpdateListener { rampValue = rampTarget * it.animatedFraction; applySwipe() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) { rampAnim = null; rampValue = rampTarget; applySwipe() }
                })
                start()
            }
            return
        }
        if (rampAnim == null) rampValue = dd
        applySwipe()
    }

    private fun applySwipe() {
        val d = rampValue
        swipeA = 0.6f * min(d, MAX_SWIPING) / MAX_SWIPING
        val wantB = if (d > MAX_SWIPING) 0.4f else 0f
        if (bAnim == null && swipeB != wantB || bAnim != null && bTarget != wantB) {
            animateB(wantB)
            SmartiscanRecents.panel()?.onHomeSwipeContent(wantB > 0f)
        }
        strength = swipeA + swipeB
    }

    private var bTarget = 0f

    private fun animateB(to: Float) {
        bAnim?.cancel()
        bTarget = to
        bAnim = ValueAnimator.ofFloat(swipeB, to).setDuration(B_MS).apply {
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { swipeB = it.animatedValue as Float; strength = swipeA + swipeB }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { if (bAnim === a) bAnim = null }
            })
            start()
        }
    }

    /**
     * The cards are settled in recents. Key on the desktop: A11 showByMenu fades the cards in (300 ms) and
     * then raises the background 0 -> 1 in 300 ms. Other entries: whatever is missing rises in 300 ms
     * (a desktop swipe released before 100 px that still ends in recents).
     */
    fun onShown() {
        if (strength >= 1f) return
        val delay = if (entry == Entry.KEY_HOME) CARDS_FADE_MS else 0L
        animateTo(1f, delay)
    }

    /** Leaving recents (A11 hideBackground): down to 0 in 300 ms. */
    fun onHidden() {
        if (strength <= 0f) return
        animateTo(0f, 0L)
    }

    /**
     * Swipe from an app to the desktop (A11 doingSwipeUpToHomeAnimation): the background goes 1 -> 0 in 350 ms,
     * as 1 - bezier(t) (P 0, 0.5, 1, 1) when the window flies into its icon, else 1 - FAST_IN_SLOW_OUT(t).
     */
    fun onHomeFly(hasIcon: Boolean) {
        if (strength <= 0f) return
        cancelAnims()
        val from = strength
        showAnim = ValueAnimator.ofFloat(0f, 1f).setDuration(HOME_FLY_MS).apply {
            interpolator = if (hasIcon) android.animation.TimeInterpolator { t ->
                1.5f * t * (1 - t) * (1 - t) + 3 * (1 - t) * t * t + t * t * t
            } else FAST_IN_SLOW_OUT
            addUpdateListener { strength = from * (1 - it.animatedValue as Float) }
            start()
        }
    }

    private fun animateTo(to: Float, delay: Long) {
        cancelAnims()
        showAnim = ValueAnimator.ofFloat(strength, to).setDuration(SHOW_MS).apply {
            startDelay = delay
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { strength = it.animatedValue as Float }
            start()
        }
    }

    private fun cancelAnims() {
        bAnim?.cancel(); bAnim = null
        showAnim?.cancel(); showAnim = null
        rampAnim?.cancel(); rampAnim = null
    }

    private fun shortSide(): Float {
        val m = resources.displayMetrics
        return min(m.widthPixels, m.heightPixels).toFloat()
    }

    /** Debug only: a factor on the radius, to match the A11 look (debug.smartiscan.recents.blur). */
    private val blurScale: Float by lazy {
        android.os.SystemProperties.get("debug.smartiscan.recents.blur", "").toFloatOrNull() ?: BLUR_SCALE
    }

    /** Blur radius: A11 (int)(amount x 200) px (SurfaceFlinger background blur) in screen px. */
    private fun setPicture(b: Bitmap) {
        pic.bitmap = b
        pic.layoutParams = LayoutParams(b.width, b.height)
        pic.pivotX = 0f
        pic.pivotY = 0f
        layoutPicture()
        updateEffect()
        pic.invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutPicture()
        updateEffect()
    }

    /** The picture covers the window (it was taken at the size of the screen). */
    private fun layoutPicture() {
        val b = pic.bitmap ?: return
        if (width == 0) return
        pic.scaleX = width / b.width.toFloat()
        pic.scaleY = height / b.height.toFloat()
    }

    private fun updateEffect() {
        dim.alpha = strength * MAX_DIM_ALPHA / 255f
        val r = strength * MAX_BLUR_PX * blurScale * shortSide() / 1080f / max(1f, pic.scaleX)
        pic.setRenderEffect(if (r >= 0.5f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null)
    }

    companion object {
        private const val TAG = "SmtRecentsBackdrop"
        val SNAPSHOT: Uri = Uri.parse("content://org.smartiscan.launcher.homesnapshot/home")
        val SNAPSHOT_AUTHORITY_URI: Uri = Uri.parse("content://org.smartiscan.launcher.homesnapshot")
        const val MAX_BLUR_PX = 200f
        /** RenderEffect radius per SurfaceFlinger radius (fitted against A11, see docs/rebuild/recents-p12.md). */
        const val BLUR_SCALE = 0.78f
        const val MAX_DIM_ALPHA = 178f
        const val MAX_SWIPING = 100f
        const val B_MS = 160L
        const val SHOW_MS = 300L
        const val CARDS_FADE_MS = 300L
        const val DISPLACEMENT_RAMP_MS = 200L
        const val HOME_FLY_MS = 350L
        private val FAST_IN_SLOW_OUT = android.view.animation.PathInterpolator(0f, 0.66f, 0.5f, 1f)

        private var current: WeakReference<SmartiscanBackdrop>? = null

        /** The backdrop of the created recents window, if any. */
        @JvmStatic
        fun get(): SmartiscanBackdrop? = current?.get()
    }
}
