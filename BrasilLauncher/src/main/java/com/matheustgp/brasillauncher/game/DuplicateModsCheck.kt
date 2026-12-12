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
import com.matheustgp.brasillauncher.crash.DuplicateMod
import com.matheustgp.brasillauncher.crash.ModJarReader
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/**
 * Antes de abrir o jogo: o mesmo mod (mesmo id no `mods.toml`/`fabric.mod.json`) em mais de um arquivo de `mods/`.
 * O Forge/Fabric costumam parar com erro ou carregar a versão errada (ex.: Changed 0.15.0 e 0.15.7 juntos). Avisa e
 * oferece desativar as versões antigas (renomeia para `.jar.disabled`, dá para reativar na tela de mods).
 */
object DuplicateModsCheck {
    /** Loaders que não leem `mods/` sozinhos: sem eles não há o que checar. */
    private val NO_MODS_LOADERS = setOf("optifine", "liteloader")

    fun checkBeforeLaunch(context: Context, version: Version, onContinue: () -> Unit) {
        val modsDir = File(version.getGameDir(), "mods")
        val loaders = version.getVersionInfo()?.loaderInfo
        val modded = loaders == null || loaders.any { it.name.lowercase() !in NO_MODS_LOADERS }
        if (!modded || !modsDir.isDirectory) {
            onContinue()
            return
        }
        TaskExecutors.getDefault().execute {
            val duplicates = runCatching { ModJarReader.duplicates(ModJarReader.readDir(modsDir)) }
                .onFailure { e -> Logging.e("DuplicateMods", "scan failed", e) }
                .getOrDefault(emptyList())
            TaskExecutors.runInUIThread {
                if (duplicates.isEmpty()) {
                    onContinue()
                    return@runInUIThread
                }
                // A tela saiu enquanto lia os mods: não abre o jogo nem mostra diálogo numa tela morta
                if ((context as? Activity)?.let { it.isFinishing || it.isDestroyed } == true) return@runInUIThread
                Logging.i("DuplicateMods", duplicates.joinToString { d -> d.modId + ": " + d.files.joinToString("/") { it.fileName } })
                show(context, modsDir, duplicates, onContinue)
            }
        }
    }

    private fun show(context: Context, modsDir: File, duplicates: List<DuplicateMod>, onContinue: () -> Unit) {
        val list = duplicates.joinToString("\n\n") { d ->
            "• " + context.getString(R.string.bl_mods_duplicados_item, d.label, d.newest.fileName, d.older.joinToString(", ") { it.fileName })
        }
        TipDialog.Builder(context)
            .setTitle(R.string.bl_mods_duplicados_titulo)
            .setMessage(context.getString(R.string.bl_mods_duplicados_mensagem, list))
            .setWarning()
            .setCenterMessage(false)
            .setCancelable(false)
            .setConfirm(R.string.bl_mods_duplicados_desativar)
            .setCancel(R.string.bl_continuar_assim)
            .setConfirmClickListener {
                val gameDir = modsDir.parentFile!!.absolutePath
                val names = duplicates.flatMap { it.older }.map { it.fileName }.distinct()
                val done = names.filter { CrashFixer.disable(gameDir, it) }
                if (done.isNotEmpty()) {
                    Toast.makeText(context, context.getString(R.string.bl_mods_duplicados_feito, done.joinToString(", ")), Toast.LENGTH_LONG).show()
                }
                onContinue()
            }
            .setCancelClickListener { onContinue() }
            .showDialog()
    }
}
