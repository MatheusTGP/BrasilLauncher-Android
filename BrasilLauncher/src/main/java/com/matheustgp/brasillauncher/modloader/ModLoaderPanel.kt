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

package com.matheustgp.brasillauncher.modloader

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.modloader.ModLoader
import com.matheustgp.brasillauncher.modloader.ModLoaderVersion
import com.matheustgp.brasillauncher.modloader.ModLoaders
import com.matheustgp.brasillauncher.modloader.install.ForgeOptiFine
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ItemLoaderChipBinding
import com.matheustgp.brasillauncher.databinding.ViewModloaderPanelBinding

/**
 * Painel "Instalar com um mod loader" que desce no card de uma versão: mostra um botão por mod loader que
 * tem versões para o Minecraft escolhido e, ao tocar, deixa escolher a versão do loader e instala.
 */
class ModLoaderPanel(private val binding: ViewModloaderPanelBinding) {
    private val context get() = binding.root.context
    private val chips = LinkedHashMap<ModLoader, View>()

    /** Cada [show] ganha um número; respostas atrasadas de uma consulta antiga são ignoradas. */
    private var generation = 0

    fun show(minecraftVersion: String) {
        val current = ++generation
        chips.clear()
        binding.loaderChips.removeAllViews()
        binding.loaderStatus.text = AppStrings.get(R.string.bl_procurando_versoes)
        binding.loaderStatus.visibility = View.VISIBLE

        var pending = ModLoader.entries.size
        var failures = 0
        ModLoaders.loadVersions(minecraftVersion) { loader, result ->
            if (current != generation) return@loadVersions
            pending--
            result.onSuccess { versions -> if (versions.isNotEmpty()) addChip(loader, minecraftVersion, versions) }
            result.onFailure {
                failures++
                addFailedChip(loader, minecraftVersion)
            }

            when {
                chips.isNotEmpty() && pending == 0 -> binding.loaderStatus.visibility = View.GONE
                chips.isNotEmpty() -> binding.loaderStatus.text = AppStrings.get(R.string.bl_procurando_mais_versoes)
                pending == 0 && failures == ModLoader.entries.size ->
                    binding.loaderStatus.text = AppStrings.get(R.string.bl_nao_foi_possivel_carregar_os_mod)
                pending == 0 -> binding.loaderStatus.text = AppStrings.get(R.string.bl_nenhum_mod_loader_encontrado_para_esta)
            }
        }
    }

    /** Cancela qualquer consulta em andamento (o card foi recolhido ou reaproveitado). */
    fun hide() {
        generation++
    }

    private fun addChip(loader: ModLoader, minecraftVersion: String, versions: List<ModLoaderVersion>) {
        val chip = ItemLoaderChipBinding.inflate(LayoutInflater.from(context), binding.loaderChips, false)
        // Só o ícone do loader e quantas versões existem; o nome fica na descrição (leitores de tela)
        chip.chipIcon.setImageResource(loader.icon)
        chip.chipCount.text = versions.size.toString()
        chip.root.contentDescription = AppStrings.get(R.string.bl_versoes, loader.displayName, versions.size)
        chip.root.setOnClickListener { pickVersion(loader, minecraftVersion, versions) }
        chips[loader] = chip.root

        // Mantém os botões na ordem do enum, mesmo que as respostas cheguem fora de ordem
        binding.loaderChips.removeAllViews()
        ModLoader.entries.forEach { chips[it]?.let(binding.loaderChips::addView) }
    }

    /** O loader não respondeu (rede, servidor fora do ar): mostra o botão com "!" e, ao tocar, tenta de novo. */
    private fun addFailedChip(loader: ModLoader, minecraftVersion: String) {
        val chip = ItemLoaderChipBinding.inflate(LayoutInflater.from(context), binding.loaderChips, false)
        chip.chipIcon.setImageResource(loader.icon)
        chip.chipCount.text = "!"
        chip.root.contentDescription = AppStrings.get(R.string.bl_nao_foi_possivel_carregar_os_mod)
        chip.root.alpha = 0.6f
        chip.root.setOnClickListener { show(minecraftVersion) }
        chips[loader] = chip.root
        binding.loaderChips.removeAllViews()
        ModLoader.entries.forEach { chips[it]?.let(binding.loaderChips::addView) }
    }

    private fun pickVersion(loader: ModLoader, minecraftVersion: String, versions: List<ModLoaderVersion>) {
        val activity = context.findActivity() ?: return
        val labels = versions.map { if (it.isStable) it.label else "${it.label} (beta)" }
        val iconSize = activity.resources.getDimensionPixelSize(R.dimen._20sdp)
        val iconPadding = activity.resources.getDimensionPixelSize(R.dimen._8sdp)

        // Lista com o ícone do loader ao lado de cada versão
        val adapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                row.setCompoundDrawablesRelative(
                    ContextCompat.getDrawable(activity, loader.icon)?.apply { setBounds(0, 0, iconSize, iconSize) },
                    null, null, null
                )
                row.compoundDrawablePadding = iconPadding
                return row
            }
        }

        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setTitle("${loader.displayName} · Minecraft $minecraftVersion")
            .setAdapter(adapter) { _, which -> startInstall(activity, versions[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun startInstall(activity: Activity, version: ModLoaderVersion) {
        if (version.loader == ModLoader.FORGE && ForgeOptiFine.supportsAddon(version)) {
            // Forge: oferece levar o OptiFine junto (lista do OptiFine normalmente já veio junto com os botões)
            ModLoaders.loadVersions(ModLoader.OPTIFINE, version.minecraftVersion) { result ->
                if (!activity.isFinishing) askOptiFine(activity, version, result.getOrNull().orEmpty())
            }
            return
        }
        install(activity, version, null)
    }

    /** Depois de escolher o Forge: "Só Forge" ou Forge + uma build do OptiFine que funcione com ele. */
    private fun askOptiFine(activity: Activity, forge: ModLoaderVersion, optiFines: List<ModLoaderVersion>) {
        val forForge = optiFines.filter { it.forgeRequirement?.startsWith("Forge ") == true && !it.forgeRequirement.contains("N/A") }
        if (forForge.isEmpty()) {
            // Nenhum OptiFine desta versão do Minecraft roda no Forge (ou o site não respondeu): só Forge
            install(activity, forge, null)
            return
        }
        val minimumOk = forForge.filter { ForgeOptiFine.fitsForge(it, forge.label) }
        // O site só diz o Forge mínimo: tira as builds que sabidamente não rodam num Forge tão novo (ex.: I6 no 47.4.x)
        val tooNew = minimumOk.mapNotNull { of -> OptiFineForgeLimits.limitFor(forge.minecraftVersion, of.label, forge.label)?.let { of to it } }
        val compatible = minimumOk.filter { of -> tooNew.none { it.first === of } }
        if (compatible.isEmpty() && tooNew.isNotEmpty()) {
            val (of, limit) = tooNew.first()
            AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
                .setTitle(R.string.bl_forge_optifine_titulo)
                .setMessage(AppStrings.get(R.string.bl_optifine_forge_novo_demais, forge.label,
                    of.label.removePrefix("OptiFine").trim(), limit.lastGoodForge))
                .setPositiveButton(R.string.bl_instalar_so_forge) { _, _ -> install(activity, forge, null) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        if (compatible.isEmpty()) {
            AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
                .setTitle(R.string.bl_forge_optifine_titulo)
                .setMessage(AppStrings.get(R.string.bl_optifine_sem_build_compativel, forge.label,
                    forForge.first().forgeRequirement!!.removePrefix("Forge ").trim()))
                .setPositiveButton(R.string.bl_instalar_so_forge) { _, _ -> install(activity, forge, null) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        val recommended = compatible.firstOrNull { it.isStable } ?: compatible.first()
        val labels = listOf(AppStrings.get(R.string.bl_so_forge, forge.label)) + compatible.map { of ->
            buildString {
                append("Forge + ").append(of.label)
                if (!of.isStable) append(" (beta)")
                if (of === recommended) append(" ").append(AppStrings.get(R.string.bl_recomendado))
                append("\n").append(AppStrings.get(R.string.bl_optifine_testado_com, of.forgeRequirement))
            }
        }
        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setTitle(R.string.bl_forge_optifine_titulo)
            .setItems(labels.toTypedArray()) { _, which ->
                install(activity, forge, if (which == 0) null else compatible[which - 1])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun install(activity: Activity, version: ModLoaderVersion, optiFine: ModLoaderVersion?) {
        ModLoaders.install(activity, version, optiFine)
        val name = version.loader.displayName + if (optiFine != null) " + OptiFine" else ""
        val label = version.label + (optiFine?.let { " / " + it.label.removePrefix("OptiFine").trim() } ?: "")
        Toast.makeText(
            activity,
            AppStrings.get(R.string.bl_instalando_acompanhe_na_barra_de_progresso, name, label) +
                    if (optiFine != null) "\n" + AppStrings.get(R.string.bl_forge_optifine_isolada) else "",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
