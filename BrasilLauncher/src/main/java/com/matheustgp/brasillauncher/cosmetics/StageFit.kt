package com.matheustgp.brasillauncher.cosmetics

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.core.view.doOnLayout

/**
 * Põe a miniatura de um cosmético "em pé" na vitrine: a parte desenhada da imagem (sem a borda transparente) fica
 * centrada na largura e encostada embaixo da view, em cima do pedestal. As miniaturas são 256x256 com o item no meio,
 * então com fitCenter o chapéu ficava flutuando longe do pedestal.
 */
object StageFit {
    /** Área desenhada de cada miniatura, em fração do tamanho da imagem (lida uma vez). */
    private val bounds = HashMap<Int, RectF>()

    /**
     * @param groundPx distância do fundo da view até o centro do pedestal: os "pés" do item ficam nessa altura e o que
     * afunda (rabo, aba) ainda cabe dentro da view, sem ser cortado.
     */
    fun show(view: ImageView, @DrawableRes res: Int, groundPx: Float, maxFill: Float = 0.8f) {
        view.scaleType = ImageView.ScaleType.MATRIX
        view.setImageResource(res)
        val box = bounds.getOrPut(res) { opaqueBounds(view.resources, res) }
        view.doOnLayout {
            val d = view.drawable ?: return@doOnLayout
            val w = (view.width - view.paddingLeft - view.paddingRight).toFloat()
            val h = (view.height - view.paddingTop - view.paddingBottom).toFloat()
            if (w <= 0f || h <= 0f || box.isEmpty) return@doOnLayout
            val iw = d.intrinsicWidth.toFloat()
            val ih = d.intrinsicHeight.toFloat()
            val src = RectF(box.left * iw, box.top * ih, box.right * iw, box.bottom * ih)
            val scale = minOf(w * maxFill / src.width(), (h - groundPx) * maxFill / src.height())
            val sink = minOf(src.height() * scale * SINK, groundPx)
            val m = Matrix()
            m.setScale(scale, scale)
            m.postTranslate(
                view.paddingLeft + (w - src.width() * scale) / 2f - src.left * scale,
                // Afunda um pouco no pedestal: rabos e penas que descem abaixo dos pés não deixam o item flutuando
                view.paddingTop + h - groundPx + sink - src.bottom * scale
            )
            view.imageMatrix = m
        }
    }

    private const val SINK = 0.1f

    private fun opaqueBounds(res: Resources, @DrawableRes id: Int): RectF {
        val bmp: Bitmap = BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false })
            ?: return RectF()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 16) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > b) b = y
            }
        }
        return if (r < 0) RectF() else RectF(l.toFloat() / w, t.toFloat() / h, (r + 1f) / w, (b + 1f) / h)
    }
}
