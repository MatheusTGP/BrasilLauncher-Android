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

import com.google.gson.GsonBuilder
import com.matheustgp.brasillauncher.context.ContextExecutor
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import java.io.File

/*
 * O layout do "Toque Horizon": quais controles existem, onde fica cada um em cada esquema e as escolhas do jogador.
 *
 * Porte do `touch/layout.rs` do Starling (https://github.com/starling-client/starling, MIT, Copyright (c) 2026
 * Ludovic Marie and the Horizon contributors; aviso em assets/horizon_touch/STARLING_LICENSE_MIT.txt). As posições
 * e os valores padrão são os mesmos de lá.
 *
 * Coordenadas: o centro vai de 0 a 1 da tela (largura e altura); o tamanho é uma fração da ALTURA da tela, então um
 * botão continua quadrado em qualquer celular ou tablet.
 */

/** Como o jogador anda e mira (os esquemas do Bedrock). */
enum class HorizonMode {
    /** Joystick anda; atacar e usar agem na mira (o padrão). */
    CROSSHAIR,
    /** Joystick anda; tocar no mundo ataca ou usa. */
    TAP,
    /** D-pad anda; tocar no mundo age (ou na mira, com [HorizonTouchSettings.splitControls]). */
    DPAD
}

/** Os controles. A ordem é o índice em cada linha de [HorizonTouchSettings.layouts]: novos controles vão no fim. */
enum class HorizonControl {
    MOVE, SPRINT, JUMP, SNEAK, ATTACK, USE, CHAT, PAUSE, SETTINGS, INVENTORY, DEBUG, PERSPECTIVE, OFFHAND, SHIELD
}

/** Onde fica um controle: centro (0..1 da tela), tamanho (fração da altura da tela) e opacidade. */
// Todos os parâmetros com padrão: o Kotlin gera um construtor vazio e o Gson completa o que faltar no arquivo
data class HorizonPlacement(
    var x: Float = 0.5f,
    var y: Float = 0.5f,
    var size: Float = 0.15f,
    var opacity: Float = 0.65f
) {
    fun sanitize() {
        size = finiteOr(size, 0.15f).coerceIn(0.045f, 0.45f)
        opacity = finiteOr(opacity, 0.65f).coerceIn(0f, 1f)
        x = finiteOr(x, 0.5f).coerceIn(0.025f, 0.975f)
        y = finiteOr(y, 0.5f).coerceIn(0.025f, 0.975f)
    }
}

/**
 * Um botão criado pelo jogador no editor: uma peça lisa com o texto [label] por cima, que aperta até 4 teclas
 * (códigos GLFW, ou os especiais negativos do editor padrão: -3 clique esquerdo, -4 direito, -6 meio, -7/-8 rolar).
 * A posição vale para todos os esquemas (os botões de fábrica é que têm uma por esquema).
 */
class HorizonCustomButton {
    var label: String = ""
    var keycodes: IntArray = IntArray(KEYS)
    /** Um toque liga, outro desliga (em vez de só enquanto o dedo está em cima). */
    var toggle = false
    /** Passagem do mouse: arrastar o dedo no botão também gira a câmera (como o botão de atacar). */
    var passThrough = false
    /** Deslizável: o dedo pode sair do botão (solta) e entrar em outro deslizável (aperta aquele). */
    var swipeable = false
    /** Cliques por segundo enquanto apertado (PvP); 0 = desligado. Ver controls/AutoClick. */
    var autoClickCps = 0
    var displayInGame = true
    /** Também aparece fora do jogo (menus, inventário, chat), por cima do cursor. */
    var displayInMenu = false

    /** Aparência: [STYLE_HORIZON] (a peça do Horizon), [STYLE_COLOR] (cores e bordas) ou [STYLE_SKIN] (uma tecla). */
    var style = STYLE_HORIZON
    var bgColor = 0x4D000000
    var strokeColor = -1
    /** Espessura da borda em dp. */
    var strokeWidth = 0f
    /** Arredondamento dos cantos, de 0 a 100% da metade do lado menor. */
    var cornerRadius = 0f
    /** Id de uma tecla de controls/KeySkins (com [STYLE_SKIN]). */
    var keySkin: String? = null
    /** Largura em relação à altura (1 = quadrado). */
    var widthScale = 1f

    var place: HorizonPlacement = HorizonPlacement(0.5f, 0.35f, 0.1f)

    fun sanitize() {
        @Suppress("SENSELESS_COMPARISON")
        if (label == null) label = ""
        label = label.take(24)
        @Suppress("SENSELESS_COMPARISON")
        if (keycodes == null) keycodes = IntArray(KEYS)
        if (keycodes.size != KEYS) keycodes = IntArray(KEYS) { keycodes.getOrElse(it) { 0 } }
        @Suppress("SENSELESS_COMPARISON")
        if (place == null) place = HorizonPlacement(0.5f, 0.35f, 0.1f)
        place.sanitize()
        if (style !in STYLE_HORIZON..STYLE_SKIN) style = STYLE_HORIZON
        autoClickCps = if (autoClickCps <= 0) 0 else autoClickCps.coerceIn(1, 20)
        strokeWidth = if (strokeWidth.isFinite()) strokeWidth.coerceIn(0f, 12f) else 0f
        cornerRadius = if (cornerRadius.isFinite()) cornerRadius.coerceIn(0f, 100f) else 0f
        widthScale = if (widthScale.isFinite()) widthScale.coerceIn(0.4f, 5f) else 1f
    }

    /** Tem esta tecla (ou especial) entre as quatro. */
    fun has(code: Int) = keycodes.any { it == code }

    /** Copia só a aparência (copiar e colar estilo). */
    fun copyStyleFrom(o: HorizonCustomButton) {
        style = o.style; bgColor = o.bgColor; strokeColor = o.strokeColor; strokeWidth = o.strokeWidth
        cornerRadius = o.cornerRadius; keySkin = o.keySkin; widthScale = o.widthScale; place.opacity = o.place.opacity
    }

    companion object {
        const val KEYS = 4
        const val STYLE_HORIZON = 0
        const val STYLE_COLOR = 1
        const val STYLE_SKIN = 2
        private val GSON = com.google.gson.Gson()

        /** Uma cópia independente (duplicar, ou editar sem mexer no original até confirmar). */
        fun copyOf(b: HorizonCustomButton): HorizonCustomButton =
            GSON.fromJson(GSON.toJson(b), HorizonCustomButton::class.java).also { it.sanitize() }
    }
}

/** Visibilidade escolhida para um controle: segue o esquema, sempre aparece ou sempre escondido. */
object HorizonVisibility {
    const val FOLLOW_SCHEME = 0
    const val SHOWN = 1
    const val HIDDEN = 2
}

/** As escolhas do jogador, salvas em JSON. Campos que faltam no arquivo ficam com o padrão. */
class HorizonTouchSettings {
    var mode: HorizonMode = HorizonMode.CROSSHAIR
    /** Com [HorizonMode.DPAD]: atacar e usar agem na mira. */
    var splitControls = false
    /** Espelha tudo da esquerda para a direita. */
    var leftHanded = false
    /** Com [HorizonMode.DPAD]: pular e agachar trocam de lugar. */
    var swapJumpSneak = false
    var sprintButton = true
    /** Correr empurrando o joystick além da borda, em vez do botão. */
    var sprintWithJoystick = false
    var offhandButton = false
    var shieldButton = true
    var buttonVisibility = IntArray(CONTROLS)
    /** Uma linha de posições por [HorizonMode], indexada por [HorizonControl]. */
    var layouts: Array<Array<HorizonPlacement>> = defaultLayouts()
    /** Velocidade da câmera ao arrastar (multiplica os dois eixos). */
    var sensitivity = 1f
    var sensitivityHorizontal = 1f
    var sensitivityVertical = 1f
    /** O botão de correr alterna em vez de segurar. */
    var sprintToggle = false
    /** Agachar alterna (toque liga, outro toque desliga), como no Bedrock; desligado, só enquanto segura. */
    var sneakToggle = true
    /** Nos esquemas com mira, tocar e segurar no mundo também ataca e usa (na mira). */
    var crosshairGestures = false
    /** Nos esquemas com mira, arrastar o botão de atacar gira a câmera. */
    var attackButtonLook = true
    /** O joystick aparece onde o dedo encosta, dentro da área dinâmica. */
    var dynamicJoystick = false
    /** Largura da área dinâmica: fração da tela a partir da borda do joystick. */
    var dynamicAreaX = 0.25f
    /** Altura da área dinâmica, centrada no joystick (1 = a tela toda). */
    var dynamicAreaY = 1f
    /** Escala todos os controles sem mudar os tamanhos salvos (0,5 a 2). */
    var buttonScale = 1f
    /** Os botões criados no editor (teclas personalizadas). */
    var customButtons: ArrayList<HorizonCustomButton> = ArrayList()
    /**
     * Passagem do mouse dos botões de fábrica (por [HorizonControl]): arrastar o dedo no botão gira a câmera — mirar o
     * arco segurando "usar", por exemplo. O de atacar usa [attackButtonLook].
     */
    var buttonPassThrough: BooleanArray = defaultPassThrough()

    fun sanitize() {
        @Suppress("SENSELESS_COMPARISON")
        if (buttonPassThrough == null) buttonPassThrough = defaultPassThrough()
        if (buttonPassThrough.size != CONTROLS) {
            val defaults = defaultPassThrough()
            buttonPassThrough = BooleanArray(CONTROLS) { buttonPassThrough.getOrElse(it) { defaults[it] } }
        }
        // O Gson deixa null quando o arquivo é de uma versão sem botões personalizados
        @Suppress("SENSELESS_COMPARISON")
        if (customButtons == null) customButtons = ArrayList()
        customButtons.removeAll { it == null }
        customButtons.forEach { it.sanitize() }
        if (mode != HorizonMode.DPAD) splitControls = false
        if (buttonVisibility.size != CONTROLS) buttonVisibility = IntArray(CONTROLS) { buttonVisibility.getOrElse(it) { 0 } }
        for (i in buttonVisibility.indices) if (buttonVisibility[i] !in 0..2) buttonVisibility[i] = HorizonVisibility.FOLLOW_SCHEME
        // Arquivo de uma versão com menos controles: completa com o padrão
        val defaults = defaultLayouts()
        layouts = Array(HorizonMode.entries.size) { m ->
            val row = layouts.getOrNull(m)
            Array(CONTROLS) { c -> (row?.getOrNull(c) ?: defaults[m][c]).also { it.sanitize() } }
        }
        sensitivity = finiteOr(sensitivity, 1f).coerceIn(0.1f, 3f)
        sensitivityHorizontal = finiteOr(sensitivityHorizontal, 1f).coerceIn(0.1f, 3f)
        sensitivityVertical = finiteOr(sensitivityVertical, 1f).coerceIn(0.1f, 3f)
        buttonScale = finiteOr(buttonScale, 1f).coerceIn(0.5f, 2f)
        dynamicAreaX = finiteOr(dynamicAreaX, 0.25f).coerceIn(0f, 1f)
        dynamicAreaY = finiteOr(dynamicAreaY, 1f).coerceIn(0f, 1f)
    }

    /** Arrastar o dedo neste botão gira a câmera. O joystick nunca (ele anda). */
    fun passThrough(c: HorizonControl): Boolean = when (c) {
        HorizonControl.MOVE -> false
        HorizonControl.ATTACK -> attackButtonLook
        else -> buttonPassThrough[c.ordinal]
    }

    fun setPassThrough(c: HorizonControl, on: Boolean) {
        when (c) {
            HorizonControl.MOVE -> {}
            HorizonControl.ATTACK -> attackButtonLook = on
            else -> buttonPassThrough[c.ordinal] = on
        }
    }

    /** Atacar e usar agem na mira (e não num toque no mundo). */
    fun crosshair() = mode == HorizonMode.CROSSHAIR || splitControls

    fun visible(c: HorizonControl): Boolean {
        when (buttonVisibility[c.ordinal]) {
            HorizonVisibility.SHOWN -> return true
            HorizonVisibility.HIDDEN -> return false
        }
        return when (c) {
            HorizonControl.OFFHAND -> offhandButton
            HorizonControl.SHIELD -> shieldButton && !visible(HorizonControl.USE)
            HorizonControl.ATTACK, HorizonControl.USE -> crosshair()
            HorizonControl.SPRINT -> sprintButton && mode != HorizonMode.DPAD && !sprintWithJoystick
            else -> true
        }
    }

    /** Em que posição o controle é desenhado (pular e agachar podem trocar no D-pad). */
    private fun slot(c: HorizonControl): Int {
        val swap = mode == HorizonMode.DPAD && swapJumpSneak
        return when {
            swap && c == HorizonControl.JUMP -> HorizonControl.SNEAK.ordinal
            swap && c == HorizonControl.SNEAK -> HorizonControl.JUMP.ordinal
            else -> c.ordinal
        }
    }

    /** Onde o controle está no esquema atual, espelhado para canhotos. Devolve uma cópia. */
    fun placement(c: HorizonControl): HorizonPlacement {
        val p = layouts[mode.ordinal][slot(c)].copy()
        if (leftHanded) p.x = 1f - p.x
        return p
    }

    /** Onde um botão personalizado está, espelhado para canhotos. Devolve uma cópia. */
    fun placement(b: HorizonCustomButton): HorizonPlacement {
        val p = b.place.copy()
        if (leftHanded) p.x = 1f - p.x
        return p
    }

    /** A posição salva (sem espelho) que o editor muda. */
    fun storedPlacement(c: HorizonControl): HorizonPlacement = layouts[mode.ordinal][slot(c)]

    fun save() {
        runCatching {
            val file = file()
            val temp = File(file.path + ".tmp")
            temp.writeText(GSON.toJson(this))
            if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        }.onFailure { Logging.e(TAG, "Não salvou o layout: ${it.message}") }
    }

    companion object {
        private const val TAG = "HorizonTouch"
        val CONTROLS = HorizonControl.entries.size
        private val GSON = GsonBuilder().setPrettyPrinting().create()

        private fun file() = File(PathManager.DIR_DATA, "horizon_touch.json")

        /** Usar e escudo já vêm com passagem do mouse: segurar para mirar o arco (ou o escudo) e girar no mesmo dedo. */
        fun defaultPassThrough() = BooleanArray(CONTROLS) {
            it == HorizonControl.USE.ordinal || it == HorizonControl.SHIELD.ordinal
        }

        /** As posições de fábrica do Starling (iguais nos três esquemas, menos o D-pad). */
        fun defaultLayouts(): Array<Array<HorizonPlacement>> {
            fun row() = arrayOf(
                HorizonPlacement(0.13f, 0.76f, 0.32f),   // Andar
                HorizonPlacement(0.72f, 0.78f, 0.105f),  // Correr
                HorizonPlacement(0.92f, 0.78f, 0.16f),   // Pular
                HorizonPlacement(0.81f, 0.86f, 0.115f),  // Agachar
                HorizonPlacement(0.80f, 0.64f, 0.16f),   // Atacar
                HorizonPlacement(0.92f, 0.52f, 0.16f),   // Usar
                HorizonPlacement(0.46f, 0.055f, 0.075f), // Chat
                HorizonPlacement(0.50f, 0.055f, 0.075f), // Pausa
                HorizonPlacement(0.54f, 0.055f, 0.075f), // Opções do toque
                HorizonPlacement(0.73f, 0.95f, 0.075f),  // Inventário
                HorizonPlacement(0.42f, 0.055f, 0.075f), // F3
                HorizonPlacement(0.58f, 0.055f, 0.075f), // F5
                HorizonPlacement(0.80f, 0.96f, 0.075f),  // Trocar de mão
                HorizonPlacement(0.92f, 0.36f, 0.12f)    // Escudo
            )
            val rows = Array(HorizonMode.entries.size) { row() }
            // O D-pad fica onde o joystick fica; agachar vira o centro dele
            rows[HorizonMode.DPAD.ordinal][HorizonControl.SNEAK.ordinal] = HorizonPlacement(0.13f, 0.76f, 0.10f)
            rows[HorizonMode.DPAD.ordinal][HorizonControl.JUMP.ordinal] = HorizonPlacement(0.90f, 0.78f, 0.14f)
            return rows
        }

        /** Lê o arquivo; sem arquivo ou ilegível, o layout padrão do launcher. */
        fun load(): HorizonTouchSettings {
            val settings = runCatching {
                file().takeIf { it.isFile }?.reader()?.use { GSON.fromJson(it, HorizonTouchSettings::class.java) }
            }.onFailure { Logging.e(TAG, "Layout ilegível, usando o padrão: ${it.message}") }.getOrNull() ?: defaults()
            settings.sanitize()
            return settings
        }

        /** Volta tudo ao padrão do launcher e salva. */
        fun reset(): HorizonTouchSettings = defaults().also { it.sanitize(); it.save() }

        /**
         * O layout padrão do BrasilLauncher (`assets/horizon_touch/default_layout.json`: o esquema com mira, a passagem
         * do mouse no pular/usar/escudo e os botões Q, PRI, SEC, M, SHIFT, ESC, INPUT, TAB e GUI). Sem o arquivo, as posições do Starling.
         */
        private fun defaults(): HorizonTouchSettings = runCatching {
            ContextExecutor.getApplication().assets.open(DEFAULT_ASSET).reader().use {
                GSON.fromJson(it, HorizonTouchSettings::class.java)
            }
        }.onFailure { Logging.e(TAG, "Layout padrão ilegível: ${it.message}") }.getOrNull() ?: HorizonTouchSettings()

        private const val DEFAULT_ASSET = "horizon_touch/default_layout.json"

        /** Lê um layout do Toque Horizon de um texto JSON (importação). Lança exceção se não for um. */
        fun fromJson(json: String): HorizonTouchSettings {
            val settings = GSON.fromJson(json, HorizonTouchSettings::class.java)
                ?: throw IllegalArgumentException("Empty Horizon Touch layout")
            settings.sanitize()
            return settings
        }

        /** Uma cópia independente (o editor mexe nela e só grava ao salvar). */
        fun copyOf(settings: HorizonTouchSettings): HorizonTouchSettings = fromJson(GSON.toJson(settings))

        /** O texto JSON do layout (exportação). */
        fun toJson(settings: HorizonTouchSettings): String = GSON.toJson(settings)
    }

    /** Volta as posições do esquema atual para as de fábrica (as dos outros esquemas ficam como estão). */
    fun resetCurrentMode() {
        // As posições do layout padrão do launcher para este esquema (completadas pelas do Starling se faltar algo)
        val defaults = defaults().also { it.sanitize() }
        layouts[mode.ordinal] = defaults.layouts[mode.ordinal]
    }

    /** Um layout do Toque Horizon em JSON tem as posições por esquema ([layouts]); os do Pojav não. */
    object Detect {
        fun isHorizonJson(json: org.json.JSONObject): Boolean = json.has("layouts") && json.has("mode")
    }
}

private fun finiteOr(value: Float, fallback: Float) = if (value.isFinite()) value else fallback
