/*
 * BrasilLauncher - A Minecraft: Java Edition Launcher for Android
 * Copyright (C) 2026  MatheusTGP
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.matheustgp.brasillauncher.game.optimizer

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.plugins.driver.MaliGpu
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import net.kdt.pojavlaunch.Architecture
import java.io.File

/** Perfis do otimizador, do mais fraco ao mais forte (a ordem importa: o perfil final é o menor dos limites). */
enum class DeviceTier(val labelRes: Int) {
    LOW(R.string.bl_otimizador_perfil_fraco),
    MEDIUM(R.string.bl_otimizador_perfil_medio),
    HIGH(R.string.bl_otimizador_perfil_forte),
    VERY_HIGH(R.string.bl_otimizador_perfil_muito_forte);

    val label: String get() = AppStrings.get(labelRes)
}

/**
 * O que o otimizador sabe do aparelho. Lido uma vez por execução do app ([DeviceProfile.get]); o GL_RENDERER vem do
 * [MaliGpu.renderer] (contexto EGL de 1x1 criado uma vez só).
 */
class DeviceProfile(
    val gpuRenderer: String?,
    val gpuTier: DeviceTier?,
    val vulkanVersion: String?,
    val glesVersion: String,
    val totalRamMb: Int,
    val lowRamDevice: Boolean,
    val cpuCores: Int,
    val cpuMaxMhz: Int,
    val sdk: Int,
    val is32Bit: Boolean,
    val maxRefreshRate: Int,
    val tier: DeviceTier
) {
    val gpuVendor: GpuVendor = GpuVendor.of(gpuRenderer)

    /** Linha curta para a tela: "Adreno (TM) 618 · 5,6 GB · 8 núcleos até 2,3 GHz · 120 Hz" */
    fun summary(): String = buildList {
        add(gpuRenderer ?: AppStrings.get(R.string.bl_otimizador_gpu_desconhecida))
        add(String.format(java.util.Locale.getDefault(), "%.1f GB", totalRamMb / 1024f))
        if (cpuMaxMhz > 0) add(AppStrings.get(R.string.bl_otimizador_cpu, cpuCores, String.format(java.util.Locale.getDefault(), "%.1f", cpuMaxMhz / 1000f)))
        else add(AppStrings.get(R.string.bl_otimizador_cpu_sem_freq, cpuCores))
        add("$maxRefreshRate Hz")
        vulkanVersion?.let { add("Vulkan $it") }
        add("GLES $glesVersion")
    }.joinToString(" · ")

    enum class GpuVendor {
        ADRENO, MALI, POWERVR, XCLIPSE, OTHER;

        companion object {
            fun of(renderer: String?): GpuVendor {
                val r = renderer?.lowercase() ?: return OTHER
                return when {
                    "adreno" in r -> ADRENO
                    "mali" in r || "immortalis" in r -> MALI
                    "powervr" in r || "img " in r || r.startsWith("img") -> POWERVR
                    "xclipse" in r -> XCLIPSE
                    else -> OTHER
                }
            }
        }
    }

    companion object {
        @Volatile
        private var cached: DeviceProfile? = null

        @JvmStatic
        fun get(context: Context): DeviceProfile = cached ?: synchronized(this) {
            cached ?: detect(context.applicationContext).also {
                cached = it
                Logging.i("Optimizer", "Device: ${it.summary()} -> GPU ${it.gpuTier ?: "?"}, profile ${it.tier}")
            }
        }

        private fun detect(context: Context): DeviceProfile {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val totalMb = (mem.totalMem / 1048576L).toInt()
            val renderer = runCatching { MaliGpu.renderer }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            val gpuTier = gpuTier(renderer)
            val cores = Runtime.getRuntime().availableProcessors()
            val maxMhz = cpuMaxMhz()
            val is32 = Architecture.is32BitsDevice()
            val tier = combine(gpuTier, totalMb, am.isLowRamDevice, maxMhz, is32)
            return DeviceProfile(
                gpuRenderer = renderer,
                gpuTier = gpuTier,
                vulkanVersion = vulkanVersion(context.packageManager),
                glesVersion = am.deviceConfigurationInfo?.glEsVersion ?: "?",
                totalRamMb = totalMb,
                lowRamDevice = am.isLowRamDevice,
                cpuCores = cores,
                cpuMaxMhz = maxMhz,
                sdk = Build.VERSION.SDK_INT,
                is32Bit = is32,
                maxRefreshRate = maxRefreshRate(context),
                tier = tier
            )
        }

        /**
         * Perfil final: o menor entre GPU, RAM e CPU. GPU fora da tabela não limita (fica a regra de RAM/CPU, a mesma
         * do MCOptions.isLowEndDevice), mas também não sobe além de Médio sem saber quem ela é.
         */
        internal fun combine(gpu: DeviceTier?, totalMb: Int, lowRam: Boolean, maxMhz: Int, is32: Boolean): DeviceTier {
            if (lowRam || is32) return DeviceTier.LOW
            // 4 GB anunciados aparecem como 3,5 a 3,8 GB; 6 GB como ~5,5; 8 GB como ~7,3; 12 GB como ~11
            val ramTier = when {
                totalMb < 5 * 1024 -> DeviceTier.LOW
                totalMb < 7 * 1024 -> DeviceTier.MEDIUM
                totalMb < 10 * 1024 -> DeviceTier.HIGH
                else -> DeviceTier.VERY_HIGH
            }
            // Nenhum núcleo acima de 2,2 GHz: Helio G85/G88, Unisoc T606, Snapdragon 680...
            val cpuTier = if (maxMhz in 1 until 2200) DeviceTier.LOW else DeviceTier.VERY_HIGH
            val gpuLimit = gpu ?: DeviceTier.MEDIUM
            return minOf(ramTier, cpuTier, gpuLimit)
        }

        private val ADRENO = Regex("""Adreno[^0-9]*(\d{3})""", RegexOption.IGNORE_CASE)
        private val MALI_G = Regex("""(?:Mali|Immortalis)-G(\d+)""", RegexOption.IGNORE_CASE)
        private val MALI_MC = Regex("""MC(\d+)""")
        private val XCLIPSE = Regex("""Xclipse\s*(\d+)""", RegexOption.IGNORE_CASE)

        /** Tabela de GPUs conhecidas. `null` = não reconhecida. */
        internal fun gpuTier(renderer: String?): DeviceTier? {
            val r = renderer ?: return null
            ADRENO.find(r)?.let { m ->
                val n = m.groupValues[1].toInt()
                return when {
                    n >= 730 -> DeviceTier.VERY_HIGH          // 730/740/750/830 (8 Gen 1 em diante)
                    n >= 700 -> DeviceTier.HIGH               // 710/720/722/725 (7 Gen x)
                    n >= 640 -> DeviceTier.HIGH               // 640/642L/643/644/650/660/680/690
                    n >= 616 -> DeviceTier.MEDIUM             // 616/618/619/620/630
                    n >= 600 -> DeviceTier.LOW                // 605/608/610/612/613/615
                    n >= 540 -> DeviceTier.MEDIUM             // 540 (Snapdragon 835)
                    else -> DeviceTier.LOW
                }
            }
            if (r.contains("Immortalis", ignoreCase = true)) return DeviceTier.VERY_HIGH
            // Nome novo da Arm: "Mali-G1-Ultra", "Mali-G1-Premium", "Mali-G1-Pro"
            Regex("""Mali-G1-(\w+)""", RegexOption.IGNORE_CASE).find(r)?.let { m ->
                return when (m.groupValues[1].lowercase()) {
                    "ultra" -> DeviceTier.VERY_HIGH
                    "premium" -> DeviceTier.HIGH
                    else -> DeviceTier.MEDIUM
                }
            }
            MALI_G.find(r)?.let { m ->
                val model = m.groupValues[1].toInt()
                val mc = MALI_MC.find(r)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                return when (model) {
                    // Valhall de 3ª/4ª geração e mais novas: o número de núcleos separa topo de linha de intermediário
                    710, 715, 720, 610, 615, 620, 625, 725, 925 -> when {
                        mc >= 7 -> DeviceTier.VERY_HIGH
                        mc >= 4 -> DeviceTier.HIGH
                        else -> DeviceTier.MEDIUM
                    }
                    77, 78 -> if (mc >= 9) DeviceTier.HIGH else DeviceTier.MEDIUM
                    76, 68 -> DeviceTier.MEDIUM
                    57 -> if (mc >= 3) DeviceTier.MEDIUM else DeviceTier.LOW
                    else -> DeviceTier.LOW                   // G31/G51/G52/G71/G72
                }
            }
            if (r.contains("Mali-T", ignoreCase = true)) return DeviceTier.LOW
            XCLIPSE.find(r)?.let { m ->
                return if (m.groupValues[1].toInt() >= 900) DeviceTier.HIGH else DeviceTier.MEDIUM
            }
            if (r.contains("PowerVR", ignoreCase = true)) {
                // BXM-8-256 (Dimensity 700/810, Helio G99 alguns) é intermediária; GE8xxx/GM9xxx são de entrada
                return if (r.contains("BXM", ignoreCase = true) || r.contains("DXT", ignoreCase = true)) DeviceTier.MEDIUM else DeviceTier.LOW
            }
            return null
        }

        private fun cpuMaxMhz(): Int = (0 until 16).maxOfOrNull { cpu ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrDefault(0L)
        }?.let { (it / 1000).toInt() } ?: 0

        /** "1.1", "1.3"... a partir do FEATURE_VULKAN_HARDWARE_VERSION; `null` sem Vulkan. */
        private fun vulkanVersion(pm: PackageManager): String? {
            if (!pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)) return null
            val feature = pm.systemAvailableFeatures.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                ?: return null
            val v = feature.version
            return "${v shr 22}.${(v shr 12) and 0x3ff}"
        }

        private fun maxRefreshRate(context: Context): Int = runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
            val rates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) display.supportedModes.map { it.refreshRate }
            else listOf(display.refreshRate)
            Math.round(rates.maxOrNull() ?: 60f)
        }.getOrDefault(60).coerceAtLeast(30)
    }
}
