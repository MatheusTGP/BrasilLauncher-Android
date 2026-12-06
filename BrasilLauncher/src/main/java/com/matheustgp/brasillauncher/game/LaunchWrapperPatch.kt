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

import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.context.ContextExecutor
import java.io.File

/**
 * Troca o `launchwrapper` (1.5 e 1.12, usado pelo Minecraft/Forge antigos) por uma versão corrigida.
 *
 * O `LaunchClassLoader` original cria o `CodeSource` das classes com a URL `jar:file:/...jar!/Classe.class` (opaca).
 * Mods antigos como o NEI e o Forestry fazem `new File(codeSource.getLocation().toURI())` para achar o próprio jar e
 * falham com "URI is not hierarchical"; num PC essa URL é `file:/...jar`. A versão corrigida (gerada por
 * `tools/launchwrapper-patch/PatchLaunchWrapper.java`, só troca essa chamada) devolve a URL do arquivo do jar.
 *
 * O downloader de bibliotecas confere o SHA1 do jar original e o baixa de novo quando não bate; por isso a troca é
 * feita a cada abertura do jogo, depois do download, ao montar o classpath.
 */
object LaunchWrapperPatch {
    private const val TAG = "LaunchWrapperPatch"
    private val ENTRY = Regex(""".*/net/minecraft/launchwrapper/(1\.5|1\.12)/launchwrapper-(?:1\.5|1\.12)\.jar""")

    /**
     * `asm-all` 5.0.4 (o que o launcher usa no lugar do ASM 4.x, que não lê as classes do Java 8) com o
     * `SignatureVisitor` do ASM 4.1, que aceita qualquer valor de `api`. O preloader do Tinkers' Construct 1.6.4 passa
     * `api = 1` e, com o `SignatureVisitor` do ASM 5, o jogo fecha com `IllegalArgumentException`. Só afrouxa essa checagem.
     */
    private val ASM_ENTRY = Regex(""".*/org/ow2/asm/asm-all/5\.0\.4/asm-all-5\.0\.4\.jar""")
    private const val ASM_ASSET = "components/asm/asm-all-5.0.4.jar"

    /** [classpath]: os caminhos de bibliotecas do jogo; sobrescreve os jars de launchwrapper e asm-all conhecidos. */
    @JvmStatic
    fun apply(classpath: Array<String>) {
        for (entry in classpath) {
            val normalized = entry.replace('\\', '/')
            val version = ENTRY.matchEntire(normalized)?.groupValues?.get(1)
            when {
                version != null -> replaceWithAsset(entry, "components/launchwrapper/launchwrapper-$version.jar", "launchwrapper $version")
                ASM_ENTRY.matches(normalized) -> replaceWithAsset(entry, ASM_ASSET, "asm-all 5.0.4")
            }
        }
    }

    private fun replaceWithAsset(entry: String, asset: String, label: String) {
        runCatching {
            val patched = ContextExecutor.getApplication().assets.open(asset).use { it.readBytes() }
            val target = File(entry)
            if (target.isFile && target.length() == patched.size.toLong() && target.readBytes().contentEquals(patched)) return@runCatching
            target.parentFile?.mkdirs()
            target.writeBytes(patched)
            Logging.i(TAG, "$label replaced by the patched jar")
        }.onFailure { Logging.w(TAG, "Could not patch $label: ${it.message}") }
    }
}
