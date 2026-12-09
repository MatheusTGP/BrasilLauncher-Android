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

package com.matheustgp.brasillauncher.mods.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogInstanceContentBinding
import com.matheustgp.brasillauncher.databinding.ItemInstanceContentBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.mods.ModInstaller
import com.matheustgp.brasillauncher.mods.ModKind
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.ui.dialog.TipDialog
import com.matheustgp.brasillauncher.ui.view.PopupOpacity
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File

/**
 * Conteúdo instalado numa instância: mods, resource packs e shaders, com ligar/desligar e apagar.
 *
 * Desligar renomeia o arquivo para `<nome>.disabled` (o jogo ignora; religar tira o sufixo), sem perder o arquivo.
 * Pastas (pacotes descompactados) só podem ser apagadas.
 *
 * Shader em uso: o OptiFine (`optionsshaders.txt`) e o Iris (`config/iris.properties`) carregam o pacote escolhido na
 * abertura do jogo, e um pacote que não funciona naquela versão travava o jogo toda vez. Ao desligar ou apagar o pacote
 * em uso, a escolha também é desligada nos dois, e o jogo volta a abrir sem shader.
 */
class InstanceContentDialog(
    context: Context,
    private val version: Version,
    /**
     * Abre o seletor de arquivos do aparelho e devolve os escolhidos (o seletor precisa ser registrado por quem tem
     * ciclo de vida: o fragment). null = sem botão de importar.
     */
    private val pickFiles: ((onPicked: (List<Uri>) -> Unit) -> Unit)? = null
) : Dialog(context, R.style.CustomDialogStyle) {
    private lateinit var binding: DialogInstanceContentBinding
    private val adapter = Adapter()
    private val kinds = listOf(ModKind.MOD, ModKind.RESOURCE_PACK, ModKind.SHADER)
    private var kind = ModKind.MOD

    private val gameDir: File get() = version.getGameDir()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogInstanceContentBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = context.resources.displayMetrics
            setLayout((dm.widthPixels * 0.86f).toInt().coerceAtMost((dm.heightPixels * 1.3f).toInt()), (dm.heightPixels * 0.9f).toInt())
        }
        PopupOpacity.apply(binding.root)
        binding.contentSubtitle.text = version.getVersionName()
        binding.contentClose.setOnClickListener { dismiss() }
        // Antes não havia como pôr um mod baixado fora do launcher na instância: quem copiava para .minecraft/mods
        // (pasta que a instância isolada não lê) achava que o launcher "não reconhecia" o mod
        val picker = pickFiles
        binding.contentImport.visibility = if (picker != null) View.VISIBLE else View.GONE
        binding.contentImport.setOnClickListener { picker?.invoke { uris -> importFiles(uris) } }
        binding.contentOutside.setOnClickListener { copyFromSharedFolder() }
        binding.contentList.layoutManager = LinearLayoutManager(context)
        binding.contentList.adapter = adapter

        kinds.forEach { binding.contentTabs.addTab(binding.contentTabs.newTab().setText(it.displayName)) }
        binding.contentTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                kind = kinds[tab.position]
                load()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        load()
    }

    private fun folder(): File = ModInstaller.targetDir(version, kind)

    /** Um item instalado. [file] é o caminho atual (com `.disabled` se desligado). */
    private data class Entry(val file: File, val enabled: Boolean, val isDir: Boolean) {
        /** Nome sem o sufixo de desligado: é o nome que o jogo usa. */
        val name: String get() = if (enabled) file.name else file.name.removeSuffix(DISABLED)
    }

    private fun load() {
        val entries = (folder().listFiles() ?: emptyArray())
            .filter { !it.name.startsWith(".") }
            .mapNotNull { f ->
                when {
                    f.isDirectory -> Entry(f, enabled = true, isDir = true)
                    f.name.endsWith(DISABLED) && isContentFile(f.name.removeSuffix(DISABLED)) -> Entry(f, enabled = false, isDir = false)
                    isContentFile(f.name) -> Entry(f, enabled = true, isDir = false)
                    else -> null // configurações do OptiFine (<pacote>.zip.txt) e outros arquivos que não são conteúdo
                }
            }
            .sortedWith(compareBy({ !it.enabled }, { it.name.lowercase() }))
        adapter.submit(entries)
        binding.contentEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        updateOutsideBanner()
    }

    /**
     * Pasta comum (`.minecraft/mods`, `.minecraft/resourcepacks`...) quando ela NÃO é a pasta desta instância, ou seja,
     * com o isolamento de versão ligado. É onde o jogador costuma copiar mods pelo gerenciador de arquivos.
     */
    private fun sharedFolder(): File? {
        val shared = File(ProfilePathHome.getGameHome(), kind.folder)
        val own = folder()
        return shared.takeIf { runCatching { it.canonicalPath != own.canonicalPath }.getOrDefault(false) }
    }

    /** Arquivos de conteúdo na pasta comum que esta instância ainda não tem. */
    private fun filesOutside(): List<File> {
        val shared = sharedFolder() ?: return emptyList()
        val own = folder()
        return (shared.listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.startsWith(".") && isContentFile(it.name) && !File(own, it.name).exists() }
    }

    private fun updateOutsideBanner() {
        val outside = filesOutside()
        binding.contentOutside.visibility = if (outside.isEmpty()) View.GONE else View.VISIBLE
        if (outside.isNotEmpty()) {
            binding.contentOutside.text = context.getString(R.string.bl_conteudo_fora_da_instancia, outside.size, kind.folder)
        }
    }

    /** Copia (não move: outras instâncias podem usar a pasta comum) os arquivos de fora para esta instância. */
    private fun copyFromSharedFolder() {
        val outside = filesOutside()
        if (outside.isEmpty()) return
        val dir = folder().also { it.mkdirs() }
        TaskExecutors.getDefault().execute {
            var copied = 0
            outside.forEach { f ->
                runCatching { f.copyTo(File(dir, f.name), overwrite = false); copied++ }
                    .onFailure { Logging.e("InstanceContent", "Falha ao copiar $f: $it") }
            }
            TaskExecutors.runInUIThread {
                Toast.makeText(context, context.getString(R.string.bl_conteudo_copiados, copied), Toast.LENGTH_SHORT).show()
                if (isShowing) load()
            }
        }
    }

    /** Copia os arquivos escolhidos no aparelho para a pasta da aba atual, recusando os de tipo errado. */
    private fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val targetKind = kind
        val dir = folder().also { it.mkdirs() }
        val resolver = context.contentResolver
        TaskExecutors.getDefault().execute {
            var imported = 0
            val skipped = ArrayList<String>()
            uris.forEach { uri ->
                val name = displayName(uri)?.let { File(it).name }?.takeIf { it.isNotBlank() } ?: return@forEach
                if (!isContentFile(name, targetKind)) {
                    skipped += name
                    return@forEach
                }
                val target = File(dir, name)
                val partial = File(dir, "$name.part")
                runCatching {
                    resolver.openInputStream(uri)?.use { input -> partial.outputStream().use { input.copyTo(it) } }
                        ?: error("sem conteúdo")
                    if (target.exists()) target.delete()
                    if (!partial.renameTo(target)) error("renameTo falhou")
                    imported++
                }.onFailure {
                    partial.delete()
                    skipped += name
                    Logging.e("InstanceContent", "Falha ao importar $uri: $it")
                }
            }
            TaskExecutors.runInUIThread {
                var message = context.getString(R.string.bl_conteudo_importados, imported)
                if (skipped.isNotEmpty()) message += "\n" + context.getString(R.string.bl_conteudo_importar_ignorados, skipped.joinToString())
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                if (isShowing) load()
            }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun isContentFile(name: String, of: ModKind = kind): Boolean {
        val lower = name.lowercase()
        return when (of) {
            ModKind.MOD -> lower.endsWith(".jar") || lower.endsWith(".zip") || lower.endsWith(".litemod")
            else -> lower.endsWith(".zip")
        }
    }

    private fun setEnabled(entry: Entry, enable: Boolean) {
        val target = if (enable) File(entry.file.parentFile, entry.name) else File(entry.file.parentFile, entry.name + DISABLED)
        if (target.exists() || !entry.file.renameTo(target)) {
            Toast.makeText(context, context.getString(R.string.bl_conteudo_erro, entry.name), Toast.LENGTH_SHORT).show()
        } else if (!enable && kind == ModKind.SHADER) {
            turnOffShaderIfActive(entry.name)
        }
        load()
    }

    private fun confirmDelete(entry: Entry) {
        TipDialog.Builder(context)
            .setTitle(context.getString(R.string.bl_excluir, entry.name))
            .setMessage(context.getString(R.string.bl_conteudo_apagar_msg))
            .setWarning()
            .setConfirm(R.string.bl_excluir_2)
            .setCancel(R.string.bl_cancelar)
            .setConfirmClickListener {
                val ok = if (entry.isDir) entry.file.deleteRecursively() else entry.file.delete()
                if (!ok) {
                    Toast.makeText(context, context.getString(R.string.bl_conteudo_erro, entry.name), Toast.LENGTH_SHORT).show()
                } else {
                    if (kind == ModKind.SHADER) {
                        turnOffShaderIfActive(entry.name)
                        // O OptiFine guarda as opções de cada pacote em <pacote>.txt ao lado: sai junto
                        File(folder(), entry.name + ".txt").delete()
                    }
                }
                load()
            }
            .showDialog()
    }

    /** O pacote de shader escolhido no OptiFine e no Iris (null se nenhum). */
    private fun activeShaders(): Set<String> {
        val names = HashSet<String>()
        readProperty(File(gameDir, OPTIFINE_SHADERS), "shaderPack")?.takeIf { it != "OFF" && it != "(internal)" }?.let(names::add)
        val iris = File(gameDir, IRIS_CONFIG)
        if (readProperty(iris, "enableShaders") != "false") readProperty(iris, "shaderPack")?.let(names::add)
        return names
    }

    private fun turnOffShaderIfActive(name: String) {
        var changed = false
        val optifine = File(gameDir, OPTIFINE_SHADERS)
        if (readProperty(optifine, "shaderPack") == name) changed = writeProperty(optifine, "shaderPack", "OFF") || changed
        val iris = File(gameDir, IRIS_CONFIG)
        if (readProperty(iris, "shaderPack") == name) changed = writeProperty(iris, "enableShaders", "false") || changed
        if (changed) Toast.makeText(context, R.string.bl_conteudo_shader_desligado, Toast.LENGTH_LONG).show()
    }

    private fun readProperty(file: File, key: String): String? = runCatching {
        if (!file.isFile) return null
        file.readLines().firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.trim()
    }.getOrNull()

    /** Troca (ou acrescenta) `key=value` no arquivo de configuração; true se gravou. */
    private fun writeProperty(file: File, key: String, value: String): Boolean = runCatching {
        if (!file.isFile) return false
        val lines = file.readLines().toMutableList()
        val index = lines.indexOfFirst { it.startsWith("$key=") }
        if (index >= 0) lines[index] = "$key=$value" else lines += "$key=$value"
        file.writeText(lines.joinToString("\n") + "\n")
        true
    }.onFailure { Logging.e("InstanceContent", "Falha ao gravar $file: $it") }.getOrDefault(false)

    private inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        private var items: List<Entry> = emptyList()
        private var active: Set<String> = emptySet()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Entry>) {
            items = list
            active = if (kind == ModKind.SHADER) activeShaders() else emptySet()
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemInstanceContentBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

        inner class Holder(private val b: ItemInstanceContentBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(entry: Entry) {
                b.contentName.text = entry.name
                b.root.alpha = if (entry.enabled) 1f else 0.6f
                val parts = ArrayList<String>()
                parts += if (entry.isDir) context.getString(R.string.bl_conteudo_pasta) else Formatter.formatShortFileSize(context, entry.file.length())
                if (!entry.enabled) parts += context.getString(R.string.bl_conteudo_desativado)
                if (entry.enabled && entry.name in active) parts += context.getString(R.string.bl_conteudo_em_uso)
                b.contentInfo.text = parts.joinToString(" · ")

                // Pastas não têm como ficar "desligadas" pelo nome: só apagar
                b.contentEnabled.visibility = if (entry.isDir) View.GONE else View.VISIBLE
                b.contentEnabled.setOnCheckedChangeListener(null)
                b.contentEnabled.isChecked = entry.enabled
                b.contentEnabled.setOnCheckedChangeListener { _, checked -> if (checked != entry.enabled) setEnabled(entry, checked) }
                b.contentDelete.setOnClickListener { confirmDelete(entry) }
            }
        }
    }

    private companion object {
        const val DISABLED = ".disabled"
        const val OPTIFINE_SHADERS = "optionsshaders.txt"
        const val IRIS_CONFIG = "config/iris.properties"
    }
}
