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

package com.matheustgp.brasillauncher.ui.view

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.matheustgp.brasillauncher.R

/**
 * Aviso de tela vazia: um desenho em pixels no centro, um título e uma frase por baixo. O desenho vem do atributo
 * `art` (steve, block, signal) e os textos de `title` e `subtitle`; [show] troca tudo em tempo de execução.
 */
class EmptyStateView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val image = ImageView(context)
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(image, LayoutParams(dp(64f), dp(64f)))
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        titleView.gravity = Gravity.CENTER
        addView(titleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        subtitleView.gravity = Gravity.CENTER
        subtitleView.alpha = 0.65f
        addView(subtitleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        setPadding(dp(24f), 0, dp(24f), 0)

        // TypedArray só é AutoCloseable no Android 12+ (API 31); `.use {}` quebrava no Android 8–11.
        val a = context.obtainStyledAttributes(attrs, R.styleable.EmptyStateView)
        try {
            val art = a.getInt(R.styleable.EmptyStateView_art, 0)
            show(artFor(art), a.getString(R.styleable.EmptyStateView_title).orEmpty(), a.getString(R.styleable.EmptyStateView_subtitle))
        } finally {
            a.recycle()
        }
    }

    private fun artFor(value: Int): Drawable = when (value) {
        1 -> PixelArt.grassBlock()
        2 -> PixelArt.noSignal()
        else -> PixelArt.steve()
    }

    fun show(art: Drawable, title: CharSequence, subtitle: CharSequence?) {
        image.setImageDrawable(art)
        titleView.text = title
        subtitleView.text = subtitle
        subtitleView.visibility = if (subtitle.isNullOrEmpty()) GONE else VISIBLE
    }

    fun showSignal(title: CharSequence, subtitle: CharSequence?) = show(PixelArt.noSignal(), title, subtitle)
}
