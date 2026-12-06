package com.matheustgp.brasillauncher.context

import android.content.Context
import android.content.ContextWrapper
import com.matheustgp.brasillauncher.setting.Settings
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.LauncherPreferences

class LocaleHelper(context: Context) : ContextWrapper(context) {
    companion object {
        fun setLocale(context: Context): ContextWrapper {
            PathManager.initContextConstants(context)
            Settings.refreshSettings()

            LauncherPreferences.loadPreferences()
            return LocaleHelper(context)
        }
    }
}