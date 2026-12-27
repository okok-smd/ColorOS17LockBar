package com.port.coloros17lockbar.ui

import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.port.coloros17lockbar.config.LockBarConfig
import com.port.coloros17lockbar.config.LockLayoutMode
import com.port.coloros17lockbar.config.MagicOsMediaMode
import com.port.coloros17lockbar.config.ModulePrefs
import com.port.coloros17lockbar.data.CapsuleItem
import com.port.coloros17lockbar.data.LockScreenStateTracker
import java.lang.ref.WeakReference

class LockBarController(
    private val context: Context,
    private val tracker: LockScreenStateTracker
) : LockScreenStateTracker.Listener,
    FlexibleCapsuleView.Callbacks,
    ExpandedStackOverlay.Callbacks {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var attachedRootRef: WeakReference<ViewGroup>? = null
    private var nativeNotifStackRef: WeakReference<View>? = null
    private var nativeMediaContainerRef: WeakReference<View>? = null

    private var capsuleView: FlexibleCapsuleView? = null
    private var expandedOverlay: ExpandedStackOverlay? = null

    private var currentItems: List<CapsuleItem> = emptyList()
    private var isKeyguardShowing: Boolean = false
    private var isDozing: Boolean = false
    private var isExpanded: Boolean = false
    private var config: LockBarConfig = ModulePrefs.current

    fun attachToRoot(root: ViewGroup, notificationStack: View?, nativeMediaContainer: View?) {
        mainHandler.post {
            if (attachedRootRef?.get() === root && capsuleView != null) {
                if (notificationStack != null) nativeNotifStackRef = WeakReference(notificationStack)
                if (nativeMediaContainer != null) nativeMediaContainerRef = WeakReference(nativeMediaContainer)
                syncVisibility()
                return@post
            }
            detach()
            attachedRootRef = WeakReference(root)
            nativeNotifStackRef = notificationStack?.let { WeakReference(it) }
            nativeMediaContainerRef = nativeMediaContainer?.let { WeakReference(it) }

            val overlay = ExpandedStackOverlay(context).apply { callbacks = this@LockBarController }
            val capsule = FlexibleCapsuleView(context).apply {
                callbacks = this@LockBarController
                visibility = View.GONE
            }

            root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(capsule, buildCapsuleLayoutParams(config))

            expandedOverlay = overlay
            capsuleView = capsule
            capsule.applyConfig(config)

            tracker.addListener(this)
            tracker.startMediaObserver()
            syncVisibility()
        }
    }

    fun updateNativeViews(notificationStack: View?, nativeMediaContainer: View?) {
        mainHandler.post {
            if (notificationStack != null) nativeNotifStackRef = WeakReference(notificationStack)
            if (nativeMediaContainer != null) nativeMediaContainerRef = WeakReference(nativeMediaContainer)
            syncVisibility()
        }
    }

    fun applyConfig(newConfig: LockBarConfig) {
        mainHandler.post {
            config = newConfig
            capsuleView?.let { cap ->
                cap.layoutParams = buildCapsuleLayoutParams(newConfig)
                cap.applyConfig(newConfig)
            }
            syncVisibility()
        }
    }

    fun setKeyguardShowing(showing: Boolean) {
        mainHandler.post {
            if (isKeyguardShowing == showing) return@post
            isKeyguardShowing = showing
            if (!showing && isExpanded) {
                isExpanded = false
                expandedOverlay?.collapse()
            }
            syncVisibility()
        }
    }

    fun setDozing(dozing: Boolean) {
        mainHandler.post {
            if (isDozing == dozing) return@post
            isDozing = dozing
            syncVisibility()
        }
    }

    fun detach() {
        restoreNativeViews()
        tracker.removeListener(this)
        tracker.stopMediaObserver()
        capsuleView?.let { v -> (v.parent as? ViewGroup)?.removeView(v) }
        expandedOverlay?.let { v -> (v.parent as? ViewGroup)?.removeView(v) }
        capsuleView = null
        expandedOverlay = null
        attachedRootRef = null
    }

    override fun onItemsChanged(items: List<CapsuleItem>) {
        currentItems = items
        capsuleView?.setItems(items)
        if (isExpanded) expandedOverlay?.updateLiveItems(items)
        syncVisibility()
    }

    override fun onExpandRequested(activeItem: CapsuleItem) {
        if (activeItem is CapsuleItem.Media && config.magicOsMediaMode == MagicOsMediaMode.COEXIST_WITH_NATIVE) {
            nativeMediaContainerRef?.get()?.let {
                it.alpha = 1f
                it.visibility = View.VISIBLE
            }
            return
        }
        isExpanded = true
        expandedOverlay?.showSingle(activeItem, currentItems, config)
        capsuleView?.animate()?.alpha(0.32f)?.setDuration(200L)?.start()
    }

    override fun onStackFanRequested() {
        if (currentItems.isEmpty()) return
        isExpanded = true
        expandedOverlay?.showStack(currentItems, config)
        capsuleView?.animate()?.alpha(0.32f)?.setDuration(200L)?.start()
    }

    override fun onActiveItemChanged(item: CapsuleItem) = Unit

    override fun onOpenItemApp(item: CapsuleItem) {
        runCatching { (item.contentIntent as PendingIntent?)?.send() }
    }

    override fun onCollapseRequested() {
        isExpanded = false
        expandedOverlay?.collapse {
            capsuleView?.animate()?.alpha(1f)?.setDuration(180L)?.start()
            syncVisibility()
        }
    }

    override fun onOpenApp(item: CapsuleItem) = onOpenItemApp(item)

    private fun restoreNativeViews() {
        nativeNotifStackRef?.get()?.let { it.alpha = 1f; it.visibility = View.VISIBLE }
        nativeMediaContainerRef?.get()?.let { it.alpha = 1f; it.visibility = View.VISIBLE }
    }

    private fun syncVisibility() {
        val visibleItems = if (config.magicOsMediaMode == MagicOsMediaMode.COEXIST_WITH_NATIVE) {
            currentItems.filterNot { it is CapsuleItem.Media }
        } else {
            currentItems
        }

        val showCapsule = config.enabled &&
            isKeyguardShowing &&
            (!isDozing || !config.hideOnAod) &&
            config.layoutMode != LockLayoutMode.LIST &&
            visibleItems.isNotEmpty()

        capsuleView?.visibility = if (showCapsule) View.VISIBLE else View.GONE
        if (showCapsule) {
            capsuleView?.alpha = if (isDozing) 0.55f else if (isExpanded) 0.32f else 1f
        }

        val shouldCollapseNotifStack = config.enabled && isKeyguardShowing && config.layoutMode == LockLayoutMode.CAPSULE
        nativeNotifStackRef?.get()?.let { stack ->
            stack.alpha = if (shouldCollapseNotifStack) 0f else 1f
            stack.visibility = if (shouldCollapseNotifStack) View.INVISIBLE else View.VISIBLE
        }

        val shouldCollapseNativeMedia = config.enabled &&
            isKeyguardShowing &&
            config.layoutMode == LockLayoutMode.CAPSULE &&
            config.magicOsMediaMode == MagicOsMediaMode.COLLAPSE_TO_CAPSULE &&
            !isExpanded

        nativeMediaContainerRef?.get()?.let { media ->
            media.alpha = if (shouldCollapseNativeMedia) 0f else 1f
            media.visibility = if (shouldCollapseNativeMedia) View.INVISIBLE else View.VISIBLE
        }
    }

    private fun buildCapsuleLayoutParams(cfg: LockBarConfig): FrameLayout.LayoutParams {
        val side = dp(cfg.sideMarginDp)
        val totalBottom = dp(cfg.bottomMarginDp + cfg.udfpsClearanceDp)
        return FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(cfg.capsuleHeightDp),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            leftMargin = side
            rightMargin = side
            bottomMargin = totalBottom
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()
}
