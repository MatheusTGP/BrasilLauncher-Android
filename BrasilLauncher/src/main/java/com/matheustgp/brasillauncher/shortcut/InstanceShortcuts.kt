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

package com.matheustgp.brasillauncher.shortcut

import com.matheustgp.brasillauncher.utils.AppStrings
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionIconUtils

/**
 * Atalhos na tela inicial do Android: um por instância (versão). Tocar no atalho abre a [ShortcutLaunchActivity],
 * que inicia o jogo daquela instância sem passar pelas telas do launcher.
 */
object InstanceShortcuts {
    const val ACTION_LAUNCH = "com.matheustgp.brasillauncher.action.LAUNCH_INSTANCE"
    const val EXTRA_VERSION = "shortcut_version"

    enum class Result { CREATED, UPDATED, UNSUPPORTED, FAILED }

    /** Um id por instância: criar de novo o atalho da mesma instância nunca gera um segundo. */
    fun idFor(versionName: String) = "instance_$versionName"

    fun isSupported(context: Context) = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** O atalho desta instância já está fixado na tela inicial? */
    fun exists(context: Context, versionName: String): Boolean = runCatching {
        ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .any { it.id == idFor(versionName) }
    }.getOrDefault(false)

    /** Cria o atalho; se já existir, só atualiza o nome e o ícone dele. */
    fun createOrUpdate(context: Context, version: Version, pendingIcon: File? = null, resetIcon: Boolean = false): Result {
        val name = version.getVersionName()
        if (!isSupported(context)) return Result.UNSUPPORTED
        val info = buildInfo(context, version, pendingIcon, resetIcon)
        return runCatching {
            if (exists(context, name)) {
                if (ShortcutManagerCompat.updateShortcuts(context, listOf(info))) Result.UPDATED else Result.FAILED
            } else {
                if (ShortcutManagerCompat.requestPinShortcut(context, info, null)) Result.CREATED else Result.FAILED
            }
        }.getOrDefault(Result.FAILED)
    }

    private fun buildInfo(context: Context, version: Version, pendingIcon: File?, resetIcon: Boolean): ShortcutInfoCompat {
        val name = version.getVersionName()
        val intent = Intent(context, ShortcutLaunchActivity::class.java)
            .setAction(ACTION_LAUNCH)
            .putExtra(EXTRA_VERSION, name)
        return ShortcutInfoCompat.Builder(context, idFor(name))
            .setShortLabel(name)
            .setLongLabel(AppStrings.get(R.string.bl_jogar, name))
            .setIcon(iconFor(context, version, pendingIcon, resetIcon))
            .setIntent(intent)
            .build()
    }

    /**
     * Ícone da instância (o mesmo da tela de edição: o escolhido, o do carregador de mods ou o padrão),
     * centralizado em uma imagem com fundo transparente (o launcher do Android escolhe o fundo e o formato).
     */
    private fun iconFor(context: Context, version: Version, pendingIcon: File?, resetIcon: Boolean): IconCompat {
        val size = 432
        val image = VersionIconUtils(version).getBitmap(context, size, pendingIcon, resetIcon)
            ?: return IconCompat.createWithResource(context, R.mipmap.ic_launcher)
        val canvasBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        val inner = (size * 0.86f).toInt() // fundo transparente: quem pinta o fundo do ícone é o launcher do Android
        // O destino é um retângulo: assim a densidade da imagem de origem não muda o tamanho do desenho
        // Cabe inteira no quadrado central, sem deformar imagens que não são quadradas
        val scale = inner.toFloat() / maxOf(image.width, image.height)
        val w = image.width * scale
        val h = image.height * scale
        val left = (size - w) / 2f
        val top = (size - h) / 2f
        canvas.drawBitmap(image, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return IconCompat.createWithBitmap(canvasBitmap)
    }
}
