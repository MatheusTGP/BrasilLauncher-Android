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

package com.matheustgp.brasillauncher.horizontouch

import android.os.Handler
import android.os.Looper
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import org.lwjgl.glfw.CallbackBridge

/**
 * O que o Toque Horizon manda para o jogo. No Horizon os botões viram um controle virtual dentro do próprio jogo; aqui
 * o jogo é o Minecraft Java, então tudo vira tecla e mouse pelo [CallbackBridge] — que já entrega ao GLFW (até a 1.21)
 * ou ao SDL (26.x), do mesmo jeito que os botões comuns dos layouts.
 *
 * Guarda o que está apertado: só manda mudanças (sem repetir "apertou" a cada movimento do dedo) e [releaseAll] solta
 * tudo quando o controle some (menu aberto, jogo pausado), para nenhuma tecla ficar presa.
 */
class HorizonInput {
    private val keysDown = HashSet<Int>()
    private val buttonsDown = HashSet<Int>()
    private val handler = Handler(Looper.getMainLooper())

    /** Aperta ou solta uma tecla (código GLFW), só se mudou. */
    fun key(key: Int, down: Boolean) {
        if (down == (key in keysDown)) return
        if (down) keysDown += key else keysDown -= key
        CallbackBridge.sendKeyPress(key, CallbackBridge.getCurrentMods(), down)
        CallbackBridge.setModifiers(key, down)
    }

    /** Um toque numa tecla: aperta agora e solta no quadro seguinte (o jogo lê o estado uma vez por tick). */
    fun tapKey(key: Int) {
        key(key, true)
        handler.postDelayed({ key(key, false) }, TAP_MS)
    }

    /** Aperta ou solta um botão do mouse (GLFW), só se mudou. */
    fun mouse(button: Int, down: Boolean) {
        if (down == (button in buttonsDown)) return
        if (down) buttonsDown += button else buttonsDown -= button
        CallbackBridge.sendMouseButton(button, down)
    }

    /** Um clique: aperta e solta logo depois (tocar no mundo para usar o item). */
    fun clickMouse(button: Int) {
        mouse(button, true)
        handler.postDelayed({ mouse(button, false) }, TAP_MS)
    }

    /** Gira a câmera (com o mouse preso, um deslocamento do cursor é um giro). */
    fun look(dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        CallbackBridge.mouseX += dx
        CallbackBridge.mouseY += dy
        CallbackBridge.sendCursorPos(CallbackBridge.mouseX, CallbackBridge.mouseY)
    }

    /** As teclas de andar a partir do vetor do joystick ([x] direita, [y] frente, de -1 a 1). */
    fun move(x: Float, y: Float) {
        // Com folga (histerese): o tremor do polegar perto do limite não liga e desliga a tecla a cada toque
        axisKey(LwjglGlfwKeycode.GLFW_KEY_W.toInt(), y)
        axisKey(LwjglGlfwKeycode.GLFW_KEY_S.toInt(), -y)
        axisKey(LwjglGlfwKeycode.GLFW_KEY_D.toInt(), x)
        axisKey(LwjglGlfwKeycode.GLFW_KEY_A.toInt(), -x)
    }

    private fun axisKey(key: Int, value: Float) {
        key(key, value > if (key in keysDown) AXIS_RELEASE else AXIS)
    }

    fun isDown(key: Int) = key in keysDown

    fun releaseAll() {
        handler.removeCallbacksAndMessages(null)
        keysDown.toList().forEach { key(it, false) }
        buttonsDown.toList().forEach { mouse(it, false) }
    }

    companion object {
        /** Quanto o joystick precisa sair do centro, em cada eixo, para apertar a tecla daquele lado (8 direções). */
        const val AXIS = 0.38f
        /** Depois de apertada, a tecla só solta abaixo disto. */
        const val AXIS_RELEASE = 0.28f
        private const val TAP_MS = 60L

        val KEY_JUMP = LwjglGlfwKeycode.GLFW_KEY_SPACE.toInt()
        val KEY_SNEAK = LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT.toInt()
        val KEY_SPRINT = LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL.toInt()
        val KEY_INVENTORY = LwjglGlfwKeycode.GLFW_KEY_E.toInt()
        val KEY_CHAT = LwjglGlfwKeycode.GLFW_KEY_T.toInt()
        val KEY_PAUSE = LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt()
        val KEY_DEBUG = LwjglGlfwKeycode.GLFW_KEY_F3.toInt()
        val KEY_PERSPECTIVE = LwjglGlfwKeycode.GLFW_KEY_F5.toInt()
        val KEY_OFFHAND = LwjglGlfwKeycode.GLFW_KEY_F.toInt()
        val MOUSE_ATTACK = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT.toInt()
        val MOUSE_USE = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT.toInt()
    }
}
