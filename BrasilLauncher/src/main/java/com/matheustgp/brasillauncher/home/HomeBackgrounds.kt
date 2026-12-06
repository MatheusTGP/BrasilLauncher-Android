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

package com.matheustgp.brasillauncher.home

import android.content.Context
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.ThemeColor
import com.matheustgp.brasillauncher.ui.ThemeManager
import com.matheustgp.brasillauncher.utils.file.FileTools
import com.matheustgp.brasillauncher.utils.image.ImageUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import org.apache.commons.io.FileUtils
import java.io.File

/**
 * Fundos da Home: imagens da pasta `backgrounds` (PathManager.DIR_BACKGROUND). Sem escolha, vale a imagem
 * padrão do launcher. A escolha fica em [AllSettings.homeBackground].
 */
object HomeBackgrounds {
    // Tamanho máximo ao decodificar o fundo: uma foto de 4000x3000 ocuparia ~48 MB de memória; assim ocupa ~8 MB
    private const val MAX_W = 1920
    private const val MAX_H = 1080

    private fun folder(): File = PathManager.DIR_BACKGROUND.also { if (!it.exists()) it.mkdirs() }

    /** Imagens da pasta, por nome. */
    fun list(): List<File> =
        folder().listFiles { f -> f.isFile && ImageUtils.isImage(f) }?.sortedBy { it.name.lowercase() }.orEmpty()

    /** Arquivo do fundo escolhido, ou `null` quando vale o padrão (ou o arquivo foi apagado). */
    fun selected(): File? {
        val name = AllSettings.homeBackground.getValue()
        if (name.isEmpty()) return null
        return File(folder(), name).takeIf { it.isFile }
    }

    fun select(file: File?) {
        AllSettings.homeBackground.put(file?.name.orEmpty()).save()
    }

    /** Copia a imagem escolhida para a pasta. Bloqueante: rode fora da thread principal. @return o arquivo, ou `null` se não for imagem. */
    fun import(context: Context, uri: Uri): File? {
        val file = FileTools.copyFileInBackground(context, uri, folder().absolutePath)
        if (ImageUtils.isImage(file)) return file
        FileUtils.deleteQuietly(file)
        return null
    }

    fun delete(file: File) {
        if (AllSettings.homeBackground.getValue() == file.name) select(null)
        FileUtils.deleteQuietly(file)
    }

    // Fundos que vêm dentro do app (assets/backgrounds): copiados para a pasta uma única vez, para aparecerem no seletor
    private val BUNDLED = listOf("pedra_quebrada.png")
    private const val SEEDED_MARKER = ".bundled_v2"

    /**
     * Copia os fundos incluídos no app para a pasta `backgrounds` na primeira vez (o marcador evita recolocar o que o usuário
     * apagou), para aparecerem no seletor. O fundo PADRÃO da Home é a imagem "Paisagem Solar" (`R.drawable.home_background`);
     * a pedra quebrada é só uma opção extra. Na primeira vez desta versão, quem estava com a pedra escolhida automaticamente
     * (o padrão anterior) volta para o padrão novo.
     */
    private fun seedBundled(context: Context) {
        val marker = File(folder(), SEEDED_MARKER)
        if (marker.exists()) return
        for (name in BUNDLED) {
            val target = File(folder(), name)
            if (!target.exists()) {
                runCatching {
                    context.assets.open("backgrounds/$name").use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
        }
        runCatching { marker.createNewFile() }
        if (AllSettings.homeBackground.getValue() == "pedra_quebrada.png") select(null)
    }

    /** Só os fundos que vêm com o app (em tons de cinza) mudam de cor com o tema; fotos do usuário ficam como são. */
    fun isTintable(file: File?): Boolean = file != null && file.name in BUNDLED

    /**
     * Filtro que pinta um fundo cinza com a cor do tema atual: multiplica os pixels por um tom claro do mesmo matiz do
     * destaque. Não cria outro bitmap (a GPU aplica na hora), então não pesa e funciona em qualquer aparelho.
     * `null` nos temas neutros (Grafite, Preto AMOLED e Clássico), onde o cinza original já combina.
     */
    fun themeTint(): ColorFilter? {
        val theme = ThemeManager.current()
        if (theme == ThemeColor.GRAPHITE || theme == ThemeColor.AMOLED || theme == ThemeColor.CLASSIC) return null
        val hsv = FloatArray(3)
        Color.colorToHSV(theme.swatch, hsv)
        hsv[1] = 0.55f // saturação: o suficiente para a cor aparecer, sem virar neon
        hsv[2] = 1f
        return PorterDuffColorFilter(Color.HSVToColor(hsv), PorterDuff.Mode.MULTIPLY)
    }

    /** Aplica (ou remove) o filtro do tema numa imagem que mostra [file]. */
    fun tint(view: ImageView, file: File?) {
        view.colorFilter = if (isTintable(file)) themeTint() else null
    }


    /**
     * O fundo padrão: o cenário em pixel art da hora do dia (desenhado no código, ampliado sem suavizar) ou, com o cenário
     * desligado nos ajustes, a imagem simples de antes.
     */
    fun loadDefault(view: ImageView, maxW: Int, maxH: Int) {
        if (AllSettings.homeScenery.getValue()) {
            view.setImageDrawable(android.graphics.drawable.BitmapDrawable(view.resources, HomeScenery.background()).apply { isFilterBitmap = false })
        } else {
            // A assinatura da versão do app evita reaproveitar do cache a imagem padrão antiga depois de uma atualização
            Glide.with(view).load(R.drawable.home_background)
                .signature(com.bumptech.glide.signature.ApplicationVersionSignature.obtain(view.context))
                .override(maxW, maxH).centerCrop().into(view)
        }
    }

    /** Mostra o fundo escolhido (ou o padrão) na [view]. */
    fun apply(view: ImageView) {
        seedBundled(view.context.applicationContext)
        val file = selected()
        tint(view, file)
        if (file == null) {
            // A assinatura da versão do app evita reaproveitar do cache a imagem padrão antiga depois de uma atualização
            loadDefault(view, MAX_W, MAX_H)
        } else {
            // Troca o arquivo sem reaproveitar o cache de uma imagem de mesmo nome
            Glide.with(view).load(file).signature(com.bumptech.glide.signature.ObjectKey(file.lastModified()))
                .override(MAX_W, MAX_H).centerCrop().error(R.drawable.home_background).into(view)
        }
    }
}
