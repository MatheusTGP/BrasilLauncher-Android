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

package com.matheustgp.brasillauncher.media.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit

/**
 * Pastas de música escolhidas pelo usuário no seletor do Android (ACTION_OPEN_DOCUMENT_TREE). A permissão de leitura
 * fica guardada pelo sistema (takePersistableUriPermission), então a pasta continua acessível depois de reiniciar o
 * celular, sem pedir "acesso a todos os arquivos".
 */
object MusicFolders {
    private const val PREFS = "brasil_music_library"
    private const val KEY_FOLDERS = "folders"
    private const val KEY_SELECTED = "selected_source"

    /** Id da fonte "músicas do aparelho" (MediaStore). As pastas usam o próprio endereço como id. */
    const val DEVICE = "device"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Pastas salvas que o app ainda pode ler (o usuário pode ter revogado a permissão nas configurações). */
    fun list(context: Context): List<Uri> {
        val granted = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
        return prefs(context).getString(KEY_FOLDERS, null).orEmpty()
            .split('\n').filter { it.isNotBlank() }.map { Uri.parse(it) }
            .filter { it in granted }
    }

    fun add(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val all = (list(context) + tree).distinct()
        save(context, all)
    }

    fun remove(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        save(context, list(context) - tree)
        if (selected(context) == tree.toString()) select(context, DEVICE)
    }

    private fun save(context: Context, folders: List<Uri>) {
        prefs(context).edit { putString(KEY_FOLDERS, folders.joinToString("\n")) }
    }

    /** Última fonte aberta na tela (aparelho ou uma pasta). */
    fun selected(context: Context): String = prefs(context).getString(KEY_SELECTED, null) ?: DEVICE

    fun select(context: Context, id: String) {
        prefs(context).edit { putString(KEY_SELECTED, id) }
    }

    /** Nome da pasta para o botão (ex.: "Music"); se o provedor não disser, usa o fim do caminho. */
    fun label(context: Context, tree: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
        if (docId != null) {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            runCatching {
                context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return docId?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: tree.lastPathSegment.orEmpty()
    }
}
