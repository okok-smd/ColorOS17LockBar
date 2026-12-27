package com.port.coloros17lockbar.ui

import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.lang.reflect.Proxy

/**
 * Direct integration with Honor MagicOS 11's OFFICIAL Liquid Glass API:
 *   https://developer.honor.com/cn/docs/translucent/reference/api-reference
 *
 * Package: com.hihonor.uikit.transparency.api.*
 * - HnVisualEffectLayout : FrameLayout container that renders REAL hardware refraction/blur behind child views
 * - HnGlassEffect        : HnMaterialType.LIQUID_GLASS, HnSceneType.IMMERSIVE, HnWidgetSize.BIG/SMALL, interactive
 * - HnGradientBlurEffect : HnBlurGradientBlurDirection.BOTTOM_TO_TOP / TOP_TO_BOTTOM
 * - IColorChangedReceiver: Adaptive foreground contrast based on real sampled wallpaper luminance
 *
 * Automatically falls back to Android 12+ cross-layer BackgroundBlurDrawable (from ViewRootImpl)
 * so text & icons INSIDE the container ALWAYS remain razor-sharp while everything BEHIND it blurs!
 */
object HonorLiquidGlassHelper {

    private const val PKG = "com.hihonor.uikit.transparency.api"

    @Volatile
    private var availabilityChecked = false

    @Volatile
    private var officialApiAvailable = false

    fun isOfficialApiAvailable(classLoader: ClassLoader? = null): Boolean {
        if (availabilityChecked) return officialApiAvailable
        availabilityChecked = true
        officialApiAvailable = findClass("$PKG.HnVisualEffectLayout", classLoader) != null &&
            findClass("$PKG.HnGlassEffect", classLoader) != null &&
            findClass("$PKG.HnMaterialType", classLoader) != null
        return officialApiAvailable
    }

    /**
     * Creates a native HnVisualEffectLayout configured with HnMaterialType.LIQUID_GLASS
     * when running on MagicOS 11. Returns a standard FrameLayout fallback otherwise.
     */
    fun createLiquidGlassContainer(
        context: Context,
        cornerRadiusPx: Float,
        isBigSurface: Boolean,
        transparencyLevel: Float = -1f,
        followSystemSettings: Boolean = true,
        interactive: Boolean = true,
        systemUiClassLoader: ClassLoader? = context.classLoader,
        onAdaptiveContrastChanged: ((isDarkBg: Boolean) -> Unit)? = null
    ): FrameLayout {
        val layoutClass = findClass("$PKG.HnVisualEffectLayout", systemUiClassLoader)
        if (layoutClass != null) {
            val container = runCatching {
                val ctor = layoutClass.getConstructor(Context::class.java)
                ctor.newInstance(context) as FrameLayout
            }.getOrNull()

            if (container != null) {
                applyOfficialGlassEffect(
                    container = container,
                    cornerRadiusPx = cornerRadiusPx,
                    isBigSurface = isBigSurface,
                    transparencyLevel = transparencyLevel,
                    followSystemSettings = followSystemSettings,
                    interactive = interactive,
                    classLoader = systemUiClassLoader,
                    onAdaptiveContrastChanged = onAdaptiveContrastChanged
                )
                return container
            }
        }
        return FrameLayout(context)
    }

    /**
     * Applies or updates HnGlassEffect (LIQUID_GLASS + IMMERSIVE) on an existing HnVisualEffectLayout.
     */
    fun applyOfficialGlassEffect(
        container: ViewGroup,
        cornerRadiusPx: Float,
        isBigSurface: Boolean,
        transparencyLevel: Float = -1f,
        followSystemSettings: Boolean = true,
        interactive: Boolean = true,
        classLoader: ClassLoader? = container.context.classLoader,
        onAdaptiveContrastChanged: ((isDarkBg: Boolean) -> Unit)? = null
    ): Boolean {
        return runCatching {
            val materialEnum = findClass("$PKG.HnMaterialType", classLoader) ?: return false
            val sceneEnum = findClass("$PKG.HnSceneType", classLoader) ?: return false
            val sizeEnum = findClass("$PKG.HnWidgetSize", classLoader)
            val glassClass = findClass("$PKG.HnGlassEffect", classLoader) ?: return false
            val effectBase = findClass("$PKG.HnVisualEffect", classLoader) ?: return false

            val liquidGlass = enumValue(materialEnum, "LIQUID_GLASS")
            val immersive = enumValue(sceneEnum, "IMMERSIVE")

            val effect = glassClass
                .getConstructor(materialEnum, sceneEnum)
                .newInstance(liquidGlass, immersive)

            // Match MagicOS 11 Display > Transparency settings when enabled
            effectBase.getMethod("setFollowSystemSettings", Boolean::class.javaPrimitiveType!!)
                .invoke(effect, followSystemSettings)
            effectBase.getMethod("setAdaptToBackground", Boolean::class.javaPrimitiveType!!)
                .invoke(effect, true)
            effectBase.getMethod("setRadius", Int::class.javaPrimitiveType!!)
                .invoke(effect, cornerRadiusPx.toInt())

            if (sizeEnum != null) {
                val sizeVal = enumValue(sizeEnum, if (isBigSurface) "BIG" else "SMALL")
                glassClass.getMethod("setWidgetSize", sizeEnum).invoke(effect, sizeVal)
            }
            glassClass.getMethod("setInteractive", Boolean::class.javaPrimitiveType!!)
                .invoke(effect, interactive)
            glassClass.getMethod("setTransparencyLevel", Float::class.javaPrimitiveType!!)
                .invoke(effect, transparencyLevel)

            // Register IColorChangedReceiver for live light/dark adaptive text luminance
            if (onAdaptiveContrastChanged != null) {
                val receiverIf = findClass("$PKG.IColorChangedReceiver", classLoader)
                if (receiverIf != null) {
                    val proxy = Proxy.newProxyInstance(
                        receiverIf.classLoader,
                        arrayOf(receiverIf)
                    ) { _, method, args ->
                        if (method.name == "colorChanged" && args != null && args.size >= 3) {
                            val isDarkMode = args[2] as? Boolean ?: true
                            container.post { onAdaptiveContrastChanged(isDarkMode) }
                        }
                        null
                    }
                    effectBase.getMethod("addColorChangedReceiver", receiverIf).invoke(effect, proxy)
                }
            }

            val cls = container.javaClass
            cls.getMethod("setVisualEffect", effectBase).invoke(container, effect)
            cls.getMethod("setCornerRadiusWithClipChildren", Float::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)
                .invoke(container, cornerRadiusPx, true)
            cls.getMethod("setBound", RectF::class.java).invoke(container, null)
            true
        }.getOrDefault(false)
    }

    /**
     * Applies Honor's official HnGradientBlurEffect (progressive blur from bottom or top edge).
     */
    fun applyGradientBlurOverlay(
        container: ViewGroup,
        fromBottom: Boolean = true,
        classLoader: ClassLoader? = container.context.classLoader
    ): Boolean {
        return runCatching {
            val dirEnum = findClass("$PKG.HnBlurGradientBlurDirection", classLoader) ?: return false
            val gradClass = findClass("$PKG.HnGradientBlurEffect", classLoader) ?: return false
            val effectBase = findClass("$PKG.HnVisualEffect", classLoader) ?: return false
            val dirVal = enumValue(dirEnum, if (fromBottom) "BOTTOM_TO_TOP" else "TOP_TO_BOTTOM")
            val effect = gradClass.getConstructor(dirEnum).newInstance(dirVal)
            effectBase.getMethod("setAdaptToBackground", Boolean::class.javaPrimitiveType!!).invoke(effect, true)
            container.javaClass.getMethod("setVisualEffect", effectBase).invoke(container, effect)
            true
        }.getOrDefault(false)
    }

    /**
     * Fallback real backdrop blur (Android 12+ ViewRootImpl.createBackgroundBlurDrawable).
     * Blurs pixels BEHIND the view — child text and icons remain 100% razor-sharp!
     */
    fun createBackgroundBlurDrawable(view: View, blurRadiusPx: Int, cornerRadiusPx: Float, tintColor: Int): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            val getViewRoot = View::class.java.getMethod("getViewRootImpl")
            val viewRoot = getViewRoot.invoke(view) ?: return null
            val createDrawable = viewRoot.javaClass.getMethod("createBackgroundBlurDrawable")
            val drawable = createDrawable.invoke(viewRoot) as? Drawable ?: return null
            val cls = drawable.javaClass
            cls.getMethod("setBlurRadius", Int::class.javaPrimitiveType!!).invoke(drawable, blurRadiusPx)
            cls.getMethod("setCornerRadius", Float::class.javaPrimitiveType!!).invoke(drawable, cornerRadiusPx)
            cls.getMethod("setColor", Int::class.javaPrimitiveType!!).invoke(drawable, tintColor)
            drawable
        }.getOrNull()
    }

    fun updateBackgroundBlurRadius(drawable: Drawable?, blurRadiusPx: Int, tintColor: Int = Color.TRANSPARENT) {
        if (drawable == null) return
        runCatching {
            val cls = drawable.javaClass
            cls.getMethod("setBlurRadius", Int::class.javaPrimitiveType!!).invoke(drawable, blurRadiusPx.coerceAtLeast(0))
            if (tintColor != Color.TRANSPARENT) {
                cls.getMethod("setColor", Int::class.javaPrimitiveType!!).invoke(drawable, tintColor)
            }
        }
    }

    private fun enumValue(enumClass: Class<*>, name: String): Any =
        enumClass.getField(name).get(null)!!

    private fun findClass(name: String, loader: ClassLoader?): Class<*>? =
        runCatching { Class.forName(name, false, loader ?: HonorLiquidGlassHelper::class.java.classLoader) }.getOrNull()
            ?: runCatching { Class.forName(name) }.getOrNull()
}
