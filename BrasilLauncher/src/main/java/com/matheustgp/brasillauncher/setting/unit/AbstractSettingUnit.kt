package com.matheustgp.brasillauncher.setting.unit

import androidx.annotation.CheckResult
import com.matheustgp.brasillauncher.setting.Settings

abstract class AbstractSettingUnit<V>(
    val key: String,
    val defaultValue: V
) {
    abstract fun getValue(): V

    @CheckResult
    fun put(value: V): Settings.Manager.SettingBuilder = Settings.Manager.put(key, value!!)

    fun reset() {
        Settings.Manager.put(key, defaultValue!!).save()
    }
}