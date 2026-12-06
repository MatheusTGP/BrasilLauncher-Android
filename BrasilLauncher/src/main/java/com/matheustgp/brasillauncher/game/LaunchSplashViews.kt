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

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * A animação da tela de carregamento do jogo: uma picareta em pixel art batendo num bloco de pedra que vai rachando
 * (10 estágios, como quebrar um bloco no jogo) conforme o carregamento avança. Tudo desenhado em código, poucos
 * "pixels" grandes: leve até em celular fraco e sem GIF. Só anima enquanto está na tela; [stop] encerra de vez.
 *
 * O progresso: o Minecraft não informa quanto falta, então quem usa marca etapas ([target], lidas do log) e a view
 * caminha até elas com suavidade; entre uma etapa e outra ela avança devagar sozinha, sem passar de 95% até [finish].
 */
class LaunchMiningView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /** Avisado a cada quadro com o progresso mostrado (0..1), para a barra e a porcentagem. */
    var onProgress: ((Float) -> Unit)? = null

    private var target = 0.03f
    private var shown = 0f
    private var running = true
    private var lastFrame = 0L
    private val start = SystemClock.uptimeMillis()

    private val paint = Paint()
    private val rnd = Random(1712)
    /** Tons da pedra (16x16), fixos: o bloco é sempre o mesmo. */
    private val stone = IntArray(256) { 112 + rnd.nextInt(38) }
    /** As rachaduras: pixels que escurecem, em ordem — cada estágio mostra mais deles. */
    private val cracks = buildCracks()

    private class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val color: Int)
    private val particles = ArrayList<Particle>()
    private var lastSwingPhase = 0f
    private var shakeUntil = 0L

    /** Marca uma etapa do carregamento (0..1); nunca volta para trás. */
    fun target(value: Float) {
        target = max(target, value.coerceIn(0f, 1f))
        invalidate()
    }

    /** O jogo abriu: completa o bloco. */
    fun finish() { target = 1f; invalidate() }

    fun stop() { running = false }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; lastFrame = 0L; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); running = false }

    private fun buildCracks(): List<IntArray> {
        // Caminhos aleatórios que saem do lado onde a picareta bate (direita) para dentro do bloco
        val r = Random(99)
        val out = ArrayList<IntArray>()
        val seen = HashSet<Int>()
        repeat(7) { branch ->
            var x = 15 - r.nextInt(2)
            var y = 4 + r.nextInt(9)
            repeat(10 + branch) {
                if (x in 0..15 && y in 0..15 && seen.add(y * 16 + x)) out += intArrayOf(x, y)
                x -= if (r.nextInt(3) == 0) 0 else 1
                y += r.nextInt(3) - 1
            }
        }
        return out
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1000f).coerceAtMost(0.1f)
        lastFrame = now

        // Progresso: vai até a etapa marcada e, parado nela, ainda avança devagar (sem passar de 95% antes do fim)
        val goal = if (target >= 1f) 1f else min(0.95f, max(target, shown))
        shown += (goal - shown) * min(1f, dt * 2.2f)
        if (target < 1f && shown < 0.95f) shown += 0.006f * dt // ~0,6% por segundo enquanto espera a próxima etapa
        shown = shown.coerceIn(0f, 1f)
        onProgress?.invoke(shown)

        // Tudo em "pixels" de jogo: o desenho tem 48x32 unidades
        val unit = floor(min(width / 48f, height / 32f)).coerceAtLeast(1f)
        val ox = (width - 48 * unit) / 2f
        val oy = (height - 32 * unit) / 2f
        val t = (now - start) / 1000f

        // Balanço da picareta (ângulo positivo = horário = para trás, longe do bloco): puxa devagar e desce rápido
        val phase = (t / 0.75f) % 1f
        val angle = when {
            phase < 0.6f -> -20f + 55f * (phase / 0.6f)
            phase < 0.72f -> 35f - 93f * ((phase - 0.6f) / 0.12f)
            else -> -58f + 38f * ((phase - 0.72f) / 0.28f)
        }
        if (lastSwingPhase < 0.72f && phase >= 0.72f) onHit(now)
        lastSwingPhase = phase

        // Bloco (16x16 unidades) com um tremidinho na batida
        val shake = if (now < shakeUntil) (if ((now / 30) % 2 == 0L) unit else -unit) * 0.5f else 0f
        val bx = ox + 8 * unit + shake
        val by = oy + 10 * unit
        for (y in 0 until 16) for (x in 0 until 16) {
            val v = stone[y * 16 + x]
            paint.color = Color.rgb(v, v, v + 4)
            canvas.drawRect(bx + x * unit, by + y * unit, bx + (x + 1) * unit, by + (y + 1) * unit, paint)
        }
        // Sombra embaixo e à direita, como a face do bloco
        paint.color = Color.argb(70, 0, 0, 0)
        canvas.drawRect(bx, by + 15 * unit, bx + 16 * unit, by + 16 * unit, paint)
        canvas.drawRect(bx + 15 * unit, by, bx + 16 * unit, by + 16 * unit, paint)

        // Rachaduras: 10 estágios
        val stage = if (shown < 0.04f) 0 else min(10, 1 + (shown * 10).toInt())
        val count = cracks.size * stage / 10
        paint.color = Color.rgb(28, 28, 30)
        for (i in 0 until count) {
            val (x, y) = cracks[i].let { it[0] to it[1] }
            canvas.drawRect(bx + x * unit, by + y * unit, bx + (x + 1) * unit, by + (y + 1) * unit, paint)
        }

        // Picareta: gira em torno da mão, à direita do bloco
        canvas.save()
        canvas.translate(ox + 38 * unit, oy + 26 * unit)
        canvas.rotate(angle)
        drawPickaxe(canvas, unit)
        canvas.restore()

        // Lascas de pedra e faíscas
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (p.life <= 0f) { it.remove(); continue }
            p.vy += 60f * dt
            p.x += p.vx * dt; p.y += p.vy * dt
            paint.color = p.color
            paint.alpha = (255 * min(1f, p.life * 3f)).toInt()
            val px = ox + p.x * unit; val py = oy + p.y * unit
            canvas.drawRect(px, py, px + unit, py + unit, paint)
        }
        paint.alpha = 255

        if (running) postInvalidateOnAnimation()
    }

    private fun onHit(now: Long) {
        shakeUntil = now + 120
        repeat(6) {
            val spark = it < 2
            particles += Particle(
                x = 24f + rnd.nextFloat() * 2f, y = 13f + rnd.nextFloat() * 8f,
                vx = 6f + rnd.nextFloat() * 14f, vy = -18f - rnd.nextFloat() * 14f,
                life = 0.45f + rnd.nextFloat() * 0.35f,
                color = if (spark) Color.rgb(255, 224, 130) else stone[rnd.nextInt(256)].let { v -> Color.rgb(v, v, v + 4) }
            )
        }
    }

    /** Uma picareta própria (cabo de madeira, cabeça de diamante), com o cabo saindo da origem para cima. */
    private fun drawPickaxe(canvas: Canvas, u: Float) {
        fun px(x: Int, y: Int, color: Int) { paint.color = color; canvas.drawRect(x * u, y * u, (x + 1) * u, (y + 1) * u, paint) }
        val wood = Color.rgb(137, 94, 54); val woodDark = Color.rgb(96, 64, 36)
        for (y in -14..0) { px(-1, y, wood); px(0, y, woodDark) }
        val head = Color.rgb(78, 222, 208); val headDark = Color.rgb(37, 150, 142); val edge = Color.rgb(20, 70, 66)
        // Cabeça em arco, mais grossa no meio e fina nas pontas
        for (x in -8..7) {
            val dx = abs(x + 0.5f)
            val top = -17 + (dx / 3f).toInt()
            val thick = if (dx < 3f) 3 else if (dx < 6f) 2 else 1
            for (k in 0 until thick) px(x, top + k, if (k == 0) head else headDark)
            px(x, top + thick, edge)
        }
    }
}

/**
 * Barra de progresso em segmentos, no estilo da barra de XP do jogo (verde, com divisões e contorno preto).
 */
class XpBarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var progress = 0f
        set(value) { val v = value.coerceIn(0f, 1f); if (v != field) { field = v; invalidate() } }

    private val paint = Paint()
    private val segments = 18

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val border = max(1f, floor(h / 6f))
        paint.color = Color.BLACK
        canvas.drawRect(0f, 0f, width.toFloat(), h, paint)
        val inner = width - border * 2
        val segW = inner / segments
        val filledW = inner * progress
        for (i in 0 until segments) {
            val left = border + i * segW
            val right = left + segW - border
            paint.color = Color.rgb(42, 42, 42)
            canvas.drawRect(left, border, right, h - border, paint)
            val fillRight = min(right, border + filledW)
            if (fillRight > left) {
                paint.color = Color.rgb(126, 200, 50)
                canvas.drawRect(left, border, fillRight, h - border, paint)
                paint.color = Color.rgb(170, 240, 90) // brilho em cima
                canvas.drawRect(left, border, fillRight, border + max(1f, (h - border * 2) / 3f), paint)
            }
        }
    }
}
