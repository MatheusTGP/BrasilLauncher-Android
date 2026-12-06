package com.matheustgp.brasillauncher.plugins.driver

import android.content.Context
import android.content.pm.ApplicationInfo
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/** Plugin de driver do FCL: [DriverPlugin.kt](https://github.com/FCL-Team/FoldCraftLauncher/blob/main/FCLauncher/src/main/java/com/tungsten/fclauncher/plugins/DriverPlugin.kt) */
// Esse é aquele Drive Turnip para Vulkan... só tem ele praticamente
object DriverPluginManager {
    private val driverList: MutableList<Driver> = mutableListOf()

    @JvmStatic
    fun getDriverNameList(): List<String> = driverList.map { it.driver }

    private lateinit var currentDriver: Driver

    @JvmStatic
    fun setDriverByName(driverName: String) {
        currentDriver = driverList.find { it.driver == driverName } ?: driverList[0]
    }

    @JvmStatic
    fun getDriver(): Driver = currentDriver

    /** Nome do Turnip do Mesa 26.3 na lista de drivers. */
    const val TURNIP_MODERN = "Turnip (Mesa 26.3)"
    private const val TURNIP_MODERN_LIB = "libvulkan_freedreno_26.so"

    /**
     * Pasta do driver atual, pronta para o código nativo. Para o Turnip novo, copia (só na primeira vez ou quando o
     * app é atualizado) o `libvulkan_freedreno_26.so` como `libvulkan_freedreno.so` e o `liblinkerhook.so` para a
     * pasta dele. Se der errado, volta para a pasta do Turnip padrão.
     */
    @JvmStatic
    fun preparedPath(nativeLibraryDir: String): String {
        val driver = currentDriver
        if (driver.driver != TURNIP_MODERN) return driver.path
        return try {
            val dir = File(driver.path).apply { mkdirs() }
            copyIfChanged(File(nativeLibraryDir, TURNIP_MODERN_LIB), File(dir, "libvulkan_freedreno.so"))
            copyIfChanged(File(nativeLibraryDir, "liblinkerhook.so"), File(dir, "liblinkerhook.so"))
            dir.absolutePath
        } catch (e: Exception) {
            Logging.e("DriverPluginManager", "Could not prepare $TURNIP_MODERN, using the default Turnip", e)
            nativeLibraryDir
        }
    }

    private fun copyIfChanged(src: File, dst: File) {
        if (dst.isFile && dst.length() == src.length() && dst.lastModified() >= src.lastModified()) return
        val tmp = File(dst.parentFile, dst.name + ".tmp")
        src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(dst)) { dst.delete(); if (!tmp.renameTo(dst)) throw java.io.IOException("rename failed: $dst") }
    }

    fun initDriver(context: Context, reset: Boolean) {
        if (reset) driverList.clear()
        driverList.add(Driver("Turnip", context.applicationInfo.nativeLibraryDir))
        // Turnip do Mesa 26.3 (o "Turnip" acima é o do Mesa 24.3 e continua sendo o padrão). O código nativo carrega
        // sempre "libvulkan_freedreno.so" da pasta do driver, então este fica numa pasta própria (veja [preparedPath])
        if (File(context.applicationInfo.nativeLibraryDir, TURNIP_MODERN_LIB).isFile) {
            driverList.add(Driver(TURNIP_MODERN, File(context.filesDir, "drivers/turnip-26.3").absolutePath))
        }
        setDriverByName(AllSettings.driver.getValue())
    }

    fun parsePlugin(info: ApplicationInfo) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            val metaData = info.metaData ?: return
            if (metaData.getBoolean("fclPlugin", false)) {
                val driver = metaData.getString("driver") ?: return
                val nativeLibraryDir = info.nativeLibraryDir
                driverList.add(
                    Driver(
                        driver,
                        nativeLibraryDir
                    )
                )
            }
        }
    }
}