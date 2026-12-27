package com.port.coloros17lockbar.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.port.coloros17lockbar.config.LockBarConfig
import com.port.coloros17lockbar.data.CapsuleItem
import kotlin.math.abs

/**
 * Full-fidelity ColorOS 17 Capsule Dock powered by Honor MagicOS 11's OFFICIAL Liquid Glass API:
 * - Outer HnVisualEffectLayout (HnMaterialType.LIQUID_GLASS + HnSceneType.IMMERSIVE) refracts real
 *   pixels behind the pill while keeping foreground typography & icons razor-sharp!
 * - Luminous sheen + specular contour rim + touch-following radial glow overlay
 * - Animated blur transition (RenderEffect) on contentRow ONLY during horizontal item switches
 *   (mirrors the silky blur-morph switch shown in ColorOS 17!)
 * - Elastic spring "Flexible Feedback" physics & crisp haptic ticks
 */
class FlexibleCapsuleView(context: Context) : FrameLayout(context) {

    interface Callbacks {
        fun onExpandRequested(activeItem: CapsuleItem)
        fun onStackFanRequested()
        fun onActiveItemChanged(item: CapsuleItem)
        fun onOpenItemApp(item: CapsuleItem)
    }

    var callbacks: Callbacks? = null

    private val glassShell: FrameLayout
    private val luminousOverlay = LiquidGlassPillDrawable()
    private val luminousOverlayView = View(context)
    private val contentRow = LinearLayout(context)
    private val leadingIcon = ImageView(context)
    private val textColumn = LinearLayout(context)
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)
    private val secondaryBadges = LinearLayout(context)
    private val miniProgressView = View(context)
    private val miniProgressDrawable = ChasingLightProgressDrawable()

    private var fallbackBlurDrawable: Drawable? = null

    private val springScaleX = SpringAnimation(this, DynamicAnimation.SCALE_X, 1f).apply {
        spring = SpringForce(1f).apply { stiffness = SpringForce.STIFFNESS_MEDIUM; dampingRatio = 0.56f }
    }
    private val springScaleY = SpringAnimation(this, DynamicAnimation.SCALE_Y, 1f).apply {
        spring = SpringForce(1f).apply { stiffness = SpringForce.STIFFNESS_MEDIUM; dampingRatio = 0.56f }
    }
    private val springTranslationX = SpringAnimation(this, DynamicAnimation.TRANSLATION_X, 0f).apply {
        spring = SpringForce(0f).apply { stiffness = SpringForce.STIFFNESS_MEDIUM; dampingRatio = 0.62f }
    }
    private val springTranslationY = SpringAnimation(this, DynamicAnimation.TRANSLATION_Y, 0f).apply {
        spring = SpringForce(0f).apply { stiffness = SpringForce.STIFFNESS_MEDIUM; dampingRatio = 0.62f }
    }

    private var items: List<CapsuleItem> = emptyList()
    private var activeIndex: Int = 0
    private var config: LockBarConfig = LockBarConfig()
    private var downX = 0f
    private var downY = 0f
    private var glowFadeAnimator: ValueAnimator? = null
    private var blurMorphAnimator: ValueAnimator? = null

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val active = items.getOrNull(activeIndex) ?: return false
            triggerHaptic()
            pulseTapScale()
            callbacks?.onExpandRequested(active)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val active = items.getOrNull(activeIndex) ?: return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            callbacks?.onOpenItemApp(active)
        }
    })

    init {
        clipChildren = false
        clipToPadding = false
        elevation = dpF(12f)

        // Layer 1: Official Honor MagicOS 11 HnVisualEffectLayout (real refraction + blur behind pill)
        glassShell = HonorLiquidGlassHelper.createLiquidGlassContainer(
            context = context,
            cornerRadiusPx = dpF(999f),
            isBigSurface = false,
            transparencyLevel = -1f,
            followSystemSettings = true,
            interactive = true
        ) { isDarkBg ->
            applyAdaptiveTextColors(isDarkBg)
        }
        glassShell.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.height * 0.5f)
            }
        }
        glassShell.clipToOutline = true
        addView(glassShell, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Layer 2: Luminous sheen, 3D specular contour rim & touch-following glow
        luminousOverlayView.background = luminousOverlay
        glassShell.addView(luminousOverlayView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Layer 3: Sharp foreground content (blur morph applied transiently during swipe transitions)
        contentRow.orientation = LinearLayout.HORIZONTAL
        contentRow.gravity = Gravity.CENTER_VERTICAL
        contentRow.setPadding(dp(10), dp(6), dp(12), dp(6))

        leadingIcon.scaleType = ImageView.ScaleType.CENTER_CROP
        leadingIcon.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dpF(10f))
            }
        }
        leadingIcon.clipToOutline = true
        contentRow.addView(leadingIcon, LinearLayout.LayoutParams(dp(34), dp(34)))

        textColumn.orientation = LinearLayout.VERTICAL
        val textLp = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(10)
            marginEnd = dp(8)
        }
        titleView.apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView.apply {
            setTextColor(Color.argb(215, 238, 240, 245))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textColumn.addView(titleView)
        textColumn.addView(subtitleView)
        contentRow.addView(textColumn, textLp)

        secondaryBadges.orientation = LinearLayout.HORIZONTAL
        secondaryBadges.gravity = Gravity.CENTER_VERTICAL
        contentRow.addView(secondaryBadges, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        glassShell.addView(contentRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Layer 4: Chasing-light micro progress bar along bottom glass rim
        miniProgressView.background = miniProgressDrawable
        glassShell.addView(
            miniProgressView,
            LayoutParams(LayoutParams.MATCH_PARENT, dpF(2.5f).toInt().coerceAtLeast(2), Gravity.BOTTOM).apply {
                leftMargin = dp(20)
                rightMargin = dp(20)
                bottomMargin = dp(2)
            }
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachBackdropBlurIfNeeded()
    }

    private fun attachBackdropBlurIfNeeded() {
        if (!HonorLiquidGlassHelper.isOfficialApiAvailable(context.classLoader)) {
            fallbackBlurDrawable = HonorLiquidGlassHelper.createBackgroundBlurDrawable(
                view = this,
                blurRadiusPx = config.blurRadiusPx.toInt(),
                cornerRadiusPx = dpF(999f),
                tintColor = Color.argb(config.glassOpacity, 28, 26, 30)
            )
            if (fallbackBlurDrawable != null) {
                glassShell.background = fallbackBlurDrawable
            }
        }
    }

    private fun applyAdaptiveTextColors(isDarkBg: Boolean) {
        titleView.setTextColor(if (isDarkBg) Color.WHITE else Color.argb(235, 18, 20, 26))
        subtitleView.setTextColor(
            if (isDarkBg) Color.argb(215, 238, 240, 245) else Color.argb(190, 32, 36, 44)
        )
    }

    fun applyConfig(newConfig: LockBarConfig) {
        config = newConfig
        if (newConfig.useOfficialLiquidGlass) {
            HonorLiquidGlassHelper.applyOfficialGlassEffect(
                container = glassShell,
                cornerRadiusPx = dpF(999f),
                isBigSurface = false,
                transparencyLevel = newConfig.transparencyLevel,
                followSystemSettings = newConfig.followSystemGlassSettings,
                interactive = true,
                classLoader = context.classLoader
            ) { isDarkBg -> applyAdaptiveTextColors(isDarkBg) }
        }
        HonorLiquidGlassHelper.updateBackgroundBlurRadius(
            fallbackBlurDrawable,
            newConfig.blurRadiusPx.toInt()
        )
        bindTintForActive()
        miniProgressDrawable.setChasingEnabled(
            newConfig.chasingLightProgressEnabled && visibility == VISIBLE && isPlayingMedia(items.getOrNull(activeIndex))
        )
        luminousOverlayView.invalidate()
    }

    fun setItems(newItems: List<CapsuleItem>) {
        items = newItems
        if (items.isEmpty()) {
            animate().cancel()
            animate().alpha(0f).setDuration(200L).withEndAction {
                visibility = GONE
                miniProgressDrawable.setChasingEnabled(false)
            }.start()
            return
        }
        activeIndex = activeIndex.coerceIn(0, items.lastIndex)
        if (visibility != VISIBLE) {
            visibility = VISIBLE
            alpha = 0f
            scaleX = 0.88f
            scaleY = 0.88f
            animate().alpha(1f).setDuration(240L).start()
            springScaleX.animateToFinalPosition(1f)
            springScaleY.animateToFinalPosition(1f)
        }
        bindActiveItem()
    }

    private fun bindTintForActive() {
        val active = items.getOrNull(activeIndex)
        val tintR = if (active != null) (Color.red(active.accentColor) * 0.30f + 22).toInt().coerceIn(0, 255) else 34
        val tintG = if (active != null) (Color.green(active.accentColor) * 0.30f + 22).toInt().coerceIn(0, 255) else 30
        val tintB = if (active != null) (Color.blue(active.accentColor) * 0.30f + 26).toInt().coerceIn(0, 255) else 34
        val alpha = if (HonorLiquidGlassHelper.isOfficialApiAvailable(context.classLoader)) {
            (config.glassOpacity * 0.55f).toInt().coerceIn(24, 140)
        } else {
            config.glassOpacity
        }
        luminousOverlay.baseFillColor = Color.argb(alpha, tintR, tintG, tintB)
        if (active != null) {
            luminousOverlay.accentGlowColor = Color.argb(
                150,
                Color.red(active.accentColor),
                Color.green(active.accentColor),
                Color.blue(active.accentColor)
            )
        }
    }

    private fun bindActiveItem() {
        val active = items.getOrNull(activeIndex) ?: return
        bindTintForActive()

        titleView.text = active.title
        subtitleView.text = if (active is CapsuleItem.NotificationCard && active.count > 1) {
            "${active.count} notificaciones · ${active.subtitle}"
        } else {
            active.subtitle
        }

        when (active) {
            is CapsuleItem.Media -> {
                val art = active.safeArt()
                if (art != null) leadingIcon.setImageBitmap(art) else leadingIcon.setImageDrawable(active.appIcon)
                miniProgressView.visibility = VISIBLE
                miniProgressDrawable.accentColor = Color.WHITE
                miniProgressDrawable.progress = active.progress
                miniProgressDrawable.setChasingEnabled(config.chasingLightProgressEnabled && active.isPlaying)
            }
            is CapsuleItem.Navigation -> {
                leadingIcon.setImageDrawable(active.maneuverIcon ?: active.appIcon)
                miniProgressView.visibility = VISIBLE
                miniProgressDrawable.accentColor = Color.parseColor("#60A5FA")
                miniProgressDrawable.progress = active.progressFraction
                miniProgressDrawable.setChasingEnabled(config.chasingLightProgressEnabled)
            }
            is CapsuleItem.NotificationCard -> {
                leadingIcon.setImageDrawable(active.appIcon)
                miniProgressView.visibility = GONE
                miniProgressDrawable.setChasingEnabled(false)
            }
        }

        secondaryBadges.removeAllViews()
        val others = items.filterIndexed { idx, _ -> idx != activeIndex }.take(2)
        others.forEachIndexed { idx, item ->
            val badge = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(item.appIcon)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(95, 255, 255, 255))
                    setStroke(dp(1), Color.argb(170, 255, 255, 255))
                }
                clipToOutline = true
                outlineProvider = ViewOutlineProvider.BACKGROUND
            }
            val lp = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                if (idx > 0) marginStart = dp(-6)
            }
            secondaryBadges.addView(badge, lp)
        }
        luminousOverlayView.invalidate()
    }

    /**
     * Silky ColorOS 17 blur-morph transition when swiping between capsule items:
     * Outgoing content smoothly blurs out (0 -> transitionBlur) as incoming content de-blurs in (transitionBlur -> 0).
     */
    private fun switchToIndex(nextIndex: Int) {
        activeIndex = nextIndex
        triggerHaptic()
        contentRow.animate().cancel()
        blurMorphAnimator?.cancel()

        val peakBlur = config.transitionBlurRadiusPx.coerceAtMost(24f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && peakBlur > 1f) {
            blurMorphAnimator = ValueAnimator.ofFloat(0f, peakBlur, 0f).apply {
                duration = 260L
                var swapped = false
                addUpdateListener { anim ->
                    val frac = anim.animatedFraction
                    val r = anim.animatedValue as Float
                    if (r > 0.5f) {
                        contentRow.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                    } else {
                        contentRow.setRenderEffect(null)
                    }
                    contentRow.alpha = if (frac < 0.5f) 1f - frac * 1.4f else (frac - 0.5f) * 2f
                    if (frac >= 0.5f && !swapped) {
                        swapped = true
                        bindActiveItem()
                        items.getOrNull(activeIndex)?.let { callbacks?.onActiveItemChanged(it) }
                    }
                }
                start()
            }
        } else {
            contentRow.animate().alpha(0f).setDuration(85L).withEndAction {
                bindActiveItem()
                items.getOrNull(activeIndex)?.let { callbacks?.onActiveItemChanged(it) }
                contentRow.animate().alpha(1f).setDuration(140L).setInterpolator(DecelerateInterpolator()).start()
            }.start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                animateGlowTo(event.x, event.y, 1f)
                springScaleX.animateToFinalPosition(1.035f)
                springScaleY.animateToFinalPosition(0.935f)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                animateGlowTo(event.x, event.y, 0.95f)
                translationX = (dx * 0.24f).coerceIn(-dpF(28f), dpF(28f))
                translationY = (dy * 0.20f).coerceIn(-dpF(24f), dpF(10f))
                scaleX = (1f + abs(dx) / (width.coerceAtLeast(1) * 8.5f)).coerceAtMost(1.09f)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val isUp = event.actionMasked == MotionEvent.ACTION_UP
                fadeOutGlow()
                springTranslationX.animateToFinalPosition(0f)
                springTranslationY.animateToFinalPosition(0f)
                springScaleX.animateToFinalPosition(1f)
                springScaleY.animateToFinalPosition(1f)

                if (isUp) {
                    val swipeThreshold = dpF(36f)
                    if (dy < -dpF(44f) && abs(dy) > abs(dx)) {
                        triggerHaptic()
                        callbacks?.onStackFanRequested()
                    } else if (abs(dx) > swipeThreshold && items.size > 1) {
                        val nextIdx = if (dx < 0) {
                            (activeIndex + 1) % items.size
                        } else {
                            (activeIndex - 1 + items.size) % items.size
                        }
                        switchToIndex(nextIdx)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun isPlayingMedia(item: CapsuleItem?): Boolean =
        item is CapsuleItem.Media && item.isPlaying

    private fun pulseTapScale() {
        scaleX = 0.94f
        scaleY = 0.92f
        springScaleX.animateToFinalPosition(1f)
        springScaleY.animateToFinalPosition(1f)
    }

    private fun animateGlowTo(x: Float, y: Float, alpha: Float) {
        if (!config.luminousGlowEnabled) return
        glowFadeAnimator?.cancel()
        luminousOverlay.touchGlowX = x
        luminousOverlay.touchGlowY = y
        luminousOverlay.touchGlowAlpha = alpha
        luminousOverlayView.invalidate()
    }

    private fun fadeOutGlow() {
        glowFadeAnimator?.cancel()
        glowFadeAnimator = ValueAnimator.ofFloat(luminousOverlay.touchGlowAlpha, 0f).apply {
            duration = 280L
            addUpdateListener {
                luminousOverlay.touchGlowAlpha = it.animatedValue as Float
                luminousOverlayView.invalidate()
            }
            start()
        }
    }

    private fun triggerHaptic() {
        if (config.hapticsEnabled) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    override fun onDetachedFromWindow() {
        miniProgressDrawable.release()
        glowFadeAnimator?.cancel()
        blurMorphAnimator?.cancel()
        contentRow.animate().cancel()
        animate().cancel()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int = dpF(value.toFloat()).toInt()
    private fun dpF(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
}
