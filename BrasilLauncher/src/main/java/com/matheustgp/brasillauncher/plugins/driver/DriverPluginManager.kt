package com.matheustgp.brasillauncher.plugins.driver

import android.content.Context
import android.content.pm.ApplicationInfo
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/** Plugin de driver do FCL: [DriverPlugin.kt](https://github.com/FCL-Team/FoldCraftLauncher/blob/main/FCLauncher/src/main/java/com/tungsten/fclauncher/plugins/DriverPlugin.kt) */
// Drivers Vulkan do launcher: Turnip (Adreno), PanVK (Mali) e os de plugin
object DriverPluginManager {
    private val driverList: MutableList<Driver> = mutableListOf()

    @JvmStatic
    fun getDriverNameList(): List<String> = driverList.map { it.driver }

    /**
     * Drivers para mostrar na escolha (Configurações e instância). O Turnip só funciona em GPU Adreno e o PanVK só em
     * Mali suportada (o código nativo nem os carrega em outra GPU), então cada um só aparece na sua GPU: antes o
     * Turnip aparecia num Mali e parecia que estava em uso. Num Mali com PanVK aparece também "Driver do sistema",
     * para dar para voltar ao driver de fábrica. Drivers de plugin aparecem sempre.
     */
    @JvmStatic
    fun getSelectableDriverNameList(): List<String> {
        val adreno = isAdrenoDevice()
        val mali = !adreno && driverList.any { it.driver == PANVK } && MaliGpu.isPanVKSupported
        return driverList.filter {
            when {
                it.driver.startsWith("Turnip") -> adreno
                it.driver == PANVK || it.driver == SYSTEM_DRIVER -> mali
                else -> true
            }
        }.map { it.driver }
    }

    /** Aparelho com Snapdragon (GPU Adreno). */
    @JvmStatic
    fun isAdrenoDevice(): Boolean {
        if (android.os.Build.HARDWARE.equals("qcom", ignoreCase = true)) return true
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val soc = android.os.Build.SOC_MANUFACTURER
            if (soc.equals("QTI", ignoreCase = true) || soc.contains("Qualcomm", ignoreCase = true)) return true
        }
        return android.os.Build.BOARD.startsWith("msm", ignoreCase = true) || android.os.Build.BOARD.startsWith("sdm", ignoreCase = true)
    }

    private lateinit var currentDriver: Driver

    @JvmStatic
    fun setDriverByName(driverName: String) {
        currentDriver = driverList.find { it.driver == driverName } ?: driverList[0]
    }

    @JvmStatic
    fun getDriver(): Driver = currentDriver

    /** PanVK (Mesa 26.3, panvk-kbase-android 26.3.1): driver Vulkan para GPU Mali, fala direto com /dev/mali0. */
    const val PANVK = "PanVK (Mali)"
    private const val PANVK_LIB = "libvulkan_panfrost.so"

    /** Driver Vulkan de fábrica do aparelho (o launcher não carrega nenhum driver próprio). Nome na tela: [displayName]. */
    const val SYSTEM_DRIVER = "System"

    /** Nome para mostrar na tela (o "System" é traduzido). */
    @JvmStatic
    fun displayName(driverName: String): String =
        if (driverName == SYSTEM_DRIVER) AppStrings.get(R.string.bl_driver_do_sistema) else driverName

    /** Nome do .so que o código nativo deve abrir na pasta do driver atual ("" = driver do sistema). */
    @JvmStatic
    fun currentVkLib(): String = currentDriver.vkLib

    /** GPU que o driver atual exige: "adreno" ou "mali". */
    @JvmStatic
    fun currentGpu(): String = currentDriver.gpu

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
        // PanVK para Mali: fica na própria pasta de bibliotecas do app, junto do liblinkerhook (só arm64)
        if (File(context.applicationInfo.nativeLibraryDir, PANVK_LIB).isFile) {
            driverList.add(Driver(PANVK, context.applicationInfo.nativeLibraryDir, PANVK_LIB, "mali"))
            driverList.add(Driver(SYSTEM_DRIVER, context.applicationInfo.nativeLibraryDir, ""))
            // Fora do Adreno o Turnip (o padrão salvo) nunca é carregado: mostrar o que de fato roda, o do sistema
            if (!isAdrenoDevice() && AllSettings.driver.getValue().startsWith("Turnip")) {
                AllSettings.driver.put(SYSTEM_DRIVER).save()
            }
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