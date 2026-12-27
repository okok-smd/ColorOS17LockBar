package com.port.coloros17lockbar.hook

import android.content.Context
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import com.port.coloros17lockbar.data.LockScreenStateTracker
import com.port.coloros17lockbar.ui.LockBarController
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

class SystemUiAnchor(
    private val module: XposedModule,
    private val classLoader: ClassLoader
) {
    private var controller: LockBarController? = null
    private var tracker: LockScreenStateTracker? = null

    fun install() {
        hookShadeWindowView()
        hookStatusBarStateController()
        hookKeyguardStateController()
        hookNotificationListener()
    }

    private fun ensureController(context: Context): LockBarController {
        controller?.let { return it }
        val appCtx = context.applicationContext ?: context
        val tr = LockScreenStateTracker(appCtx)
        val ctrl = LockBarController(appCtx, tr)
        tracker = tr
        controller = ctrl
        return ctrl
    }

    private fun hookShadeWindowView() {
        val candidates = listOf(
            "com.android.systemui.shade.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowView"
        )
        val target = candidates.firstNotNullOfOrNull { findClassOrNull(it) } ?: run {
            module.log(android.util.Log.WARN, "ColorOS17LockBar", "NotificationShadeWindowView not found")
            return
        }

        findMethodOrNull(target, "onAttachedToWindow")?.let { onAttached ->
            module.hook(onAttached).intercept { chain ->
                val result = chain.proceed()
                val root = chain.thisObject as? ViewGroup
                if (root != null) {
                    val stackView = findViewByClassSuffix(root, "NotificationStackScrollLayout")
                    val mediaView = findNativeMediaContainer(root)
                    ensureController(root.context).attachToRoot(root, stackView, mediaView)
                    root.postDelayed({
                        val s = findViewByClassSuffix(root, "NotificationStackScrollLayout")
                        val m = findNativeMediaContainer(root)
                        controller?.updateNativeViews(s, m)
                    }, 1200L)
                }
                result
            }
        }

        findMethodOrNull(target, "onDetachedFromWindow")?.let { onDetached ->
            module.hook(onDetached).intercept { chain ->
                controller?.detach()
                chain.proceed()
            }
        }
    }

    private fun hookStatusBarStateController() {
        val target = findClassOrNull("com.android.systemui.statusbar.StatusBarStateControllerImpl") ?: return
        findMethodOrNull(target, "setState", Int::class.javaPrimitiveType!!)?.let { m ->
            module.hook(m).intercept { chain ->
                val state = chain.args.getOrNull(0) as? Int ?: 0
                val res = chain.proceed()
                controller?.setKeyguardShowing(state == 1)
                res
            }
        }
        findMethodOrNull(target, "setIsDozing", Boolean::class.javaPrimitiveType!!)?.let { m ->
            module.hook(m).intercept { chain ->
                val dozing = chain.args.getOrNull(0) as? Boolean ?: false
                val res = chain.proceed()
                controller?.setDozing(dozing)
                res
            }
        }
    }

    private fun hookKeyguardStateController() {
        val target = findClassOrNull("com.android.systemui.statusbar.policy.KeyguardStateControllerImpl") ?: return
        findMethodOrNull(target, "notifyKeyguardState", Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)?.let { m ->
            module.hook(m).intercept { chain ->
                val showing = chain.args.getOrNull(0) as? Boolean ?: false
                val res = chain.proceed()
                controller?.setKeyguardShowing(showing)
                res
            }
        }
    }

    private fun hookNotificationListener() {
        val target = findClassOrNull("com.android.systemui.statusbar.NotificationListener") ?: return
        val rankingMap = findClassOrNull("android.service.notification.NotificationListenerService\$RankingMap") ?: return

        findMethodOrNull(target, "onNotificationPosted", StatusBarNotification::class.java, rankingMap)?.let { m ->
            module.hook(m).intercept { chain ->
                val sbn = chain.args.getOrNull(0) as? StatusBarNotification
                val res = chain.proceed()
                if (sbn != null) tracker?.onNotificationPosted(sbn)
                res
            }
        }

        findMethodOrNull(target, "onNotificationRemoved", StatusBarNotification::class.java, rankingMap)?.let { m ->
            module.hook(m).intercept { chain ->
                val sbn = chain.args.getOrNull(0) as? StatusBarNotification
                val res = chain.proceed()
                if (sbn != null) tracker?.onNotificationRemoved(sbn.key, sbn.packageName)
                res
            }
        }
    }

    private fun findNativeMediaContainer(root: ViewGroup): View? {
        val suffixes = listOf(
            "HwKeyguardMediaContainer",
            "KeyguardMediaView",
            "MediaCarouselScrollHandler",
            "MediaHost",
            "HonorMusicPanel"
        )
        for (suffix in suffixes) {
            val found = findViewByClassSuffix(root, suffix)
            if (found != null) return found
        }
        return null
    }

    private fun findViewByClassSuffix(root: ViewGroup, suffix: String): View? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child.javaClass.name.contains(suffix, ignoreCase = true)) return child
            if (child is ViewGroup) {
                val found = findViewByClassSuffix(child, suffix)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findClassOrNull(name: String): Class<*>? =
        runCatching { Class.forName(name, false, classLoader) }.getOrNull()

    private fun findMethodOrNull(clazz: Class<*>, name: String, vararg params: Class<*>): Method? =
        runCatching { clazz.getDeclaredMethod(name, *params).apply { isAccessible = true } }.getOrNull()

    fun getController(): LockBarController? = controller
}
