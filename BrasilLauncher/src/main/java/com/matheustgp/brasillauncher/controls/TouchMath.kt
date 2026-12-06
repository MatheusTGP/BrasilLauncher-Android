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

package com.matheustgp.brasillauncher.controls

import kotlin.math.hypot

/**
 * Matemática do touchpad sem dependência do Android, para poder ser testada na JVM.
 * Tudo aqui trabalha em pixels de tela, salvo quando dito o contrário.
 */

/**
 * Converte o deslocamento do dedo em "cliques" de rolagem inteiros, sem perder nem repetir nenhum pedaço.
 *
 * O deslocamento é acumulado em pixels; a cada [feed] sai a quantidade de passos inteiros (para o lado de zero) e o
 * resto fica guardado para o próximo movimento. A soma de tudo o que sai, vezes o limiar, mais o resto guardado, é
 * sempre igual a tudo o que entrou.
 *
 * (O código antigo enviava o valor com a parte fracionária e guardava essa mesma fração de novo: cada pedaço era
 * contado duas vezes, e a rolagem passava do ponto.)
 */
class ScrollAccumulator(private val threshold: Float) {
    private var accX = 0.0
    private var accY = 0.0

    /** Passos inteiros de rolagem produzidos pelo último [feed] (negativo = sentido contrário). */
    var ticksX = 0
        private set
    var ticksY = 0
        private set

    /** @return `true` se saiu pelo menos um passo inteiro */
    fun feed(dx: Float, dy: Float): Boolean {
        if (!(threshold > 0f)) { ticksX = 0; ticksY = 0; return false }
        accX += finiteOrZero(dx)
        accY += finiteOrZero(dy)
        ticksX = (accX / threshold).toInt()
        ticksY = (accY / threshold).toInt()
        accX -= ticksX * threshold.toDouble()
        accY -= ticksY * threshold.toDouble()
        return ticksX != 0 || ticksY != 0
    }

    /** Descarta o resto guardado (ao fim de um gesto de rolagem, para não "vazar" para o próximo). */
    fun reset() {
        accX = 0.0
        accY = 0.0
        ticksX = 0
        ticksY = 0
    }

}

/**
 * Decide se uma sequência de toque foi um "toque" (tap): um dedo só, que desce e sobe em pouco tempo sem se afastar
 * do ponto onde desceu. Qualquer outro dedo, afastamento maior que [slopPx] ou demora além de [maxDurationMs] anula.
 *
 * Substitui a detecção por "dois eventos seguidos", que contava como toque um segundo dedo encostando logo depois do
 * primeiro (o início de uma rolagem com dois dedos virava clique), e que usava uma tolerância maior que 30 dp e
 * dependente da densidade da tela.
 */
class TapTracker(private val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS, private val slopPx: Float) {
    private var active = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    fun onDown(x: Float, y: Float, timeMs: Long) {
        active = true
        downX = x
        downY = y
        downTime = timeMs
    }

    /** O dedo principal se moveu para ([x], [y]). */
    fun onMove(x: Float, y: Float) {
        if (active && distance(x, y) > slopPx) active = false
    }

    /** Outro dedo encostou na tela: deixa de ser um toque simples. */
    fun onExtraPointer() {
        active = false
    }

    fun onCancel() {
        active = false
    }

    /** O dedo subiu em ([x], [y]). @return `true` se a sequência inteira foi um toque. */
    fun onUp(x: Float, y: Float, timeMs: Long): Boolean {
        val tap = active && timeMs - downTime in 0..maxDurationMs && distance(x, y) <= slopPx
        active = false
        return tap
    }

    private fun distance(x: Float, y: Float) = hypot((x - downX).toDouble(), (y - downY).toDouble())

    companion object {
        const val DEFAULT_MAX_DURATION_MS = 300L
    }
}

/** Mantém [value] entre [min] e [max]; se o intervalo estiver invertido ou vazio, usa [min]. */
fun clampToRange(value: Float, min: Float, max: Float): Float =
    if (max < min) min else value.coerceIn(min, max)

private fun finiteOrZero(value: Float): Float = if (value.isNaN() || value.isInfinite()) 0f else value
