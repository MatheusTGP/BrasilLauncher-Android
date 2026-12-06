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

package com.matheustgp.brasillauncher.logview

import net.kdt.pojavlaunch.Logger
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Único ponto que fala com o ouvinte nativo de log. O JNI só guarda UM ouvinte: quando a tela de log e a tela de
 * carregamento do jogo disputavam o `Logger.setLogListener`, uma apagava a outra. Aqui cada interessado se registra, e o
 * ouvinte nativo só fica instalado enquanto existe alguém interessado (sem ninguém, o JNI pula a chamada cara por linha).
 */
object LogHub {
    /** Linhas do log em memória, compartilhadas por todas as telas de log. */
    @JvmField
    val store = LogStore()

    private class Sub(val owner: Any, val callback: (String) -> Unit)

    private val subs = CopyOnWriteArrayList<Sub>()
    private val nativeListener = Logger.eventLogListener { text -> for (s in subs) s.callback(text) }

    /** Registra [callback] (chamado na thread do log, rápido!) para [owner]; registrar de novo o mesmo dono o substitui. */
    @JvmStatic
    @Synchronized
    fun subscribe(owner: Any, callback: (String) -> Unit) {
        subs.removeAll { it.owner === owner }
        subs += Sub(owner, callback)
        if (subs.size == 1) Logger.setLogListener(nativeListener)
    }

    /** Versão para Java (sem Unit no retorno). */
    @JvmStatic
    fun subscribeListener(owner: Any, listener: Logger.eventLogListener) = subscribe(owner) { listener.onEventLogged(it) }

    @JvmStatic
    @Synchronized
    fun unsubscribe(owner: Any) {
        if (!subs.removeAll { it.owner === owner }) return
        if (subs.isEmpty()) Logger.setLogListener(null)
    }

    /**
     * Enche [store] com o final de [file] (no máximo [maxBytes]), para a tela de log mostrar também o que saiu antes de
     * ela abrir. A primeira linha lida pode estar cortada ao meio e é descartada.
     */
    @JvmStatic
    fun loadTail(file: File, maxBytes: Int = 256 * 1024) {
        runCatching {
            if (!file.isFile) return
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val from = maxOf(0L, length - maxBytes)
                raf.seek(from)
                val bytes = ByteArray((length - from).toInt())
                raf.readFully(bytes)
                var text = String(bytes, Charsets.UTF_8)
                if (from > 0) text = text.substringAfter('\n', "")
                store.append(text)
            }
        }
    }
}
