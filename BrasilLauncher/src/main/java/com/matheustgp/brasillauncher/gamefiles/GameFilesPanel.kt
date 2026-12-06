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

package com.matheustgp.brasillauncher.gamefiles

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ItemGameFileBinding
import com.matheustgp.brasillauncher.databinding.ViewGameFilesBinding
import com.matheustgp.brasillauncher.utils.AppStrings
import java.io.File
import java.util.concurrent.Executors

/** O que o arrastar leva: só vale dentro do app (a gaveta e a tela do jogo). */
class DragPayload(val file: File)

/**
 * Mini gerenciador de arquivos da gaveta esquerda do jogo.
 *
 * Leve de propósito: a tela só é montada quando a gaveta abre pela primeira vez, a pasta é lida fora da thread principal,
 * só aparecem pastas e arquivos .zip/.jar (o que o jogo aceita) e a lista é esvaziada quando a gaveta fecha.
 */
class GameFilesPanel(
    private val context: Context,
    private val host: FrameLayout,
    private val gameDir: () -> File,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        /** Toque em "+": adicionar o arquivo ao jogo. */
        fun onAdd(file: File)

        /** Começou a arrastar um arquivo: a gaveta deve fechar para mostrar o jogo. */
        fun onDragStarted()

        fun onPickFromSystem()
        fun onClose()
    }

    private var views: ViewGameFilesBinding? = null
    private var dir: File? = null
    private var loadId = 0
    private val adapter = Adapter()

    /** A gaveta abriu: monta a tela (uma vez) e lista a pasta atual. */
    fun onOpened() {
        val b = views ?: build().also { views = it }
        com.matheustgp.brasillauncher.ui.view.PopupOpacity.apply(b.root)
        // Conferido a cada abertura: o usuário pode ter dado a permissão nas configurações e voltado ao jogo
        b.filesPermission.visibility = if (hasAllFilesAccess()) View.GONE else View.VISIBLE
        navigate(dir ?: defaultStart(), b)
    }

    /**
     * No Android 11+ só o "acesso a todos os arquivos" deixa ver arquivos de outros apps em Downloads/Documentos: sem ele
     * o `listFiles()` devolve as pastas e a mídia, mas não os .zip/.jar (por isso só apareciam pastas no celular).
     */
    private fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    private fun openAllFilesAccessSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            // Alguns aparelhos não têm a tela por app: abre a lista geral
            runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /** A gaveta fechou: solta a lista da memória e cancela leituras pendentes. */
    fun onClosed() {
        loadId++
        adapter.submit(emptyList())
    }

    private fun build(): ViewGameFilesBinding {
        val b = ViewGameFilesBinding.inflate(LayoutInflater.from(context), host, false)
        host.removeAllViews()
        host.addView(b.root)
        b.filesList.layoutManager = LinearLayoutManager(context)
        b.filesList.adapter = adapter
        b.filesList.setHasFixedSize(true)
        b.filesClose.setOnClickListener { callbacks.onClose() }
        b.filesPick.setOnClickListener { callbacks.onPickFromSystem() }
        b.filesPermission.setOnClickListener { openAllFilesAccessSettings() }
        b.filesUp.setOnClickListener { goUp() }
        b.filesRootDownloads.setOnClickListener { navigate(publicDir(Environment.DIRECTORY_DOWNLOADS), b) }
        b.filesRootDocuments.setOnClickListener { navigate(publicDir(Environment.DIRECTORY_DOCUMENTS), b) }
        b.filesRootGame.setOnClickListener { navigate(gameDir(), b) }
        return b
    }

    private fun defaultStart(): File = publicDir(Environment.DIRECTORY_DOWNLOADS)

    @Suppress("DEPRECATION")
    private fun publicDir(type: String): File = Environment.getExternalStoragePublicDirectory(type)

    private fun goUp() {
        val b = views ?: return
        val parent = dir?.parentFile ?: return
        // Não sobe acima do armazenamento do aparelho
        if (parent.absolutePath.length < STORAGE_ROOT.length) return
        navigate(parent, b)
    }

    private fun navigate(target: File, b: ViewGameFilesBinding) {
        dir = target
        b.filesPath.text = target.absolutePath
        val id = ++loadId
        EXECUTOR.execute {
            val list = listFolder(target)
            b.root.post {
                if (id != loadId) return@post // abriu outra pasta (ou fechou) enquanto lia
                adapter.submit(list ?: emptyList())
                b.filesEmpty.visibility = if (list != null && list.isNotEmpty()) View.GONE else View.VISIBLE
                b.filesEmpty.text = AppStrings.get(if (list == null) R.string.bl_sem_permissao_ler_pasta else R.string.bl_nenhum_zip_ou_jar)
            }
        }
    }

    /** Pastas primeiro, depois .zip/.jar, por nome; sem ocultos. `null` = sem permissão para ler. */
    private fun listFolder(folder: File): List<File>? {
        val all = folder.listFiles() ?: return null
        return all.asSequence()
            .filter { !it.name.startsWith('.') && (it.isDirectory || isImportable(it.name)) }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .take(MAX_ENTRIES)
            .toList()
    }

    private fun isImportable(name: String): Boolean {
        return name.substringAfterLast('.', "").lowercase() in IMPORTABLE_EXTENSIONS
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        private var entries: List<File> = emptyList()

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<File>) {
            entries = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemGameFileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = entries.size

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(entries[position])

        inner class Holder(private val b: ItemGameFileBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(file: File) {
                val isDir = file.isDirectory
                b.fileName.text = file.name
                b.fileIcon.setImageResource(if (isDir) R.drawable.ic_folder else R.drawable.ic_file)
                b.fileInfo.text = if (isDir) "" else Formatter.formatShortFileSize(context, file.length())
                b.fileInfo.visibility = if (isDir) View.GONE else View.VISIBLE
                b.fileAdd.visibility = View.VISIBLE
                b.fileAdd.setOnClickListener { callbacks.onAdd(file) }
                if (isDir) {
                    b.root.setOnClickListener { views?.let { navigate(file, it) } }
                } else {
                    b.root.setOnClickListener(null)
                    b.root.isClickable = false
                }
                // Segurar e arrastar até a tela do jogo (arquivo ou pasta: mundo, resource pack, shader...)
                b.root.setOnLongClickListener { v ->
                    val clip = ClipData.newPlainText("brasil-file", file.name)
                    val started = v.startDragAndDrop(clip, View.DragShadowBuilder(v), DragPayload(file), 0)
                    if (started) callbacks.onDragStarted()
                    started
                }
            }
        }
    }

    private companion object {
        const val MAX_ENTRIES = 2000

        /** O que o jogo aceita como arquivo: pacotes/mundos/modpacks (.zip), mods (.jar), schematics. */
        val IMPORTABLE_EXTENSIONS = setOf("zip", "jar", "litematic", "schem", "schematic", "mrpack")
        val STORAGE_ROOT: String = Environment.getExternalStorageDirectory().absolutePath

        // Uma única thread de leitura, daemon (não segura o app aberto)
        val EXECUTOR = Executors.newSingleThreadExecutor { r -> Thread(r, "game-files-list").apply { isDaemon = true } }
    }
}
