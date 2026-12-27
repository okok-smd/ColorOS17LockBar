package com.port.coloros17lockbar.hook

import com.port.coloros17lockbar.config.ModulePrefs
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * Vector (libxposed API 102) entry point.
 * Routes hooks strictly by target package:
 * - com.android.systemui : Liquid Glass Capsule dock, blur transitions, MagicOS 11 music & notifications
 * - android (system)     : Lightweight system_server glass/blur policy hook (never blocks boot)
 */
class LockBarEntry : XposedModule() {

    private var systemUiInstalled = false
    private var systemServerInstalled = false
    private var anchor: SystemUiAnchor? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        log(android.util.Log.INFO, TAG, "v3.1.0 loaded in process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        when (param.packageName) {
            "com.android.systemui" -> {
                if (!param.isFirstPackage || systemUiInstalled) return
                systemUiInstalled = true

                ModulePrefs.attachRemotePrefs(this) { updated ->
                    anchor?.getController()?.applyConfig(updated)
                }

                val uiAnchor = SystemUiAnchor(this, param.classLoader)
                uiAnchor.install()
                anchor = uiAnchor
                log(android.util.Log.INFO, TAG, "v3.1.0: SystemUI hooks active")
            }
            "android" -> {
                if (systemServerInstalled) return
                systemServerInstalled = true
                installSystemServerGlassHook(param.classLoader)
            }
        }
    }

    private fun installSystemServerGlassHook(classLoader: ClassLoader) {
        // Safely ensures Honor's WindowManager/Blur capability check does not force frosted downgrade
        val candidates = listOf(
            "com.hihonor.uikit.transparency.internal.TransparentModeManager",
            "com.android.server.wm.HwWindowManagerServiceEx"
        )
        for (className in candidates) {
            val clazz = runCatching { Class.forName(className, false, classLoader) }.getOrNull() ?: continue
            log(android.util.Log.INFO, TAG, "v3.1.0: found system_server target $className")
            val m = clazz.declaredMethods.firstOrNull {
                it.name.contains("isSupportLiquid", ignoreCase = true) ||
                    it.name.contains("isSupportBlur", ignoreCase = true)
            } ?: continue
            runCatching {
                m.isAccessible = true
                hook(m).intercept { chain ->
                    val orig = chain.proceed()
                    if (ModulePrefs.current.enabled && ModulePrefs.current.useOfficialLiquidGlass && orig is Boolean) {
                        true
                    } else {
                        orig
                    }
                }
                log(android.util.Log.INFO, TAG, "v3.1.0: hooked ${clazz.simpleName}.${m.name}")
            }
        }
    }

    companion object {
        private const val TAG = "ColorOS17LockBar"
    }
}
