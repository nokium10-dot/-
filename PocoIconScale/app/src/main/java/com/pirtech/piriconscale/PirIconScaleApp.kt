package com.pirtech.piriconscale

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class PirIconScaleApp : Application(), XposedServiceHelper.OnServiceListener {
    companion object {
        lateinit var instance: PirIconScaleApp
            private set
        @Volatile var moduleService: XposedService? = null
            private set

        const val PREFS_NAME = "com.pirtech.piriconscale_preferences"
        const val KEY_ENABLED = "enabled"
        const val KEY_PERCENT = "icon_scale_percent"
        const val DEFAULT_PERCENT = 120
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        moduleService = service
        syncLocalToRemote()
    }

    override fun onServiceDied(service: XposedService) {
        if (moduleService === service) moduleService = null
    }

    fun localPreferences(): SharedPreferences =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun remotePreferences(): SharedPreferences? = try {
        moduleService?.getRemotePreferences(PREFS_NAME)
    } catch (_: Throwable) { null }

    private fun syncLocalToRemote() {
        val remote = remotePreferences() ?: return
        try {
            val editor = remote.edit()
            for ((key, value) in localPreferences().all) {
                if (remote.contains(key)) continue
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            editor.commit()
        } catch (_: Throwable) { }
    }
}
