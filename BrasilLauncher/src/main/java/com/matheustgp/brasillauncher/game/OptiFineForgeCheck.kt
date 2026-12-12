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
package com.matheustgp.brasillauncher.game

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.crash.CrashFixer
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.modloader.OptiFineForgeLimits
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/**
 * Antes de abrir o jogo: Forge novo demais para o OptiFine que está em `mods/` (ex.: Forge 47.4.29 + OptiFine I6). Esse
 * par fecha logo no carregamento com `NoSuchMethodError`; o aviso vem antes, com a opção de desativar o OptiFine.
 * Só lê nomes de arquivo (rápido, sem abrir os jars).
 */
object OptiFineForgeCheck {
    fun checkBeforeLaunch(context: Context, version: Version, onContinue: () -> Unit) {
        val warning = runCatching { find(version) }
            .onFailure { e -> Logging.e("OptiFineForge", "check failed", e) }
            .getOrNull()
        if (warning == null || (context as? Activity)?.let { it.isFinishing || it.isDestroyed } == true) {
            onContinue()
            return
        }
        val (gameDir, jar, message) = warning
        Logging.i("OptiFineForge", message)
        TipDialog.Builder(context)
            .setTitle(R.string.bl_optifine_forge_aviso_titulo)
            .setMessage(message)
            .setWarning()
            .setCenterMessage(false)
            .setCancelable(false)
            .setConfirm(R.string.bl_optifine_forge_desativar_e_jogar)
            .setCancel(R.string.bl_continuar_assim)
            .setConfirmClickListener {
                if (CrashFixer.disable(gameDir, jar)) {
                    Toast.makeText(context, context.getString(R.string.bl_mods_duplicados_feito, jar), Toast.LENGTH_LONG).show()
                }
                onContinue()
            }
            .setCancelClickListener { onContinue() }
            .showDialog()
    }

    private fun find(version: Version): Triple<String, String, String>? {
        val info = version.getVersionInfo() ?: return null
        val forge = info.loaderInfo?.firstOrNull { it.name.equals("Forge", ignoreCase = true) } ?: return null
        val gameDir = version.getGameDir()
        val jar = File(gameDir, "mods").listFiles { f ->
            f.isFile && f.name.endsWith(".jar", ignoreCase = true) && f.name.contains("optifine", ignoreCase = true)
        }?.firstOrNull() ?: return null
        val limit = OptiFineForgeLimits.limitFor(info.minecraftVersion, jar.name, forge.version) ?: return null
        val edition = OptiFineForgeLimits.edition(jar.name) ?: jar.name
        return Triple(gameDir.absolutePath, jar.name,
            AppStrings.get(R.string.bl_optifine_forge_aviso_mensagem, forge.version, "OptiFine $edition", limit.lastGoodForge))
    }
}
