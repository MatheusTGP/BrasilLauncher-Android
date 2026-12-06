package com.matheustgp.brasillauncher.feature.version

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import org.apache.commons.io.FileUtils
import java.io.File

class VersionIconUtils(
    private val version: Version
) {
    private val iconFile = VersionsManager.getVersionIconFile(version)

    /**
     * Põe o ícone padrão da versão (vanilla ou mod loader), ou o personalizado, se houver.
     * @return se o ícone é personalizado (para oferecer "redefinir")
     */
    fun start(imageView: ImageView): Boolean {
        val context = imageView.context

        var isIconSet = false
        var isCustomIcon = false

        iconFile.let { icon ->
            if (icon.exists()) {
                // A assinatura (data + tamanho do arquivo) já invalida o cache quando o ícone é trocado. Sem cache, cada volta
                // à tela lia o arquivo de novo em segundo plano e o ícone piscava (vazio e depois a imagem)
                Glide.with(imageView)
                    .load(icon)
                    .signature(com.bumptech.glide.signature.ObjectKey("${icon.lastModified()}:${icon.length()}"))
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .into(imageView)
                isIconSet = true
                isCustomIcon = true
            }
        }

        version.getVersionInfo()?.let { versionInfo ->
            versionInfo.loaderInfo?.forEach { loaderInfo ->
                if (!isIconSet) {
                    getLoaderIcon(loaderInfo.name)?.let { icon ->
                        imageView.setImageDrawable(ContextCompat.getDrawable(context, icon))
                        isIconSet = true
                    }
                } else return@forEach
            }
        }

        if (!isIconSet) imageView.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_minecraft))

        return isCustomIcon
    }

    /**
     * O mesmo ícone de [start], mas como imagem pronta (sem ImageView): o personalizado, o do carregador de mods ou o padrão.
     */
    fun getBitmap(context: Context, size: Int, pendingFile: File? = null, resetCustom: Boolean = false): Bitmap? {
        // Escolha ainda não salva no editor: vale a imagem escolhida, ou o ícone automático se foi pedido o reset
        val custom = pendingFile ?: iconFile.takeIf { it.exists() && !resetCustom }
        if (custom != null) {
            runCatching { BitmapFactory.decodeFile(custom.absolutePath) }.getOrNull()?.let { return it }
        }
        val loaderIcon = version.getVersionInfo()?.loaderInfo?.firstNotNullOfOrNull { getLoaderIcon(it.name) }
        val drawable = ContextCompat.getDrawable(context, loaderIcon ?: R.drawable.ic_minecraft) ?: return null
        return drawable.toBitmap(size, size)
    }

    /** Apaga o ícone personalizado (não dá para desfazer). */
    fun resetIcon() {
        FileUtils.deleteQuietly(iconFile)
    }

    private fun getLoaderIcon(name: String): Int? {
        return when(name.lowercase()) {
            "fabric" -> R.drawable.ic_fabric
            "forge" -> R.drawable.ic_anvil
            "quilt" -> R.drawable.ic_quilt
            "neoforge" -> R.drawable.ic_neoforge
            "optifine" -> R.drawable.ic_optifine
            "liteloader" -> R.drawable.ic_chicken_old
            "labymod" -> R.drawable.ic_labymod
            else -> null
        }
    }
}