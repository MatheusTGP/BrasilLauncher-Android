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

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.matheustgp.brasillauncher.media.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.home.HomeBackgrounds
import com.matheustgp.brasillauncher.home.HomeScenery
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.setting.Settings
import com.matheustgp.brasillauncher.utils.Logging
import java.io.File
import java.util.concurrent.Executors

/**
 * "Carregador de imagens" da sessão de mídia que ignora a capa da música e devolve sempre o fundo da Home (o mesmo da
 * tela inicial: a imagem escolhida, o cenário em pixel art da hora do dia ou a imagem padrão).
 *
 * O Media3 usa este carregador tanto para a imagem da notificação quanto para a arte da sessão, que é o que o Android
 * 13+ desenha como fundo do player na barra de notificações. Assim as duas mostram o papel de parede.
 *
 * O bitmap fica guardado enquanto o fundo escolhido não muda; trocar o fundo vale a partir da próxima música.
 */
class WallpaperArtworkLoader(private val context: Context) : BitmapLoader {
    private val executor: ListeningExecutorService = MoreExecutors.listeningDecorator(
        Executors.newSingleThreadExecutor { r -> Thread(r, "music-wallpaper").apply { isDaemon = true } }
    )

    @Volatile
    private var cached: Pair<String, Bitmap>? = null

    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = wallpaper()

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = wallpaper()

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap> = wallpaper()

    private fun wallpaper(): ListenableFuture<Bitmap> {
        val key = runCatching { currentKey() }.getOrDefault("default")
        cached?.let { if (it.first == key) return Futures.immediateFuture(it.second) }
        return executor.submit<Bitmap> {
            val bitmap = runCatching { load(key) }
                .onFailure { Logging.e(TAG, "Wallpaper load failed", it) }
                .getOrNull() ?: fallback()
            cached = key to bitmap
            bitmap
        }
    }

    /** Muda quando o fundo da Home mudaria: outro arquivo, o mesmo arquivo editado, ou outro período do cenário. */
    private fun currentKey(): String {
        // O arquivo de ajustes pode ter sido salvo pelo processo do launcher
        Settings.refreshSettings()
        val file = HomeBackgrounds.selected()
        return when {
            file != null -> "file:${file.absolutePath}:${file.lastModified()}:${AllSettings.themeColor.getValue()}"
            AllSettings.homeScenery.getValue() -> "scenery:${HomeScenery.period()}"
            else -> "default"
        }
    }

    private fun load(key: String): Bitmap = when {
        key.startsWith("file:") -> loadFile(requireNotNull(HomeBackgrounds.selected()))
        key.startsWith("scenery:") -> pixelScale(HomeScenery.background())
        else -> fallback()
    }

    private fun loadFile(file: File): Bitmap {
        val bitmap = decodeSampled(file)
        val tint = if (HomeBackgrounds.isTintable(file)) HomeBackgrounds.themeTint() else null
        if (tint == null) return bitmap
        // Os fundos cinza que vêm com o app ganham a cor do tema, como na Home
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = tint })
        bitmap.recycle()
        return out
    }

    private fun decodeSampled(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return requireNotNull(BitmapFactory.decodeFile(file.absolutePath, options)) { "Not an image: $file" }
    }

    /** O cenário é pixel art pequeno: amplia sem suavizar, para não ficar borrado. */
    private fun pixelScale(source: Bitmap): Bitmap {
        val factor = (MAX_SIZE / maxOf(source.width, source.height)).coerceAtLeast(1)
        if (factor == 1) return source
        return Bitmap.createScaledBitmap(source, source.width * factor, source.height * factor, false)
    }

    private fun fallback(): Bitmap {
        val res = context.resources
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(res, R.drawable.home_background, bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return BitmapFactory.decodeResource(res, R.drawable.home_background, options)
            ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= MAX_SIZE || height / (sample * 2) >= MAX_SIZE) sample *= 2
        return sample
    }

    private companion object {
        const val TAG = "MusicWallpaper"

        /** O Media3 ainda reduz para o tamanho que o sistema aceita; acima disso só gastaria memória. */
        const val MAX_SIZE = 1024
    }
}
