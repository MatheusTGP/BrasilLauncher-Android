package com.matheustgp.brasillauncher.controls

/**
 * Clique contínuo de um botão do editor de controles: enquanto o botão está pressionado, as teclas dele são
 * apertadas e soltas várias vezes por segundo (CPS). Matemática pura, sem Android, para poder ser testada na JVM.
 */
object AutoClick {
    const val OFF = 0
    const val MIN_CPS = 1

    /** Acima disso o jogo começa a perder cliques (um tick do Minecraft dura 50 ms). */
    const val MAX_CPS = 20
    const val DEFAULT_CPS = 10

    @JvmStatic
    fun isEnabled(cps: Int): Boolean = cps > OFF

    /** Limita o valor ao intervalo aceito (valores salvos por versões futuras ou editados à mão). */
    @JvmStatic
    fun clamp(cps: Int): Int = cps.coerceIn(MIN_CPS, MAX_CPS)

    /** Tempo, em ms, entre apertar e soltar (e entre soltar e apertar de novo): um clique completo dura o dobro. */
    @JvmStatic
    fun halfPeriodMs(cps: Int): Long = 500L / clamp(cps)
}
