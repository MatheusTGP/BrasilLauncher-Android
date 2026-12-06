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

package com.matheustgp.brasillauncher.versions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.apache.commons.io.FileUtils
import java.io.File
import androidx.core.graphics.createBitmap

/**
 * Biblioteca de ícones de instância: uma pasta ([PathManager.DIR_VERSION_ICONS]) com PNGs que o usuário pode
 * aplicar a qualquer versão. Aplicar = copiar a imagem para o `VersionIcon.png` da versão (o mesmo arquivo que
 * o resto do launcher já usa para exibir o ícone da versão).
 */
object InstanceIcons {
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

    private val DEFAULTS = listOf(
        "Grama.png" to R.drawable.ic_minecraft,
        "Grama-antiga.png" to R.drawable.ic_old_grass_block,
        "Bloco-de-comando.png" to R.drawable.ic_command_block,
        "Pedregulho.png" to R.drawable.ic_old_cobblestone,
        "Bigorna.png" to R.drawable.ic_anvil
    )

    fun directory(): File = PathManager.DIR_VERSION_ICONS.also { if (!it.exists()) it.mkdirs() }

    /** Grava os ícones que acompanham o launcher se ainda não existirem (nunca sobrescreve). */
    fun ensureDefaults(context: Context) {
        val dir = directory()
        DEFAULTS.forEach { (name, res) ->
            val file = File(dir, name)
            if (file.exists()) return@forEach
            runCatching {
                val drawable = ContextCompat.getDrawable(context, res) ?: return@runCatching
                val bitmap = createBitmap(128, 128)
                drawable.setBounds(0, 0, 128, 128)
                drawable.draw(Canvas(bitmap))
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** Todas as imagens da pasta, em ordem alfabética. */
    fun list(): List<File> = directory().listFiles { f -> f.isFile && f.extension.lowercase() in IMAGE_EXTENSIONS }
        ?.sortedBy { it.name.lowercase() }
        .orEmpty()

    /** Usa [icon] como ícone da [version]. */
    fun apply(version: Version, icon: File) {
        val target = VersionsManager.getVersionIconFile(version)
        target.parentFile?.mkdirs()
        FileUtils.copyFile(icon, target)
    }

    /** Volta ao ícone automático (do tipo de instalação). */
    fun reset(version: Version) {
        FileUtils.deleteQuietly(VersionsManager.getVersionIconFile(version))
    }
}
