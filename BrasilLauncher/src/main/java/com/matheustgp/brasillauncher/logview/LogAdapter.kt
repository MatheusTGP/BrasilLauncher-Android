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

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Desenha as linhas visíveis do log, cada uma na cor da sua gravidade; quem não está na tela nem é criado. */
class LogAdapter(private val onLongClick: (LogLine) -> Unit) : RecyclerView.Adapter<LogAdapter.Holder>() {
    private val items = ArrayList<LogLine>()
    var textSizeSp = 11f
        set(value) { field = value; notifyDataSetChanged() }
    var query = ""

    class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

    override fun getItemCount() = items.size

    fun item(position: Int): LogLine = items[position]

    fun lastIndexOfLevel(min: LogLevel): Int = items.indexOfLast { it.level >= min }

    /** Troca todo o conteúdo (filtro novo, limpar, primeira carga). */
    fun replaceAll(lines: List<LogLine>) {
        items.clear()
        items.addAll(lines)
        notifyDataSetChanged()
    }

    /** Acrescenta no fim e, se o armazenamento já descartou as mais antigas ([firstKeptId]), tira as mesmas daqui. */
    fun append(lines: List<LogLine>, firstKeptId: Long) {
        var removed = 0
        while (removed < items.size && items[removed].id < firstKeptId) removed++
        if (removed > 0) {
            items.subList(0, removed).clear()
            notifyItemRangeRemoved(0, removed)
        }
        if (lines.isNotEmpty()) {
            val start = items.size
            items.addAll(lines)
            notifyItemRangeInserted(start, lines.size)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val tv = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            typeface = Typeface.MONOSPACE
            val pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1.5f, resources.displayMetrics).toInt()
            setPadding(0, pad, 0, pad)
            // Sem seleção de texto no TextView (era o que deixava o antigo pesado); toque longo copia a linha
            setTextIsSelectable(false)
            breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        }
        return Holder(tv)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val line = items[position]
        val tv = holder.text
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        tv.setTextColor(colorOf(line.level))
        tv.setTypeface(Typeface.MONOSPACE, if (line.level == LogLevel.FATAL) Typeface.BOLD else Typeface.NORMAL)
        tv.text = if (query.isEmpty()) line.text else highlight(line.text, query)
        tv.setOnLongClickListener { onLongClick(line); true }
    }

    private fun highlight(text: String, query: String): CharSequence {
        val s = SpannableString(text)
        var from = 0
        var n = 0
        while (n < 12) { // o bastante para achar; mais que isso só custa
            val i = text.indexOf(query, from, ignoreCase = true)
            if (i < 0) break
            s.setSpan(BackgroundColorSpan(0x99F2C14E.toInt()), i, i + query.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            from = i + query.length
            n++
        }
        return s
    }

    companion object {
        fun colorOf(level: LogLevel): Int = when (level) {
            LogLevel.DEBUG -> Color.parseColor("#7C7A8C")
            LogLevel.INFO -> Color.parseColor("#D4D0DF")
            LogLevel.WARN -> Color.parseColor("#F2C14E")
            LogLevel.ERROR -> Color.parseColor("#FF6B6B")
            LogLevel.FATAL -> Color.parseColor("#FF4D8D")
        }
    }
}
