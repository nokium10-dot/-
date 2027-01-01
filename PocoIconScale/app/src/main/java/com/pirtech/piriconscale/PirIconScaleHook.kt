package com.pirtech.piriconscale

import android.app.Application
import android.app.Instrumentation
import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * POCO Launcher 8.0.x only.
 * The uploaded 8.01.03.346 APK contains a native Rust/Flutter icon-size pipeline
 * (icon_size_scale / set_icon_scale / IconSizeProvider). This module modifies only
 * that exact preference key; it does not hook widget or folder sizing APIs.
 */
class PirIconScaleHook : XposedModule() {
    companion object {
        private const val TAG = "PirIconScale"
        private const val TARGET = "com.mi.android.globallauncher"
        private const val SCALE_KEY = "icon_size_scale"
    }

    private var prefs: SharedPreferences? = null
    private val hooksInstalled = AtomicBoolean(false)
    private val firstHitLogged = AtomicBoolean(false)

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        super.onModuleLoaded(param)
        prefs = try {
            getRemotePreferences(PirIconScaleApp.PREFS_NAME)
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "Cannot read module preferences: $t")
            null
        }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        super.onPackageLoaded(param)
        if (!param.isFirstPackage || param.packageName != TARGET) return

        try {
            val entry = Instrumentation::class.java.getDeclaredMethod(
                "callApplicationOnCreate",
                Application::class.java
            )
            hook(entry).intercept { chain ->
                val app = chain.args.getOrNull(0) as? Application
                if (app?.packageName == TARGET && !hooksInstalled.get()) {
                    val version = try {
                        @Suppress("DEPRECATION")
                        app.packageManager.getPackageInfo(TARGET, 0).versionName ?: ""
                    } catch (_: Throwable) { "" }

                    if (isSupportedVersion(version)) {
                        installPreferenceHooks()
                    } else {
                        log(Log.WARN, TAG, "Unsupported POCO Launcher version '$version'; expected 8.0.x")
                    }
                }
                chain.proceed()
            }
            log(Log.INFO, TAG, "Waiting for POCO Launcher 8.0.x Application.onCreate")
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "Cannot install launcher startup hook: $t")
        }
    }

    private fun isSupportedVersion(version: String): Boolean =
        version.startsWith("RELEASE-8.0") || version.startsWith("8.0")

    private fun enabled(): Boolean = try {
        prefs?.getBoolean(PirIconScaleApp.KEY_ENABLED, true) ?: true
    } catch (_: Throwable) { true }

    private fun scalePercent(): Int = try {
        (prefs?.getInt(PirIconScaleApp.KEY_PERCENT, PirIconScaleApp.DEFAULT_PERCENT)
            ?: PirIconScaleApp.DEFAULT_PERCENT).coerceIn(100, 150)
    } catch (_: Throwable) { PirIconScaleApp.DEFAULT_PERCENT }

    private fun scaleFactor(): Float = scalePercent() / 100f

    private fun isScaleKey(key: String): Boolean {
        val normalized = key.removePrefix("flutter.").lowercase(Locale.ROOT)
        return normalized == SCALE_KEY
    }

    private fun logFirstHit(method: String, key: String) {
        if (firstHitLogged.compareAndSet(false, true)) {
            log(Log.INFO, TAG, "Icon scale preference intercepted through $method (key=$key), scale=${scalePercent()}%")
        }
    }

    private fun installPreferenceHooks() {
        if (hooksInstalled.get()) return
        try {
            val impl = Class.forName("android.app.SharedPreferencesImpl")
            var installed = 0

            installed += hookAccessor(
                impl, "getFloat",
                arrayOf(String::class.java, Float::class.javaPrimitiveType!!), "float"
            )
            installed += hookAccessor(
                impl, "getString",
                arrayOf(String::class.java, String::class.java), "string"
            )
            installed += hookAccessor(
                impl, "getInt",
                arrayOf(String::class.java, Int::class.javaPrimitiveType!!), "int"
            )
            installed += hookAccessor(
                impl, "getLong",
                arrayOf(String::class.java, Long::class.javaPrimitiveType!!), "long"
            )

            try {
                val getAll = impl.getDeclaredMethod("getAll")
                hook(getAll).intercept { chain ->
                    val original = chain.proceed()
                    if (!enabled()) {
                        original
                    } else {
                        val map = original as? Map<*, *>
                        if (map == null) {
                            original
                        } else {
                            val copy = LinkedHashMap<String, Any?>()
                            for ((key, value) in map) {
                                if (key is String) copy[key] = value
                            }
                            val matching = copy.keys.filter(::isScaleKey)
                            if (matching.isEmpty()) {
                                copy["flutter.icon_size_scale"] = scaleFactor()
                                copy[SCALE_KEY] = scaleFactor()
                            } else {
                                for (key in matching) copy[key] = valueForStoredType(copy[key])
                            }
                            logFirstHit("getAll", matching.firstOrNull() ?: "flutter.$SCALE_KEY")
                            copy
                        }
                    }
                }
                installed++
            } catch (t: Throwable) {
                log(Log.WARN, TAG, "SharedPreferencesImpl#getAll unavailable: $t")
            }

            hooksInstalled.set(installed > 0)
            log(
                if (installed > 0) Log.INFO else Log.ERROR,
                TAG,
                "Installed $installed SharedPreferences hooks for $TARGET"
            )
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "Could not locate SharedPreferencesImpl: $t")
        }
    }

    private fun hookAccessor(
        impl: Class<*>,
        name: String,
        parameters: Array<Class<*>>,
        kind: String
    ): Int = try {
        val method: Method = impl.getDeclaredMethod(name, *parameters)
        hook(method).intercept { chain ->
            val key = chain.args.getOrNull(0) as? String
            if (enabled() && key != null && isScaleKey(key)) {
                logFirstHit(name, key)
                when (kind) {
                    "float" -> scaleFactor()
                    "string" -> String.format(Locale.US, "%.2f", scaleFactor())
                    "int" -> scalePercent()
                    "long" -> scalePercent().toLong()
                    else -> chain.proceed()
                }
            } else {
                chain.proceed()
            }
        }
        1
    } catch (t: Throwable) {
        log(Log.WARN, TAG, "SharedPreferencesImpl#$name unavailable: $t")
        0
    }

    private fun valueForStoredType(oldValue: Any?): Any = when (oldValue) {
        is String -> String.format(Locale.US, "%.2f", scaleFactor())
        is Double -> scaleFactor().toDouble()
        is Float -> scaleFactor()
        is Int -> scalePercent()
        is Long -> scalePercent().toLong()
        else -> scaleFactor()
    }
}
