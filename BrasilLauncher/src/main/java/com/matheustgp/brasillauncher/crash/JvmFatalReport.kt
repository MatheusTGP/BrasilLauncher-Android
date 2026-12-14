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

package com.matheustgp.brasillauncher.crash

import java.io.File

/**
 * Relatório de erro fatal da JVM (hs_err_pid*.log) e final do gc.log.
 *
 * Todo "sinal fatal 6" do jogo é a JVM chamando abort() depois de escrever o hs_err: um SIGSEGV num .so (driver de
 * GPU, renderizador, mod com código nativo) ou falta de memória nativa ("Native memory allocation (mmap) failed").
 * O latestlog.txt não mostra nada disso, então a tela de erro anexa o resumo do hs_err e o uso do heap antes do crash.
 * O JREUtils manda a JVM escrever o hs_err em [dir] (-XX:ErrorFile), fora da pasta do jogo.
 */
object JvmFatalReport {
    const val FILE_PREFIX = "hs_err_pid"
    private const val MAX_SUMMARY_LINES = 160

    /** hs_err mais novo de [dir] escrito a partir de [sinceMs] (ou null). */
    @JvmStatic
    fun latest(dir: File, sinceMs: Long): File? =
        dir.listFiles { f -> f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".log") }
            ?.filter { it.lastModified() >= sinceMs }
            ?.maxByOrNull { it.lastModified() }

    /** Apaga os hs_err antigos de [dir], deixando só os [keep] mais novos (cada um pode passar de 100 KB). */
    @JvmStatic
    fun prune(dir: File, keep: Int = 3) {
        runCatching {
            dir.listFiles { f -> f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".log") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(keep)
                ?.forEach { it.delete() }
        }
    }

    /**
     * Começo do hs_err: o resumo (tipo de erro, frame culpado, memória que faltou) e a pilha da thread que caiu,
     * até a seção do processo (lista de threads, mapas de memória e classes carregadas, que não ajudam na tela).
     */
    @JvmStatic
    fun summary(file: File): String {
        val out = ArrayList<String>()
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.startsWith("---------------  P R O C E S S")) break
                out += line
                if (out.size >= MAX_SUMMARY_LINES) break
            }
        }
        return out.joinToString("\n").trimEnd()
    }

    /** O hs_err diz que faltou memória nativa (não é o heap do Java: é o que sobra no aparelho fora dele). */
    @JvmStatic
    fun isNativeOutOfMemory(summary: String): Boolean =
        summary.contains("insufficient memory for the Java Runtime Environment") ||
            summary.contains("Native memory allocation") ||
            summary.contains("Out of swap space") ||
            summary.contains("Out of Memory Error")

    private val GPU_DRIVER_LIBS = listOf("libGLESv2_adreno", "libGLESv2_mali", "libGLES_mali", "libGLESv2_PowerVR", "vulkan.adreno", "libvulkan_")

    /** O frame culpado é o driver de vídeo do aparelho (o jogo só chamou uma função de OpenGL e ela quebrou). */
    @JvmStatic
    fun isGpuDriverCrash(summary: String): Boolean {
        val frame = summary.lineSequence().dropWhile { !it.startsWith("# Problematic frame:") }.drop(1).firstOrNull() ?: return false
        return GPU_DRIVER_LIBS.any { frame.contains(it) }
    }

    /** Quebrou no driver Adreno dentro de um multidraw (Sodium): caminho "indirect" do MobileGlues. */
    @JvmStatic
    fun isAdrenoMultiDrawCrash(summary: String): Boolean =
        isGpuDriverCrash(summary) && summary.contains("_adreno") && summary.contains("MultiDraw")

    /** MemAvailable do /proc/meminfo gravado no hs_err, em MB (ou -1). */
    @JvmStatic
    fun memAvailableMb(file: File): Long {
        file.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("MemAvailable:")) continue
                val kb = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: return -1
                return kb / 1024
            }
        }
        return -1
    }

    /** Últimas [lines] linhas do gc.log (tamanho do heap depois de cada coleta), ou null sem log. */
    @JvmStatic
    fun gcTail(gcLog: File, sinceMs: Long, lines: Int = 12): String? {
        if (!gcLog.isFile || gcLog.lastModified() < sinceMs) return null
        val all = runCatching { gcLog.readLines() }.getOrNull() ?: return null
        return all.takeLast(lines).joinToString("\n").takeIf { it.isNotBlank() }
    }
}
