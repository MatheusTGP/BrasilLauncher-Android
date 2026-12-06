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

package com.matheustgp.brasillauncher.modpack

import com.google.gson.reflect.TypeToken
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.modloader.install.LegacyForgeInstall
import net.kdt.pojavlaunch.Tools
import java.io.File
import java.util.zip.ZipFile

/**
 * Os jar mods de uma instância importada do MultiMC (mods que vivem DENTRO do `minecraft.jar`).
 *
 * O jar da instância é montado a partir da vanilla + estas camadas, na ordem. Guardá-las separadas (em
 * `<instância>/BrasilLauncher/jarmods/` + `jarmods.json`) permite desativar uma delas e refazer o jar, que é a única
 * forma de "desativar" um mod que está embutido no jar.
 */
object JarModStack {
    private const val TAG = "JarModStack"

    /** [file] é o nome do arquivo na pasta da pilha; [forge] marca o Forge antigo, que a instância precisa ter. */
    data class Layer(val file: String, val label: String, val enabled: Boolean = true, val forge: Boolean = false)

    data class Stack(val minecraftVersion: String, val layers: List<Layer>)

    private fun metaDir(instanceDir: File) = VersionsManager.getBrasilVersionPath(instanceDir)

    fun dir(instanceDir: File) = File(metaDir(instanceDir), "jarmods")

    private fun indexFile(instanceDir: File) = File(metaDir(instanceDir), "jarmods.json")

    fun load(instanceDir: File): Stack? = runCatching {
        val file = indexFile(instanceDir).takeIf { it.isFile } ?: return null
        Tools.GLOBAL_GSON.fromJson<Stack>(file.readText(), object : TypeToken<Stack>() {}.type)
    }.getOrNull()

    fun save(instanceDir: File, stack: Stack) {
        metaDir(instanceDir).mkdirs()
        indexFile(instanceDir).writeText(Tools.GLOBAL_GSON.toJson(stack))
    }

    /** Refaz `<nome>.jar` com a vanilla + as camadas ativas, na ordem. */
    @Throws(Exception::class)
    fun rebuild(instanceDir: File, instanceName: String) {
        val stack = load(instanceDir) ?: error("jarmods.json not found")
        val files = stack.layers.filter { it.enabled }.map { File(dir(instanceDir), it.file) }.filter { it.isFile }
        LegacyForgeInstall.installLayers(files, stack.minecraftVersion, instanceName)
    }

    /** Liga/desliga uma camada e refaz o jar. */
    @Throws(Exception::class)
    fun setEnabled(instanceDir: File, instanceName: String, files: Set<String>, enabled: Boolean) {
        val stack = load(instanceDir) ?: error("jarmods.json not found")
        val updated = stack.copy(layers = stack.layers.map { if (!it.forge && it.file in files) it.copy(enabled = enabled) else it })
        save(instanceDir, updated)
        rebuild(instanceDir, instanceName)
    }

    /** A camada ativa que traz a classe [className] (ex.: `mod_NotEnoughItems`), ou null. */
    fun layerWithClass(instanceDir: File, className: String): Layer? {
        val stack = load(instanceDir) ?: return null
        val entry = className.replace('.', '/') + ".class"
        return stack.layers.firstOrNull { layer ->
            layer.enabled && !layer.forge && runCatching {
                ZipFile(File(dir(instanceDir), layer.file)).use { it.getEntry(entry) != null }
            }.getOrDefault(false)
        }
    }

    /**
     * Outras camadas ativas que usam classes de [layer] (ex.: os plugins do NEI): se [layer] sair, elas quebram. Acha
     * pelos pacotes que só [layer] traz (um nome de pacote aparece como texto dentro dos `.class` que o usam).
     */
    fun dependentsOf(instanceDir: File, layer: Layer): List<Layer> {
        val stack = load(instanceDir) ?: return emptyList()
        val packages = runCatching {
            ZipFile(File(dir(instanceDir), layer.file)).use { zip ->
                zip.entries().asSequence().map { it.name }.filter { it.endsWith(".class") && '/' in it }
                    .map { it.substringBeforeLast('/') }
                    .filterNot { p -> GENERIC_PACKAGES.any { p == it || p.startsWith("$it/") } }
                    .toSet()
            }
        }.getOrDefault(emptySet())
        if (packages.isEmpty()) return emptyList()
        val needles = packages.map { it.toByteArray(Charsets.ISO_8859_1) }
        return stack.layers.filter { it.enabled && !it.forge && it.file != layer.file && usesAny(File(dir(instanceDir), it.file), needles) }
    }

    private fun usesAny(file: File, needles: List<ByteArray>): Boolean = runCatching {
        ZipFile(file).use { zip ->
            zip.entries().asSequence().filter { it.name.endsWith(".class") }.any { entry ->
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                needles.any { indexOf(bytes, it) >= 0 }
            }
        }
    }.onFailure { Logging.w(TAG, "scan failed for ${file.name}: ${it.message}") }.getOrDefault(false)

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    /** Pacotes do jogo e do Forge: aparecem em quase todo mod e não dizem nada sobre dependência. */
    private val GENERIC_PACKAGES = listOf("net/minecraft", "net/minecraftforge", "cpw", "forge", "META-INF", "org/lwjgl", "paulscode", "com/mojang")
}
