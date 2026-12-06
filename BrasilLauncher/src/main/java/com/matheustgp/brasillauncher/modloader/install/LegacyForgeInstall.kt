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

package com.matheustgp.brasillauncher.modloader.install

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.customprofilepath.ProfilePathHome
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Forge antigo (Minecraft 1.0 a 1.6.x): não existe instalador. O Forge vem num `.zip` (`client` ou `universal`) com
 * as classes modificadas, que entram "por cima" do `minecraft.jar` (jar mod). Aqui é montada uma versão nova que é
 * uma cópia da vanilla (mesmo JSON, com o novo id) cujo jar já tem o Forge aplicado.
 *
 * Como nas outras launchers, a pasta `META-INF` do jar original é descartada (a assinatura da Mojang deixaria de valer),
 * e o que o Forge traz substitui o que já existe.
 */
internal object LegacyForgeInstall {

    /** @param forgeZip o `client.zip` ou `universal.zip` baixado; @param minecraftVersion a vanilla já instalada. */
    @Throws(Exception::class)
    fun install(forgeZip: File, minecraftVersion: String, customName: String) =
        installLayers(listOf(forgeZip), minecraftVersion, customName)

    /**
     * Monta a versão [customName] aplicando várias camadas (zips/jars de jar mod) sobre o jar da vanilla.
     * [layers] na ordem em que o MultiMC as aplica: quando duas camadas trazem o mesmo arquivo, vale a ÚLTIMA da lista,
     * e a vanilla é a de menor prioridade.
     */
    @Throws(Exception::class)
    fun installLayers(layers: List<File>, minecraftVersion: String, customName: String) {
        val versions = File(ProfilePathHome.getVersionsHome())
        val vanillaDir = File(versions, minecraftVersion)
        val vanillaJson = File(vanillaDir, "$minecraftVersion.json")
        val vanillaJar = File(vanillaDir, "$minecraftVersion.jar")
        require(vanillaJson.isFile) { AppStrings.get(R.string.bl_a_versao_do_minecraft_nao_esta, minecraftVersion) }
        require(vanillaJar.isFile) { AppStrings.get(R.string.bl_o_jar_da_versao_do_minecraft, minecraftVersion) }

        val targetDir = File(versions, customName).also { it.mkdirs() }

        // 1) JSON: o mesmo da vanilla, só com o novo id
        // Sem o bloco "downloads": é ele que traz o SHA1 do jar vanilla. Com ele, ao abrir o jogo o downloader vê que o
        // jar modificado "não bate" e baixa o vanilla por cima, desfazendo o Forge (o jogo abria como vanilla).
        // "patches" (formato do HMCL) diz ao launcher qual é o Minecraft da instância mesmo com um nome livre, como
        // "Meu Pacote" (sem ele a versão seria deduzida do nome e recursos que dependem dela falhariam)
        val patches = org.json.JSONArray().put(JSONObject().put("id", "game").put("version", minecraftVersion).put("priority", 0))
        val json = JSONObject(vanillaJson.readText()).put("id", customName).put("patches", patches).also { it.remove("downloads") }
        File(targetDir, "$customName.json").writeText(json.toString())

        // 2) Jar: vanilla + arquivos do Forge. Escreve num arquivo temporário e só troca no fim.
        val targetJar = File(targetDir, "$customName.jar")
        val temp = File(targetDir, "$customName.jar.part")
        try {
            mergeJar(vanillaJar, layers, temp)
            if (targetJar.exists()) targetJar.delete()
            check(temp.renameTo(targetJar)) { AppStrings.get(R.string.bl_nao_foi_possivel_gravar, targetJar) }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun mergeJar(vanilla: File, layers: List<File>, output: File) {
        val written = HashSet<String>()
        ZipOutputStream(output.outputStream().buffered()).use { out ->
            // Quem é escrito primeiro vence: a última camada tem a maior prioridade, e todas valem mais que o jar original
            for (layer in layers.asReversed()) {
                ZipFile(layer).use { zip ->
                    zip.entries().asSequence().filter { !isMetaInf(it) }.forEach { entry ->
                        if (written.add(entry.name)) copyEntry(zip, entry, out)
                    }
                }
            }
            ZipFile(vanilla).use { zip ->
                zip.entries().asSequence().filter { !isMetaInf(it) }.forEach { entry ->
                    if (written.add(entry.name)) copyEntry(zip, entry, out)
                }
            }
        }
    }

    private fun isMetaInf(entry: ZipEntry) = entry.name.startsWith("META-INF/") || entry.name == "META-INF"

    private fun copyEntry(zip: ZipFile, entry: ZipEntry, out: ZipOutputStream) {
        out.putNextEntry(ZipEntry(entry.name).also { if (entry.time > 0) it.time = entry.time })
        if (!entry.isDirectory) zip.getInputStream(entry).use { it.copyTo(out) }
        out.closeEntry()
    }
}
