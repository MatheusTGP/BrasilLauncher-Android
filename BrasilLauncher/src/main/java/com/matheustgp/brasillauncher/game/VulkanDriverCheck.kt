package com.matheustgp.brasillauncher.game

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.dialog.TipDialog

/**
 * Aviso antes de abrir o jogo quando "Preferir driver do sistema" está ligado e o driver Vulkan do aparelho é antigo
 * demais para o que vai usá-lo.
 *
 * O VulkanZink (Zink sobre OSMesa) e o Kopper Zink exigem VK_KHR_timeline_semaphore, e o backend Vulkan do
 * Minecraft 26.x exige VK_KHR_dynamic_rendering e VK_KHR_synchronization2. Todas são parte do Vulkan 1.3. Drivers de
 * fábrica parados no Vulkan 1.1 (ex.: Adreno 640 do POCO X3 Pro: 1.1.128, 55 extensões) não têm nenhuma delas: o
 * Zink falha ao criar a tela e o 26.x recusa o aparelho ("Device missing capabilities"). O Turnip do launcher
 * (Mesa 26.3) expõe Vulkan 1.3 nesses mesmos aparelhos.
 *
 * A versão vem do próprio Android (FEATURE_VULKAN_HARDWARE_VERSION, a versão de Vulkan que o driver do sistema
 * declara), sem abrir o driver. O aviso não bloqueia: dá para continuar assim mesmo (algum driver 1.1/1.2 pode trazer
 * as extensões à parte).
 */
object VulkanDriverCheck {
    /** Vulkan 1.3 no formato de FEATURE_VULKAN_HARDWARE_VERSION (major << 22 | minor << 12). */
    private const val VULKAN_1_3 = (1 shl 22) or (3 shl 12)

    /** Mostra o aviso se precisar; [onContinue] roda quando o jogo pode seguir (direto, ou depois da escolha). */
    @JvmStatic
    fun checkBeforeLaunch(context: Context, version: Version, onContinue: () -> Unit) {
        val systemVersion = systemVulkanVersion(context)
        if (!AllSettings.zinkPreferSystemDriver.getValue() || !usesVulkan(context, version) ||
            systemVersion == null || systemVersion >= VULKAN_1_3
        ) {
            onContinue()
            return
        }

        val versionText = "${systemVersion shr 22}.${(systemVersion shr 12) and 0x3FF}"
        val builder = TipDialog.Builder(context)
            .setTitle(R.string.bl_driver_vulkan_antigo)
            .setWarning()
            .setCenterMessage(false)
            .setCancelable(false)

        if (isQualcomm()) {
            // Adreno: o Turnip do launcher resolve. Confirmar = desliga a opção e abre com o Turnip.
            builder.setMessage(context.getString(R.string.bl_driver_vulkan_antigo_turnip, versionText))
                .setConfirm(R.string.bl_usar_o_turnip)
                .setCancel(R.string.bl_continuar_assim)
                .setConfirmClickListener {
                    AllSettings.zinkPreferSystemDriver.put(false).save()
                    onContinue()
                }
                .setCancelClickListener { onContinue() }
        } else {
            // Mali/PowerVR: não há Turnip; só dá para avisar que pode não abrir
            builder.setMessage(context.getString(R.string.bl_driver_vulkan_antigo_sem_turnip, versionText))
                .setConfirm(R.string.bl_continuar_assim)
                .setConfirmClickListener { onContinue() }
        }
        builder.showDialog()
    }

    /** O jogo vai usar Vulkan nesta abertura: VulkanZink/Kopper Zink, ou o backend Vulkan do Minecraft 26.x. */
    private fun usesVulkan(context: Context, version: Version): Boolean {
        // O renderizador da instância (o runGame escolhe o mesmo de novo logo depois)
        val rendererId = runCatching {
            Renderers.setCurrentRendererFor(context, version)
            if (Renderers.isCurrentRendererValid()) Renderers.getCurrentRenderer().getRendererId() else ""
        }.getOrDefault("")
        if (rendererId == "vulkan_zink" || rendererId.contains("kopper")) return true
        val mc = version.getVersionInfo()?.minecraftVersion ?: version.getVersionName()
        return GraphicsBackend.supports(mc) && AllSettings.graphicsBackend.getValue() == "vulkan"
    }

    /** Versão de Vulkan declarada pelo driver do sistema, ou null se o Android não informa. */
    private fun systemVulkanVersion(context: Context): Int? =
        context.packageManager.systemAvailableFeatures
            .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
            ?.version

    /** Aparelho com Snapdragon (GPU Adreno), onde o Turnip funciona. */
    private fun isQualcomm(): Boolean {
        if (Build.HARDWARE.equals("qcom", ignoreCase = true)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val soc = Build.SOC_MANUFACTURER
            if (soc.equals("QTI", ignoreCase = true) || soc.contains("Qualcomm", ignoreCase = true)) return true
        }
        return false
    }
}
