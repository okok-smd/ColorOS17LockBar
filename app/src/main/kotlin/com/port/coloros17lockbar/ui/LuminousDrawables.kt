package com.port.coloros17lockbar.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.max

/**
 * Full-fidelity Luminous Liquid Glass overlay layer:
 * Sits on top of Honor's official HnVisualEffectLayout (or BackgroundBlurDrawable) so REAL pixels
 * behind the glass refract & blur while this drawable adds:
 * - Translucent chromatic tint & inner top-to-bottom glass refraction sheen
 * - Specular 3D contour edge highlight (ColorOS 17 Luminous Rim)
 * - Touch-following radial luminous glow & color diffusion ripple
 * All Path, RectF, and base LinearGradient objects are cached for 120Hz zero-GC rendering.
 */
class LiquidGlassPillDrawable : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val refractionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val clipPath = Path()
    private var cachedRadius = 0f

    var cornerRadiusPx: Float = 999f
        set(value) {
            if (field != value) {
                field = value
                rebuildGeometry(bounds)
                invalidateSelf()
            }
        }

    var baseFillColor: Int = Color.argb(92, 34, 30, 32)
        set(value) {
            field = value
            fillPaint.color = value
            invalidateSelf()
        }

    var rimStrokeWidthPx: Float = 2.6f
        set(value) {
            field = value
            rimPaint.strokeWidth = value
            rebuildGeometry(bounds)
            invalidateSelf()
        }

    var accentGlowColor: Int = Color.argb(145, 225, 200, 190)
    var touchGlowX: Float = -1f
    var touchGlowY: Float = -1f
    var touchGlowAlpha: Float = 0f

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rebuildGeometry(bounds)
    }

    private fun rebuildGeometry(b: Rect) {
        if (b.isEmpty) return
        val inset = rimStrokeWidthPx * 0.5f
        rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
        cachedRadius = cornerRadiusPx.coerceAtMost(rect.height() * 0.5f)
        clipPath.reset()
        clipPath.addRoundRect(rect, cachedRadius, cachedRadius, Path.Direction.CW)

        fillPaint.color = baseFillColor
        refractionPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(
                Color.argb(64, 255, 255, 255),
                Color.argb(12, 255, 255, 255),
                Color.argb(40, 255, 232, 222)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        rimPaint.strokeWidth = rimStrokeWidthPx
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(
                Color.argb(210, 255, 255, 255),
                Color.argb(72, 255, 255, 255),
                Color.argb(38, 255, 255, 255),
                Color.argb(165, 240, 228, 225)
            ),
            floatArrayOf(0f, 0.34f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        canvas.drawRoundRect(rect, cachedRadius, cachedRadius, fillPaint)
        canvas.drawRoundRect(rect, cachedRadius, cachedRadius, refractionPaint)

        if (touchGlowAlpha > 0.01f && touchGlowX >= 0f && touchGlowY >= 0f) {
            val radius = max(rect.width() * 0.48f, 128f)
            val center = Color.argb(
                (Color.alpha(accentGlowColor) * touchGlowAlpha).toInt().coerceIn(0, 255),
                Color.red(accentGlowColor),
                Color.green(accentGlowColor),
                Color.blue(accentGlowColor)
            )
            glowPaint.shader = RadialGradient(
                touchGlowX, touchGlowY, radius,
                center, Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawCircle(touchGlowX, touchGlowY, radius, glowPaint)
            canvas.restore()
        }

        canvas.drawRoundRect(rect, cachedRadius, cachedRadius, rimPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        rimPaint.alpha = alpha
        refractionPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        rimPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Chasing-light progress bar with glowing travelling light band (ColorOS 17 media & nav effect).
 */
class ChasingLightProgressDrawable : Drawable() {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private val fillRect = RectF()
    private var shimmerPhase = 0f
    private var shimmerAnimator: ValueAnimator? = null

    var progress: Float = 0f
        set(value) {
            val c = value.coerceIn(0f, 1f)
            if (field != c) {
                field = c
                invalidateSelf()
            }
        }

    var accentColor: Int = Color.WHITE
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    fun setChasingEnabled(enabled: Boolean) {
        if (enabled && shimmerAnimator == null) {
            shimmerAnimator = ValueAnimator.ofFloat(-0.25f, 1.25f).apply {
                duration = 2200L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    shimmerPhase = it.animatedValue as Float
                    invalidateSelf()
                }
                start()
            }
        } else if (!enabled && shimmerAnimator != null) {
            shimmerAnimator?.cancel()
            shimmerAnimator = null
            invalidateSelf()
        }
    }

    fun release() {
        shimmerAnimator?.cancel()
        shimmerAnimator = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val r = b.height() * 0.5f
        trackRect.set(b)

        trackPaint.color = Color.argb(80, 255, 255, 255)
        canvas.drawRoundRect(trackRect, r, r, trackPaint)

        val fillRight = b.left + b.width() * progress
        if (fillRight <= b.left + 1f) return
        fillRect.set(b.left.toFloat(), b.top.toFloat(), fillRight, b.bottom.toFloat())
        progressPaint.color = accentColor
        canvas.drawRoundRect(fillRect, r, r, progressPaint)

        if (shimmerAnimator?.isRunning == true) {
            val centerX = b.left + (fillRight - b.left) * shimmerPhase
            val band = max(42f, (fillRight - b.left) * 0.30f)
            shimmerPaint.shader = LinearGradient(
                centerX - band, 0f, centerX + band, 0f,
                intArrayOf(Color.TRANSPARENT, Color.argb(215, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(fillRect, r, r, shimmerPaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        trackPaint.alpha = alpha
        progressPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        trackPaint.colorFilter = colorFilter
        progressPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
