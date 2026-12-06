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

package com.matheustgp.brasillauncher.utils.file

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/**
 * Abre uma pasta no app "Arquivos" do Android (DocumentsUI).
 *
 * Em versões novas do Android o gerenciador de arquivos não deixa entrar em `Android/data/<app>` pelo caminho normal;
 * a pasta do launcher aparece como um "local" próprio, porque o app é um provedor de documentos (`FolderProvider`).
 * Por isso a pasta é aberta pelo URI desse provedor. Pastas fora dele (ex.: uma "Pasta do jogo" escolhida em
 * `Documents/`) usam o provedor de armazenamento do sistema.
 */
object OpenFolder {
    private const val TAG = "OpenFolder"
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val SDCARD = "/storage/emulated/0/"
    private val FILES_APPS = listOf("com.google.android.documentsui", "com.android.documentsui")

    /** @return `true` se algum app de arquivos abriu; senão avisa o usuário e devolve `false` */
    @JvmStatic
    fun open(context: Context, dir: File): Boolean {
        runCatching { if (!dir.exists()) dir.mkdirs() }
        val uri = documentUri(context, dir)
        val opened = uri != null && tryOpen(context, uri)
        if (!opened) {
            Toast.makeText(context, AppStrings.get(R.string.bl_nao_foi_possivel_abrir_a_pasta), Toast.LENGTH_LONG).show()
        }
        return opened
    }

    /** URI de documento da pasta no provedor certo (o do app, ou o do armazenamento do sistema), ou `null`. */
    private fun documentUri(context: Context, dir: File): Uri? {
        val path = dir.absolutePath
        val appHome = runCatching { PathManager.DIR_GAME_HOME }.getOrNull()
        return when {
            appHome != null && path.startsWith(appHome) ->
                DocumentsContract.buildDocumentUri(context.getString(R.string.storageProviderAuthorities), path)
            path.startsWith(SDCARD) ->
                DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, "primary:" + path.removePrefix(SDCARD).trimEnd('/'))
            else -> null
        }
    }

    private fun tryOpen(context: Context, uri: Uri): Boolean {
        val attempts = ArrayList<Intent>()
        // 1) Abrir a pasta direto no app de arquivos (com o pacote explícito e depois sem)
        for (pkg in FILES_APPS + null) {
            attempts += Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
                if (pkg != null) setPackage(pkg)
            }
        }
        // 2) Plano B: o seletor de pastas do sistema já posicionado nela (o usuário navega e vê os arquivos)
        attempts += Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)

        for (intent in attempts) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // tenta o próximo
            } catch (e: SecurityException) {
                Logging.w(TAG, "Could not open $uri: ${e.message}")
            }
        }
        return false
    }
}
