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

import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.ui.customcontrols.ControlInfoData
import com.matheustgp.brasillauncher.context.ContextExecutor
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.ControlJoystickData
import net.kdt.pojavlaunch.customcontrols.CustomControls

/** Um layout de controles que acompanha o BrasilLauncher. [build] gera o layout no formato do launcher. */
class ControlPreset(
    val id: String,
    val name: String,
    val description: String,
    val build: () -> CustomControls
) {
    /** Nome do arquivo em `controlmap/`. */
    val fileName get() = "$id.json"
}

/**
 * Os layouts de controles do BrasilLauncher. São gerados em código (posições como fração da tela,
 * então se adaptam a qualquer aparelho) e gravados em `controlmap/` pelo [ControlsRepository].
 */
object ControlPresets {
    // Teclas (GLFW) usadas pelos presets
    private const val W = 87
    private const val A = 65
    private const val S = 83
    private const val D = 68
    private const val SPACE = 32
    private const val SHIFT = 340
    private const val CTRL = 341
    private const val ALT = 342
    private const val E = 69
    private const val Q = 81
    private const val F = 70
    private const val T = 84
    private const val ESC = 256
    private const val TAB = 258
    private const val F3 = 292
    private const val F5 = 294
    private const val SHIFT_KEY = SHIFT

    private const val KEYBOARD = ControlData.SPECIALBTN_KEYBOARD
    private const val GUI = ControlData.SPECIALBTN_TOGGLECTRL
    private const val PRI = ControlData.SPECIALBTN_MOUSEPRI
    private const val SEC = ControlData.SPECIALBTN_MOUSESEC
    private const val MOUSE = ControlData.SPECIALBTN_VIRTUALMOUSE
    private const val MID = ControlData.SPECIALBTN_MOUSEMID
    private const val SCROLL_UP = ControlData.SPECIALBTN_SCROLLUP
    private const val SCROLL_DOWN = ControlData.SPECIALBTN_SCROLLDOWN

    private const val BACKGROUND = 0x66000000
    private const val STROKE = -0x1

    val ALL: List<ControlPreset> = listOf(
        ControlPreset("brasil_classico", AppStrings.get(R.string.bl_classico), AppStrings.get(R.string.bl_direcional_a_esquerda_e_acoes_a)) { classic(mirrored = false) },
        ControlPreset("brasil_joystick", "Joystick", AppStrings.get(R.string.bl_joystick_analogico_para_andar_com_poucos)) { joystick() },
        ControlPreset("brasil_combate", AppStrings.get(R.string.bl_combate), AppStrings.get(R.string.bl_ataque_e_uso_grandes_correr_e)) { combat() },
        ControlPreset("brasil_construcao", AppStrings.get(R.string.bl_construcao), AppStrings.get(R.string.bl_hotbar_por_rolagem_pegar_bloco_voar)) { building() },
        ControlPreset("brasil_canhoto", AppStrings.get(R.string.bl_canhoto), AppStrings.get(R.string.bl_o_layout_classico_espelhado_direcional_a)) { classic(mirrored = true) },
        ControlPreset("brasil_bedrock", "Bedrock", AppStrings.get(R.string.bl_arranjo_do_padrao_do_launcher_com)) { bedrock() },
        ControlPreset("brasil_bedrock_touch", "Bedrock Touch", AppStrings.get(R.string.bl_bedrock_touch_desc)) { bedrockTouch() },
        // O controlador próprio (pacote horizontouch): o arquivo é só um layout vazio que marca a escolha
        ControlPreset(com.matheustgp.brasillauncher.horizontouch.HorizonTouch.PRESET_ID, AppStrings.get(R.string.bl_htouch_titulo), AppStrings.get(R.string.bl_htouch_desc)) {
            layout(AppStrings.get(R.string.bl_htouch_titulo), false) {}
        }
    )

    // ------------------------------------------------------------------------------------------ layouts

    /** Direcional (W/A/S/D) de um lado e ações do outro; [mirrored] troca os lados. */
    private fun classic(mirrored: Boolean) = layout(AppStrings.get(R.string.bl_classico), mirrored) {
        topBar(this)
        dpad(this, left = 0.05f, top = 0.52f)
        button("▲ Pular", SPACE, 0.88f, 0.50f, 70f, 70f, right = true)
        button(AppStrings.get(R.string.bl_agachar), SHIFT, 0.88f, 0.74f, 70f, 50f, right = true)
        button(AppStrings.get(R.string.bl_bater), PRI, 0.75f, 0.74f, 70f, 70f, right = true)
        button(AppStrings.get(R.string.bl_usar), SEC, 0.75f, 0.50f, 70f, 70f, right = true)
        button("E", E, 0.90f, 0.30f, 45f, 45f, right = true)
        button("Q", Q, 0.78f, 0.30f, 45f, 45f, right = true)
    }

    private fun joystick() = layout("Joystick", false) {
        topBar(this)
        joystick(AppStrings.get(R.string.bl_mover), 0.04f, 0.50f, 140f)
        button("▲ Pular", SPACE, 0.90f, 0.55f, 75f, 75f, right = true)
        button(AppStrings.get(R.string.bl_agachar), SHIFT, 0.90f, 0.80f, 75f, 45f, right = true)
        button(AppStrings.get(R.string.bl_bater), PRI, 0.78f, 0.78f, 70f, 70f, right = true)
        button(AppStrings.get(R.string.bl_usar), SEC, 0.78f, 0.52f, 70f, 70f, right = true)
        button("E", E, 0.90f, 0.32f, 45f, 45f, right = true)
        button("◀", SCROLL_UP, 0.40f, 0.90f, 45f, 40f)
        button("▶", SCROLL_DOWN, 0.52f, 0.90f, 45f, 40f)
    }

    private fun combat() = layout(AppStrings.get(R.string.bl_combate), false) {
        topBar(this)
        dpad(this, left = 0.04f, top = 0.50f)
        button(AppStrings.get(R.string.bl_correr), CTRL, 0.04f, 0.34f, 70f, 40f)
        button(AppStrings.get(R.string.bl_bater), PRI, 0.86f, 0.62f, 100f, 100f, right = true)
        button(AppStrings.get(R.string.bl_usar), SEC, 0.70f, 0.70f, 80f, 80f, right = true)
        button("▲ Pular", SPACE, 0.90f, 0.40f, 70f, 55f, right = true)
        button(AppStrings.get(R.string.bl_agachar), SHIFT, 0.74f, 0.44f, 70f, 45f, right = true)
        button("Q", Q, 0.58f, 0.46f, 45f, 45f, right = true)
        button("F", F, 0.58f, 0.62f, 45f, 45f, right = true)
        button("◀", SCROLL_UP, 0.40f, 0.90f, 45f, 40f)
        button("▶", SCROLL_DOWN, 0.52f, 0.90f, 45f, 40f)
    }

    private fun building() = layout(AppStrings.get(R.string.bl_construcao), false) {
        topBar(this)
        dpad(this, left = 0.04f, top = 0.50f)
        button("Voar ▲", SPACE, 0.90f, 0.62f, 70f, 70f, right = true)
        button(AppStrings.get(R.string.bl_descer), SHIFT, 0.90f, 0.84f, 70f, 45f, right = true)
        button(AppStrings.get(R.string.bl_quebrar), PRI, 0.76f, 0.80f, 75f, 75f, right = true)
        button(AppStrings.get(R.string.bl_colocar), SEC, 0.76f, 0.56f, 75f, 75f, right = true)
        button(AppStrings.get(R.string.bl_pegar), MID, 0.62f, 0.56f, 60f, 45f, right = true)
        button("E", E, 0.90f, 0.40f, 45f, 45f, right = true)
        button("◀ Item", SCROLL_UP, 0.35f, 0.90f, 70f, 40f)
        button("Item ▶", SCROLL_DOWN, 0.50f, 0.90f, 70f, 40f)
        button("Ctrl", CTRL, 0.04f, 0.34f, 55f, 40f)
    }

    /** Arranjo do layout padrão do launcher, com os botões desenhados como teclas ([KeySkins]). */
    private fun bedrock() = layout("Bedrock", false) {
        val u = 46f
        // Topo à esquerda: duas linhas de três teclas
        key("esc", "ESC", ESC, 0.02f, 0.03f, u, h = 40f)
        key("f3", "F3", F3, 0.075f, 0.03f, u, h = 40f)
        key("f5", "F5", F5, 0.13f, 0.03f, u, h = 40f)
        key("tab", "TAB", TAB, 0.02f, 0.15f, u, h = 40f)
        key("lt", "T", T, 0.075f, 0.15f, u, h = 40f)
        key("blank", "⌨", KEYBOARD, 0.13f, 0.15f, u, h = 40f)
        // Topo à direita
        key("blank", "Mouse", MOUSE, 0.91f, 0.03f, 60f, right = true)
        key("blank", "GUI", GUI, 0.985f, 0.03f, 50f, right = true)
        // Ctrl e Alt
        key("ctrl", "Ctrl", CTRL, 0.02f, 0.31f, 60f, h = 36f)
        key("alt", "Alt", ALT, 0.09f, 0.31f, 60f, h = 36f)
        // Direcional 3x3 (W/A/S/D), com diagonais
        val gx = 0.062f
        val gy = 0.125f
        val left = 0.05f
        val top = 0.52f
        fun pad(col: Int, row: Int, skin: String, name: String, keys: IntArray) =
            key(skin, name, keys, left + gx * col, top + gy * row, 44f, h = 40f, swipe = true)
        pad(0, 0, "blank", "◤", intArrayOf(A, W)); pad(1, 0, "up", "▲", intArrayOf(W)); pad(2, 0, "blank", "◥", intArrayOf(W, D))
        pad(0, 1, "left", "◀", intArrayOf(A)); pad(2, 1, "right", "▶", intArrayOf(D))
        pad(0, 2, "blank", "◣", intArrayOf(S, A)); pad(1, 2, "down", "▼", intArrayOf(S)); pad(2, 2, "blank", "◢", intArrayOf(D, S))
        // Direita: bater/usar, pular/agachar e E
        key("blank2", "PRI", PRI, 0.83f, 0.60f, 70f, right = true)
        key("blank2", "SEC", SEC, 0.91f, 0.60f, 70f, right = true)
        key("blank2", AppStrings.get(R.string.bl_pular), SPACE, 0.83f, 0.78f, 70f, right = true)
        key("shift", AppStrings.get(R.string.bl_agachar), SHIFT_KEY, 0.91f, 0.78f, 70f, right = true)
        key("le", "E", E, 0.91f, 0.42f, u, h = 40f, right = true)
    }

    /**
     * Toque estilo Minecraft Bedrock, com os botões no estilo XML ([KeySkins.xmlSkins]): direcional à esquerda, ícones à
     * direita e uma barra no topo. Posições como fração da tela (medidas numa captura de 1334 x 668).
     */
    /**
     * Layout "Bedrock Touch". Se existir `assets/controls/brasil_bedrock_touch.json` (o layout ajustado à mão no editor),
     * ele é o preset; sem o arquivo (ou se estiver ilegível) usa o arranjo gerado em código abaixo.
     */
    private fun bedrockTouch(): CustomControls = runCatching {
        ContextExecutor.getApplication().assets.open("controls/brasil_bedrock_touch.json").bufferedReader().use {
            Tools.GLOBAL_GSON.fromJson(it, CustomControls::class.java)
        }
    }.getOrNull()?.takeIf { it.mControlDataList != null && it.mJoystickDataList != null && it.mDrawerDataList != null }
        ?: bedrockTouchFromCode()

    private fun bedrockTouchFromCode() = layout("Bedrock Touch", false) {
        val menuKey = ControlData.SPECIALBTN_MENU
        // Barra do topo: câmera (F5), chat (T), pausa (Esc), menu do launcher e lista de jogadores (Tab)
        val top = 0.04f
        val bar = 38f
        key("xml_person", "F5", F5, 0.405f, top, bar, bar)
        key("xml_chat", "T", T, 0.444f, top, bar, bar)
        key("xml_pause", "ESC", ESC, 0.484f, top, bar, bar)
        key("xml_gear", "Menu", menuKey, 0.525f, top, bar, bar)
        key("xml_blank", "TAB", TAB, 0.564f, top, bar, bar)
        // Canto superior esquerdo: depuração (F3)
        key("xml_more", "F3", F3, 0.012f, 0.03f, 38f, 28f)
        // Direcional em botões (W/A/S/D e diagonais) à esquerda, no lugar do joystick da captura
        val cell = 40f
        val gx = 0.048f
        val gy = 0.108f
        val left = 0.056f
        val padTop = 0.576f
        fun pad(col: Int, row: Int, skin: String, name: String, keys: IntArray) =
            key(skin, name, keys, left + gx * col, padTop + gy * row, cell, cell, swipe = true)
        pad(0, 0, "xml_blank", "◤", intArrayOf(A, W)); pad(1, 0, "xml_up", "▲", intArrayOf(W)); pad(2, 0, "xml_blank", "◥", intArrayOf(W, D))
        pad(0, 1, "xml_left", "◀", intArrayOf(A)); pad(2, 1, "xml_right", "▶", intArrayOf(D))
        pad(0, 2, "xml_blank", "◣", intArrayOf(S, A)); pad(1, 2, "xml_down", "▼", intArrayOf(S)); pad(2, 2, "xml_blank", "◢", intArrayOf(D, S))
        // Direita: mirar/usar (cima), atacar, pular, agachar, correr (alternar) e inventário
        key("xml_aim", "SEC", SEC, 0.885f, 0.434f, 58f, 58f)
        key("xml_attack", "PRI", PRI, 0.765f, 0.546f, 57f, 57f)
        key("xml_jump", "▲", SPACE, 0.885f, 0.674f, 58f, 58f)
        key("xml_sprint", "»", CTRL, 0.697f, 0.696f, 38f, 38f)
        buttons.last().isToggle = true
        key("xml_sneak", "▼", SHIFT, 0.785f, 0.763f, 43f, 43f)
        key("xml_more", "E", E, 0.712f, 0.868f, 30f, 30f)
    }

    // ------------------------------------------------------------------------------------------ blocos reutilizáveis

    /** Botões do topo da tela, comuns a todos os layouts. */
    private fun topBar(builder: Builder) = with(builder) {
        button("ESC", ESC, 0.02f, 0.03f, 55f, 32f)
        button("F3", F3, 0.10f, 0.03f, 45f, 32f)
        button("F5", F5, 0.17f, 0.03f, 45f, 32f)
        button("T", T, 0.24f, 0.03f, 40f, 32f)
        button("TAB", TAB, 0.30f, 0.03f, 50f, 32f)
        button("⌨", KEYBOARD, 0.80f, 0.03f, 45f, 32f, right = true)
        button("Mouse", MOUSE, 0.90f, 0.03f, 62f, 32f, right = true)
        button("GUI", GUI, 0.98f, 0.03f, 50f, 32f, right = true)
    }

    /** Direcional com setas e diagonais: ▲ ▼ ◀ ▶ + ◤ ◥ ◣ ◢. */
    private fun dpad(builder: Builder, left: Float, top: Float) = with(builder) {
        val size = 46f
        val gx = 0.073f
        val gy = 0.135f
        fun at(col: Int, row: Int, name: String, keys: IntArray) =
            button(name, keys, left + gx * col, top + gy * row, size, size, swipe = true)
        at(0, 0, "◤", intArrayOf(A, W)); at(1, 0, "▲", intArrayOf(W)); at(2, 0, "◥", intArrayOf(W, D))
        at(0, 1, "◀", intArrayOf(A)); at(2, 1, "▶", intArrayOf(D))
        at(0, 2, "◣", intArrayOf(S, A)); at(1, 2, "▼", intArrayOf(S)); at(2, 2, "◢", intArrayOf(D, S))
    }

    // ------------------------------------------------------------------------------------------ construção do layout

    /** Monta um [CustomControls]; com [mirrored], todas as posições horizontais são espelhadas. */
    private fun layout(title: String, mirrored: Boolean, block: Builder.() -> Unit): CustomControls {
        val builder = Builder(mirrored)
        builder.block()

        val controls = CustomControls(builder.buttons, ArrayList(), builder.joysticks, ControlInfoData().apply {
            name = if (mirrored) "$title (canhoto)" else title
            author = "Matheus TGP"
            version = "1"
            desc = AppStrings.get(R.string.bl_layout_do_brasillauncher)
        })
        controls.scaledAt = 100f
        return controls
    }

    private class Builder(private val mirrored: Boolean) {
        val buttons = ArrayList<ControlData>()
        val joysticks = ArrayList<ControlJoystickData>()

        /**
         * @param fx posição horizontal, de 0 a 1 da largura da tela (da esquerda, ou da direita se [right])
         * @param fy posição vertical, de 0 a 1 da altura da tela
         * @param right `true` quando [fx] é a posição da borda DIREITA do botão
         */
        fun button(
            name: String, key: Int, fx: Float, fy: Float, w: Float, h: Float,
            right: Boolean = false, swipe: Boolean = false
        ) = button(name, intArrayOf(key), fx, fy, w, h, right, swipe)

        fun button(
            name: String, keys: IntArray, fx: Float, fy: Float, w: Float, h: Float,
            right: Boolean = false, swipe: Boolean = false
        ) {
            val (x, y) = position(fx, fy, right)
            buttons += ControlData(
                name, keys, x, y, w, h, false, 1f, BACKGROUND, STROKE, 1f, 25f, true, true, swipe, false
            )
        }

        /** Botão desenhado como a tecla [skin]; sem [h], a altura segue a proporção da imagem. */
        fun key(
            skin: String, name: String, key: Int, fx: Float, fy: Float, w: Float,
            h: Float? = null, right: Boolean = false, swipe: Boolean = false
        ) = key(skin, name, intArrayOf(key), fx, fy, w, h, right, swipe)

        fun key(
            skin: String, name: String, keys: IntArray, fx: Float, fy: Float, w: Float,
            h: Float? = null, right: Boolean = false, swipe: Boolean = false
        ) {
            val height = h ?: (w * KeySkins.aspect(skin)).let { if (it > 0f) it else w }
            button(name, keys, fx, fy, w, height, right, swipe)
            buttons.last().keySkin = skin
        }

        fun joystick(name: String, fx: Float, fy: Float, size: Float, bg: Int = BACKGROUND, stroke: Int = STROKE) {
            val (x, y) = position(fx, fy, false)
            joysticks += ControlJoystickData().apply {
                this.name = name
                keycodes = intArrayOf(W, A, S, D)
                dynamicX = x
                dynamicY = y
                width = size
                height = size
                forwardLock = true
                opacity = 1f
                bgColor = bg
                strokeColor = stroke
                strokeWidth = 1f
                displayInGame = true
                displayInMenu = true
            }
        }

        /** Expressões de posição do launcher; no modo espelhado o lado esquerdo vira o direito e vice-versa. */
        private fun position(fx: Float, fy: Float, right: Boolean): Pair<String, String> {
            val fromRight = right != mirrored
            val xf = if (mirrored) 1f - fx else fx
            val x = if (fromRight) "$xf * \${screen_width} - \${width}" else "$xf * \${screen_width}"
            val y = "$fy * \${screen_height}"
            return x to y
        }
    }
}
