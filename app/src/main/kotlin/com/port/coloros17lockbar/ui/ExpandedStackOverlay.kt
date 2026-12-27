package com.port.coloros17lockbar.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.port.coloros17lockbar.config.LockBarConfig
import com.port.coloros17lockbar.data.CapsuleItem
import java.util.Locale

/**
 * Full-screen expanded overlay with REAL animated blur transitions (mirroring ColorOS 17 video)
 * and official Honor MagicOS 11 Liquid Glass cards (`HnVisualEffectLayout` + `HnGlassEffect`).
 */
class ExpandedStackOverlay(context: Context) : FrameLayout(context) {

    interface Callbacks {
        fun onCollapseRequested()
        fun onOpenApp(item: CapsuleItem)
    }

    var callbacks: Callbacks? = null

    private val backdropImage = ImageView(context)
    private val gradientBlurLayer: FrameLayout
    private val scrimView = View(context)
    private val heroArtworkView = ImageView(context)
    private val stackContainer = FrameLayout(context)
    private val notifSummaryView = TextView(context)

    private var downY = 0f
    private var config: LockBarConfig = LockBarConfig()
    private var expandedMode: ExpandedMode = ExpandedMode.NONE
    private var focusedItemId: String? = null
    private val activeProgressDrawables = mutableListOf<ChasingLightProgressDrawable>()
    private var blurTransitionAnimator: ValueAnimator? = null

    private var liveSeekBar: SeekBar? = null
    private var liveElapsedText: TextView? = null
    private var liveDurationText: TextView? = null
    private var livePlayPauseBtn: ImageButton? = null
    private var liveTitleView: TextView? = null
    private var liveSubtitleView: TextView? = null
    private var liveFavoriteBtn: ImageButton? = null
    private var liveShuffleBtn: ImageButton? = null
    private var isUserScrubbing = false

    private enum class ExpandedMode { NONE, SINGLE, STACK }

    init {
        visibility = GONE
        alpha = 0f

        backdropImage.scaleType = ImageView.ScaleType.CENTER_CROP
        addView(backdropImage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // Official Honor HnGradientBlurEffect progressive blur layer from bottom edge
        gradientBlurLayer = HonorLiquidGlassHelper.createLiquidGlassContainer(
            context = context,
            cornerRadiusPx = 0f,
            isBigSurface = true,
            followSystemSettings = true,
            interactive = false,
            systemUiClassLoader = context.classLoader
        )
        HonorLiquidGlassHelper.applyGradientBlurOverlay(gradientBlurLayer, fromBottom = true, classLoader = context.classLoader)
        addView(gradientBlurLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        scrimView.setBackgroundColor(Color.argb(96, 18, 16, 22))
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        heroArtworkView.scaleType = ImageView.ScaleType.CENTER_CROP
        heroArtworkView.visibility = GONE
        heroArtworkView.elevation = dp(20).toFloat()
        heroArtworkView.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(28).toFloat())
            }
        }
        heroArtworkView.clipToOutline = true
        addView(
            heroArtworkView,
            LayoutParams(LayoutParams.MATCH_PARENT, dp(330), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                leftMargin = dp(18)
                rightMargin = dp(18)
                topMargin = dp(108)
            }
        )

        addView(
            stackContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                leftMargin = dp(18)
                rightMargin = dp(18)
                bottomMargin = dp(128)
            }
        )

        notifSummaryView.apply {
            setTextColor(Color.argb(235, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            visibility = GONE
        }
        addView(
            notifSummaryView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(90)
            }
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - downY
                if (dy > 0f && !isUserScrubbing) {
                    val progress = (dy / dp(260)).coerceIn(0f, 1f)
                    stackContainer.translationY = dy * 0.65f
                    heroArtworkView.translationY = dy * 0.35f
                    alpha = (1f - progress * 0.65f).coerceIn(0.35f, 1f)
                    // Dynamic live blur fade following finger drag downward!
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val b = config.blurRadiusPx * (1f - progress * 0.72f)
                        if (b > 1f) backdropImage.setRenderEffect(RenderEffect.createBlurEffect(b, b, Shader.TileMode.CLAMP))
                        val cardBlur = progress * 14f
                        if (cardBlur > 1f) {
                            stackContainer.setRenderEffect(RenderEffect.createBlurEffect(cardBlur, cardBlur, Shader.TileMode.CLAMP))
                        } else {
                            stackContainer.setRenderEffect(null)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = event.y - downY
                if (dy > dp(72) && !isUserScrubbing) {
                    callbacks?.onCollapseRequested()
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        stackContainer.setRenderEffect(null)
                        animateBackdropBlur(config.blurRadiusPx, 200L)
                    }
                    stackContainer.animate().translationY(0f).setDuration(240L)
                        .setInterpolator(OvershootInterpolator(0.9f)).start()
                    heroArtworkView.animate().translationY(0f).setDuration(240L)
                        .setInterpolator(OvershootInterpolator(0.9f)).start()
                    animate().alpha(1f).setDuration(180L).start()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun showSingle(item: CapsuleItem, allItems: List<CapsuleItem>, cfg: LockBarConfig) {
        config = cfg
        expandedMode = ExpandedMode.SINGLE
        focusedItemId = item.id
        clearRefs()
        applyBackdrop(item)
        stackContainer.removeAllViews()
        stackContainer.addView(
            buildGlassCard(item, depthIndex = 0),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        updateNotifSummary(allItems, item is CapsuleItem.Media)
        animateInWithBlur()
    }

    fun showStack(items: List<CapsuleItem>, cfg: LockBarConfig) {
        config = cfg
        expandedMode = ExpandedMode.STACK
        focusedItemId = items.firstOrNull()?.id
        clearRefs()
        val lead = items.firstOrNull() ?: return
        applyBackdrop(lead, showHeroArt = false)
        stackContainer.removeAllViews()

        val visible = items.take(cfg.maxVisibleStackCards)
        visible.asReversed().forEachIndexed { revIdx, item ->
            val depth = visible.lastIndex - revIdx
            val card = buildGlassCard(item, depth)
            val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                bottomMargin = dp(depth * 14)
            }
            card.scaleX = 1f - depth * 0.045f
            card.alpha = 1f - depth * 0.22f
            stackContainer.addView(card, lp)
        }
        updateNotifSummary(items, false)
        animateInWithBlur()
    }

    fun updateLiveItems(items: List<CapsuleItem>) {
        if (visibility != VISIBLE || expandedMode == ExpandedMode.NONE) return
        val focused = items.firstOrNull { it.id == focusedItemId } ?: items.firstOrNull() ?: return
        if (focused is CapsuleItem.Media && liveSeekBar != null && expandedMode == ExpandedMode.SINGLE) {
            liveTitleView?.text = focused.title
            liveSubtitleView?.text = focused.subtitle
            livePlayPauseBtn?.setImageResource(
                if (focused.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            liveFavoriteBtn?.alpha = if (focused.isFavorite) 1f else 0.65f
            liveFavoriteBtn?.setColorFilter(
                if (focused.isFavorite) Color.parseColor("#FF5C7C") else Color.WHITE
            )
            liveShuffleBtn?.alpha = if (focused.isShuffleEnabled) 1f else 0.60f
            if (!isUserScrubbing) {
                val max = (focused.durationMs / 1000L).toInt().coerceAtLeast(1)
                liveSeekBar?.max = max
                liveSeekBar?.progress = (focused.positionMs / 1000L).toInt().coerceIn(0, max)
                liveElapsedText?.text = formatTime(focused.positionMs)
                liveDurationText?.text = formatTime(focused.durationMs)
            }
            updateNotifSummary(items, true)
        }
    }

    /** Animated blur-out collapse right back into the bottom Capsule dock. */
    fun collapse(onEnd: (() -> Unit)? = null) {
        expandedMode = ExpandedMode.NONE
        clearRefs()
        blurTransitionAnimator?.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            animateBackdropBlur(0f, 220L)
            stackContainer.setRenderEffect(RenderEffect.createBlurEffect(18f, 18f, Shader.TileMode.CLAMP))
        }
        stackContainer.animate()
            .translationY(dp(72).toFloat())
            .scaleX(0.84f)
            .scaleY(0.84f)
            .setDuration(220L)
            .start()
        heroArtworkView.animate()
            .scaleX(0.90f)
            .scaleY(0.90f)
            .alpha(0f)
            .setDuration(200L)
            .start()
        animate()
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                visibility = GONE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    stackContainer.setRenderEffect(null)
                    backdropImage.setRenderEffect(null)
                }
                stackContainer.translationY = 0f
                stackContainer.scaleX = 1f
                stackContainer.scaleY = 1f
                heroArtworkView.translationY = 0f
                heroArtworkView.scaleX = 1f
                heroArtworkView.scaleY = 1f
                heroArtworkView.alpha = 1f
                heroArtworkView.visibility = GONE
                notifSummaryView.visibility = GONE
                onEnd?.invoke()
            }
            .start()
    }

    /** Animated blur-in reveal matching the fluid ColorOS 17 lock-screen video transition. */
    private fun animateInWithBlur() {
        visibility = VISIBLE
        stackContainer.translationY = dp(52).toFloat()
        stackContainer.scaleX = 0.90f
        stackContainer.scaleY = 0.90f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val startBlur = config.transitionBlurRadiusPx
            ValueAnimator.ofFloat(startBlur, 0f).apply {
                duration = 280L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { anim ->
                    val r = anim.animatedValue as Float
                    if (r > 0.6f) {
                        stackContainer.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                    } else {
                        stackContainer.setRenderEffect(null)
                    }
                }
                start()
            }
            animateBackdropBlur(config.blurRadiusPx, 320L)
        }
        animate().alpha(1f).setDuration(240L).start()
        stackContainer.animate()
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(300L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    private fun animateBackdropBlur(targetBlur: Float, durationMs: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || backdropImage.visibility != VISIBLE) return
        blurTransitionAnimator?.cancel()
        val from = if (targetBlur > 0f) 4f else config.blurRadiusPx
        blurTransitionAnimator = ValueAnimator.ofFloat(from, targetBlur).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val r = anim.animatedValue as Float
                if (r > 0.8f) {
                    backdropImage.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                } else {
                    backdropImage.setRenderEffect(null)
                }
            }
            start()
        }
    }

    private fun updateNotifSummary(allItems: List<CapsuleItem>, showCount: Boolean) {
        val totalNotifs = allItems.filterIsInstance<CapsuleItem.NotificationCard>().sumOf { it.count }
        if (showCount && totalNotifs > 0) {
            notifSummaryView.text = if (totalNotifs == 1) "● 1 notificación" else "● $totalNotifs notificaciones"
            notifSummaryView.visibility = VISIBLE
        } else {
            notifSummaryView.visibility = GONE
        }
    }

    private fun applyBackdrop(item: CapsuleItem, showHeroArt: Boolean = true) {
        val mediaArt = if (item is CapsuleItem.Media) item.safeArt() else null
        val navSnap = if (item is CapsuleItem.Navigation) item.safeSnapshot() else null
        when {
            mediaArt != null && config.immersiveMediaBackdrop -> {
                backdropImage.setImageBitmap(mediaArt)
                backdropImage.visibility = VISIBLE
                if (showHeroArt) {
                    heroArtworkView.setImageBitmap(mediaArt)
                    heroArtworkView.visibility = VISIBLE
                    heroArtworkView.alpha = 1f
                } else {
                    heroArtworkView.visibility = GONE
                }
            }
            navSnap != null && config.immersiveNavBackdrop -> {
                backdropImage.setImageBitmap(navSnap)
                backdropImage.visibility = VISIBLE
                heroArtworkView.visibility = GONE
            }
            else -> {
                backdropImage.setImageDrawable(null)
                backdropImage.visibility = GONE
                heroArtworkView.visibility = GONE
            }
        }
    }

    private fun buildGlassCard(item: CapsuleItem, depthIndex: Int): View {
        val radius = dp(26).toFloat()
        val glassWrapper = HonorLiquidGlassHelper.createLiquidGlassContainer(
            context = context,
            cornerRadiusPx = radius,
            isBigSurface = true,
            transparencyLevel = config.transparencyLevel,
            followSystemSettings = config.followSystemGlassSettings,
            interactive = true,
            systemUiClassLoader = context.classLoader
        )
        glassWrapper.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        glassWrapper.clipToOutline = true
        glassWrapper.elevation = dp(14 - depthIndex * 2).toFloat()

        // Luminous refraction sheen + specular 3D contour rim layer
        val sheenLayer = View(context).apply {
            background = LiquidGlassPillDrawable().apply {
                cornerRadiusPx = radius
                baseFillColor = Color.argb(
                    if (HonorLiquidGlassHelper.isOfficialApiAvailable(context.classLoader)) 62 else 128,
                    Color.red(item.accentColor) / 3 + 22,
                    Color.green(item.accentColor) / 3 + 20,
                    Color.blue(item.accentColor) / 3 + 24
                )
                accentGlowColor = item.accentColor
            }
        }
        glassWrapper.addView(sheenLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            setOnClickListener { callbacks?.onOpenApp(item) }
        }

        if (item is CapsuleItem.Media && expandedMode == ExpandedMode.SINGLE) {
            populateMagicOsMediaCard(card, item)
        } else {
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val icon = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                val art = if (item is CapsuleItem.Media) item.safeArt() else null
                if (art != null) setImageBitmap(art) else setImageDrawable(item.appIcon)
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                    }
                }
                clipToOutline = true
            }
            header.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)))

            val textBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            textBox.addView(TextView(context).apply {
                text = item.title
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            textBox.addView(TextView(context).apply {
                text = item.subtitle
                setTextColor(Color.argb(215, 232, 235, 242))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            header.addView(textBox, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            })
            card.addView(header)

            if (item is CapsuleItem.Navigation) {
                val barDrawable = ChasingLightProgressDrawable().apply {
                    progress = item.progressFraction
                    accentColor = Color.parseColor("#60A5FA")
                    setChasingEnabled(config.chasingLightProgressEnabled)
                }
                activeProgressDrawables.add(barDrawable)
                card.addView(View(context).apply { background = barDrawable },
                    LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(12) }
                )
            }
        }

        glassWrapper.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return glassWrapper
    }

    private fun populateMagicOsMediaCard(card: LinearLayout, item: CapsuleItem.Media) {
        val topRow = FrameLayout(context)
        val titleStack = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val titleTv = TextView(context).apply {
            text = item.title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val subtitleTv = TextView(context).apply {
            text = item.subtitle
            setTextColor(Color.argb(218, 238, 232, 232))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        liveTitleView = titleTv
        liveSubtitleView = subtitleTv
        titleStack.addView(titleTv)
        titleStack.addView(subtitleTv)
        topRow.addView(titleStack, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(38)
            rightMargin = dp(38)
        })

        val outputBtn = controlButton(android.R.drawable.ic_lock_silent_mode_off, 32) {
            runCatching {
                context.startActivity(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }.onFailure {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
        }
        topRow.addView(outputBtn, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.END or Gravity.CENTER_VERTICAL))
        card.addView(topRow)

        val timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val elapsedTv = TextView(context).apply {
            text = formatTime(item.positionMs)
            setTextColor(Color.argb(210, 240, 235, 235))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        val durationTv = TextView(context).apply {
            text = formatTime(item.durationMs)
            setTextColor(Color.argb(210, 240, 235, 235))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        val maxSec = (item.durationMs / 1000L).toInt().coerceAtLeast(1)
        val seekBar = SeekBar(context).apply {
            max = maxSec
            progress = (item.positionMs / 1000L).toInt().coerceIn(0, maxSec)
            isEnabled = item.canSeek
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) elapsedTv.text = formatTime(p * 1000L)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { isUserScrubbing = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isUserScrubbing = false
                    item.onSeek?.invoke((sb?.progress ?: 0) * 1000L)
                }
            })
        }
        liveSeekBar = seekBar
        liveElapsedText = elapsedTv
        liveDurationText = durationTv

        timeRow.addView(elapsedTv)
        timeRow.addView(seekBar, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6)
            marginEnd = dp(6)
        })
        timeRow.addView(durationTv)
        card.addView(timeRow, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val favBtn = controlButton(android.R.drawable.btn_star_big_off, 42) { item.onToggleFavorite?.invoke() }.apply {
            alpha = if (item.isFavorite) 1f else 0.68f
            setColorFilter(if (item.isFavorite) Color.parseColor("#FF5C7C") else Color.WHITE)
        }
        val prevBtn = controlButton(android.R.drawable.ic_media_previous, 46) { item.onPrev?.invoke() }
        val playBtn = controlButton(
            if (item.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, 52
        ) { item.onPlayPause?.invoke() }
        val nextBtn = controlButton(android.R.drawable.ic_media_next, 46) { item.onNext?.invoke() }
        val shuffleBtn = controlButton(android.R.drawable.ic_menu_sort_by_size, 42) { item.onToggleShuffle?.invoke() }.apply {
            alpha = if (item.isShuffleEnabled) 1f else 0.64f
        }
        liveFavoriteBtn = favBtn
        livePlayPauseBtn = playBtn
        liveShuffleBtn = shuffleBtn

        listOf(favBtn, prevBtn, playBtn, nextBtn, shuffleBtn).forEach { btn ->
            controls.addView(btn, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        card.addView(controls, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })
    }

    private fun controlButton(iconRes: Int, sizeDp: Int, onClick: () -> Unit): ImageButton =
        ImageButton(context).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { onClick() }
        }

    private fun clearRefs() {
        activeProgressDrawables.forEach { it.release() }
        activeProgressDrawables.clear()
        blurTransitionAnimator?.cancel()
        liveSeekBar = null
        liveElapsedText = null
        liveDurationText = null
        livePlayPauseBtn = null
        liveTitleView = null
        liveSubtitleView = null
        liveFavoriteBtn = null
        liveShuffleBtn = null
        isUserScrubbing = false
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.ROOT, "%02d:%02d", totalSec / 60L, totalSec % 60L)
    }

    override fun onDetachedFromWindow() {
        clearRefs()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
