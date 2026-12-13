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

package com.matheustgp.brasillauncher.media.cover

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import com.matheustgp.brasillauncher.R
import java.util.concurrent.Executors

/**
 * Capas das músicas, tiradas do próprio arquivo (a imagem embutida nas tags) e guardadas em memória.
 *
 * Cada processo tem o seu cache (o do jogo é pequeno): a capa da música que está tocando é lida uma vez e reaproveitada
 * enquanto ela toca, sem reler o arquivo a cada abertura do painel. Músicas sem capa também são lembradas, para não
 * tentar de novo. A leitura roda em duas threads de fundo.
 */
object CoverArt {
    private const val CACHE_BYTES = 6 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    /** Endereços sem capa embutida (até 500, os mais antigos saem primeiro). */
    private val missing = object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 500
    }

    private val executor = Executors.newFixedThreadPool(2) { r -> Thread(r, "music-cover").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    private fun key(uri: Uri, sizePx: Int) = "$sizePx|$uri"

    /** A capa já em memória, sem ler nada. */
    fun peek(uri: Uri, sizePx: Int): Bitmap? = cache.get(key(uri, sizePx))

    /**
     * Mostra a capa de [uri] em [view] (ou o ícone de nota musical, se não tiver). Se a view for reaproveitada para
     * outra música antes de a leitura terminar, o resultado antigo é descartado.
     */
    fun into(view: ImageView, uri: Uri?, sizePx: Int, placeholder: Int = R.drawable.ic_music_cover_placeholder) {
        view.setTag(R.id.music_cover_request, uri)
        if (uri == null) {
            view.setImageResource(placeholder)
            return
        }
        peek(uri, sizePx)?.let { view.setImageBitmap(it); return }
        view.setImageResource(placeholder)
        // Rolando rápido, as linhas que já saíram da tela não chegam a ler o arquivo
        load(view.context.applicationContext, uri, sizePx, isWanted = { view.getTag(R.id.music_cover_request) == uri }) { bitmap ->
            if (bitmap != null && view.getTag(R.id.music_cover_request) == uri) view.setImageBitmap(bitmap)
        }
    }

    /** Lê a capa em segundo plano e entrega na thread principal (`null` = música sem capa). */
    fun load(context: Context, uri: Uri, sizePx: Int, isWanted: () -> Boolean = { true }, callback: (Bitmap?) -> Unit) {
        val k = key(uri, sizePx)
        cache.get(k)?.let { callback(it); return }
        if (synchronized(missing) { missing.containsKey(uri.toString()) }) { callback(null); return }
        executor.execute {
            if (!isWanted()) return@execute
            val bitmap = runCatching { decode(context, uri, sizePx) }.getOrNull()
            if (bitmap != null) cache.put(k, bitmap)
            else synchronized(missing) { missing[uri.toString()] = true }
            main.post { callback(bitmap) }
        }
    }

    /** Solta tudo (por exemplo, quando o sistema pede memória). */
    fun clear() {
        cache.evictAll()
    }

    private fun decode(context: Context, uri: Uri, sizePx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val picture: ByteArray? = try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } finally {
            runCatching { retriever.release() }
        }
        val bytes = picture ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        // Recorta no centro e deixa exatamente no tamanho pedido: capas não quadradas não distorcem
        val side = minOf(decoded.width, decoded.height)
        val square = Bitmap.createBitmap(decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side)
        val out = if (side > sizePx) Bitmap.createScaledBitmap(square, sizePx, sizePx, true) else square
        return out
    }
}
