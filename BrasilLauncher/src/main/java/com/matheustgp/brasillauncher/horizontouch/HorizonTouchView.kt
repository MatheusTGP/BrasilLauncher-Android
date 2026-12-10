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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.matheustgp.brasillauncher.setting.AllSettings
import net.kdt.pojavlaunch.GrabListener
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import net.kdt.pojavlaunch.customcontrols.ControlButtonMenuListener
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.ControlLayout
import com.matheustgp.brasillauncher.GameActivity
import com.matheustgp.brasillauncher.controls.AutoClick
import com.matheustgp.brasillauncher.controls.ControlsOpacity
import com.matheustgp.brasillauncher.controls.KeySkins
import android.graphics.drawable.Drawable
import org.lwjgl.glfw.CallbackBridge
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * O controle "Toque Horizon": a camada de toque que fica por cima do jogo e recria os controles do Horizon/Starling
 * (que imitam os do Minecraft Bedrock).
 *
 * Cada dedo ganha um papel quando encosta (joystick ou D-pad, um botão, ou olhar pelo mundo) e fica com ele até sair,
 * então andar, olhar e apertar nunca roubam o dedo um do outro — a mesma regra do `touch.rs` do Starling:
 * - arrastar fora dos botões gira a câmera;
 * - nos esquemas "tocar para interagir", um toque rápido no mundo usa o item e segurar parado [HOLD_MS] quebra;
 * - nos esquemas com mira, arrastar o botão de atacar também gira a câmera.
 *
 * Só aparece com o mouse preso (jogando). Em menus, inventário e chat ela some e deixa o toque passar para o jogo,
 * como o cursor de sempre. Os sprites são os do Starling (MIT), desenhados sem suavizar, como pixel art.
 */
@SuppressLint("ViewConstructor")
class HorizonTouchView(
    context: Context,
    /** O botão de opções (engrenagem) foi tocado. */
    private val onOpenSettings: () -> Unit
) : View(context), GrabListener {

    var settings: HorizonTouchSettings = HorizonTouchSettings.load()
        set(value) { field = value; resetFingers(); invalidate() }

    private val input = HorizonInput()
    private val handler = Handler(Looper.getMainLooper())
    private val sprites = HashMap<String, Bitmap?>()
    private val spritePaint = Paint().apply { isFilterBitmap = false }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(2f, 1f, 1f, Color.argb(220, 30, 30, 30))
    }
    private val rect = RectF()

    /** Câmera: mesma conta do toque normal do launcher (pixels da tela → movimento do mouse), vezes a do layout. */
    private val baseSensitivity get() = 1.4f * (1080f / max(1, height)) * (AllSettings.mouseSpeed.getValue() / 100f)

    private var grabbing = CallbackBridge.isGrabbing()

    // ---------------------------------------------------------------------------------------------- modo editor

    /**
     * Modo editor ([HorizonTouchEditorActivity]): mostra todos os controles (os escondidos apagados), e o toque
     * seleciona, arrasta e (com pinça) redimensiona em vez de jogar. Nada é enviado ao jogo.
     */
    var editing = false
        set(value) { field = value; resetFingers(); invalidate() }

    /** O controle de fábrica selecionado no editor (ou null). */
    var selected: HorizonControl? = null
        set(value) { field = value; invalidate() }

    /** O botão personalizado selecionado no editor (ou null; nunca junto com [selected]). */
    var selectedCustom: HorizonCustomButton? = null
        set(value) { field = value; invalidate() }

    /** Seleciona um botão personalizado no editor (e avisa o painel). */
    fun selectCustom(b: HorizonCustomButton?) {
        selected = null
        selectedCustom = b
        onSelect?.invoke(null)
    }

    /** A posição (sem espelho) do que está selecionado no editor, que arrastar e a pinça mudam. */
    private fun editPlacement(): HorizonPlacement? =
        selectedCustom?.place ?: selected?.let { settings.storedPlacement(it) }

    private fun selectedRect(out: RectF): RectF? =
        selectedCustom?.let { rectOf(it, out) } ?: selected?.let { rectOf(it, out) }

    /** O editor escolheu outro controle (ou nenhum). */
    var onSelect: ((HorizonControl?) -> Unit)? = null

    /** Uma posição ou tamanho mudou no editor. */
    var onEdited: (() -> Unit)? = null

    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var dragging = false
    private var pinchStartSpan = 0f
    private var pinchStartSize = 0f
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // ---------------------------------------------------------------------------------------------- dedos

    private sealed class Role {
        /** Anda; o vetor é medido a partir de [anchorX]/[anchorY] (centro do joystick, ou onde o dedo encostou). */
        class Move(val anchorX: Float, val anchorY: Float) : Role()
        /** Olha pelo mundo; sem arrastar, um toque rápido usa e segurar quebra. */
        class Look(val startX: Float, val startY: Float, val since: Long) : Role() {
            var dragged = false
            /** Virou "segurar" antes de arrastar: continua quebrando enquanto gira. */
            var committed = false
        }
        /** Segura um botão enquanto o dedo está nele. */
        class Hold(val control: HorizonControl) : Role()
        /** Um botão personalizado sob o dedo (o deslizável pode trocar de botão; [inside] diz se o dedo está nele). */
        class Custom(var button: HorizonCustomButton) : Role() {
            var inside = true
        }
        /** Um botão que agiu ao encostar; nada mais até sair. */
        object Ignore : Role()
        /** Um botão de um toque com passagem do mouse: já agiu ao encostar, e o dedo segue girando a câmera. */
        object Drag : Role()
    }

    private class Finger(var role: Role, var x: Float, var y: Float)

    private val fingers = HashMap<Int, Finger>()
    private var sneakLatched = false
    private var sprintLatched = false
    private var lastDpadSneakTap = 0L
    /** Vetor atual do joystick/D-pad (para desenhar o botão do joystick e as setas apertadas). */
    private var moveVector = floatArrayOf(0f, 0f)
    private var moveFinger: Finger? = null
    /** Botões personalizados que alternam e estão ligados. */
    private val latchedCustom = HashSet<HorizonCustomButton>()
    /** Botões personalizados com clique contínuo rodando (o Runnable de cada um). */
    private val clickers = HashMap<HorizonCustomButton, Runnable>()
    /** O especial "GUI" escondeu os controles (só os botões com GUI continuam, para mostrar de novo). */
    private var controlsHidden = false
    /** Fora do jogo: este gesto começou num botão que aparece nos menus (senão o toque é do cursor). */
    private var menuGesture = false

    init {
        CallbackBridge.addGrabListener(this)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        CallbackBridge.removeGrabListener(this)
        resetFingers()
    }

    override fun onGrabState(isGrabbing: Boolean) {
        post {
            if (grabbing == isGrabbing) return@post
            grabbing = isGrabbing
            // Abriu um menu: solta tudo (senão o jogador volta andando ou quebrando sozinho)
            if (!isGrabbing) resetFingers()
            invalidate()
        }
    }

    /** Solta tudo (Activity pausada: o Android não entrega o "soltar" dos dedos que estavam na tela). */
    fun releaseAll() {
        resetFingers()
        invalidate()
    }

    private fun resetFingers() {
        handler.removeCallbacksAndMessages(null)
        fingers.clear()
        moveFinger = null
        moveVector = floatArrayOf(0f, 0f)
        sneakLatched = false
        sprintLatched = false
        latchedCustom.clear()
        clickers.clear()
        menuGesture = false
        input.releaseAll()
    }

    // ---------------------------------------------------------------------------------------------- geometria

    private val aspect get() = width.toFloat() / max(1, height)

    /** O retângulo (pixels) de um controle no esquema atual, com a escala dos botões e sem sair da tela. */
    private fun rectOf(c: HorizonControl, out: RectF = rect): RectF = rectOf(settings.placement(c), out)

    /** Os personalizados podem ser mais largos que altos ([HorizonCustomButton.widthScale]). */
    private fun rectOf(b: HorizonCustomButton, out: RectF): RectF = rectOf(settings.placement(b), out, b.widthScale)

    private fun rectOf(p: HorizonPlacement, out: RectF, widthScale: Float = 1f): RectF {
        val side = min(p.size * settings.buttonScale, min(aspect, 1f)) * height
        val half = side / 2f
        val halfW = min(half * widthScale, width / 2f)
        val cx = (p.x * width).coerceIn(halfW, width - halfW)
        val cy = (p.y * height).coerceIn(half, height - half)
        out.set(cx - halfW, cy - half, cx + halfW, cy + half)
        return out
    }

    /** Se o botão personalizado aparece agora (no jogo ou nos menus; com "GUI" escondido, só os de GUI). */
    private fun customShown(b: HorizonCustomButton): Boolean {
        if (editing) return true
        if (controlsHidden && !b.has(ControlData.SPECIALBTN_TOGGLECTRL)) return false
        return if (grabbing) b.displayInGame else b.displayInMenu
    }

    /** O controle sob o ponto, ou null (o mundo). Os pequenos primeiro: o agachar do D-pad fica dentro do D-pad. */
    private fun controlAt(x: Float, y: Float): HorizonControl? {
        if (controlsHidden) return null
        val r = RectF()
        for (c in HorizonControl.entries) {
            if (c == HorizonControl.MOVE || !settings.visible(c)) continue
            rectOf(c, r)
            val slackX = r.width() * 0.075f; val slackY = r.height() * 0.075f
            if (x >= r.left - slackX && x <= r.right + slackX && y >= r.top - slackY && y <= r.bottom + slackY) return c
        }
        rectOf(HorizonControl.MOVE, r)
        if (settings.mode == HorizonMode.DPAD) {
            if (r.contains(x, y)) return HorizonControl.MOVE
        } else if (hypot(x - r.centerX(), y - r.centerY()) <= r.width() / 2f * 1.15f) {
            return HorizonControl.MOVE
        }
        if (dynamicAreaContains(x, y)) return HorizonControl.MOVE
        return null
    }

    /** A área onde o joystick dinâmico aparece sob o dedo: do canto do joystick para dentro da tela. */
    private fun dynamicAreaContains(x: Float, y: Float): Boolean {
        if (!settings.dynamicJoystick || settings.mode == HorizonMode.DPAD) return false
        val r = rectOf(HorizonControl.MOVE, RectF())
        val areaH = settings.dynamicAreaY * height
        if (y < r.centerY() - areaH / 2f || y > r.centerY() + areaH / 2f) return false
        val extra = settings.dynamicAreaX * width
        return if (settings.leftHanded) x >= r.left - extra else x <= r.right + extra
    }

    // ---------------------------------------------------------------------------------------------- toque

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (editing) return editTouch(e)
        // Editando os botões do Pojav no jogo: o toque é do editor, não do Toque Horizon
        if ((parent as? ControlLayout)?.modifiable == true) {
            if (fingers.isNotEmpty()) resetFingers()
            return false
        }
        // Fora do jogo (menus, inventário, chat) o toque é do cursor de sempre, menos nos botões que aparecem nos menus
        if (!grabbing) return menuTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                land(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> lift(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> resetFingers()
        }
        updateMovement()
        // Girar a câmera não muda o desenho: só redesenha quando o joystick mexe ou um botão muda
        if (e.actionMasked != MotionEvent.ACTION_MOVE || moveFinger != null) invalidate()
        return true
    }

    /**
     * Fora do jogo: um gesto que começa num botão que aparece nos menus é deste controle até o dedo sair; qualquer
     * outro devolve false logo no começo e o Android entrega o toque ao cursor do jogo.
     */
    private fun menuTouch(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            menuGesture = customAt(e.x, e.y) != null
            if (!menuGesture) return false
        }
        if (!menuGesture) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (customAt(e.getX(i), e.getY(i)) != null) land(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_POINTER_UP -> lift(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lift(e.getPointerId(e.actionIndex))
                fingers.keys.toList().forEach { lift(it) }
                menuGesture = false
            }
        }
        invalidate()
        return true
    }

    /** O controle sob o dedo no editor: inclui os escondidos; entre os que se sobrepõem, o menor (o agachar do D-pad). */
    private fun editHit(x: Float, y: Float): HorizonControl? {
        val r = RectF()
        var best: HorizonControl? = null
        var bestArea = Float.MAX_VALUE
        for (c in HorizonControl.entries) {
            rectOf(c, r)
            val slackX = r.width() * 0.1f; val slackY = r.height() * 0.1f
            if (x < r.left - slackX || x > r.right + slackX || y < r.top - slackY || y > r.bottom + slackY) continue
            val area = r.width() * r.height()
            if (area < bestArea) { best = c; bestArea = area }
        }
        return best
    }

    private fun editTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Os personalizados ficam por cima: têm preferência
                val custom = customAt(e.x, e.y)
                val hit = if (custom == null) editHit(e.x, e.y) else null
                if (custom !== selectedCustom || hit != selected) {
                    selectedCustom = custom
                    selected = hit
                    onSelect?.invoke(hit)
                }
                startDrag(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val p = editPlacement()
                if (p != null && e.pointerCount >= 2) {
                    pinchStartSpan = span(e)
                    pinchStartSize = p.size
                    dragging = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val p = editPlacement() ?: return true
                if (e.pointerCount >= 2 && pinchStartSpan > 0f) {
                    // Pinça: o tamanho acompanha a distância entre os dedos
                    p.size = pinchStartSize * span(e) / pinchStartSpan
                    p.sanitize()
                    onEdited?.invoke()
                } else if (dragging) {
                    var fx = (e.x + dragOffsetX) / max(1, width)
                    if (settings.leftHanded) fx = 1f - fx
                    p.x = fx
                    p.y = (e.y + dragOffsetY) / max(1, height)
                    p.sanitize()
                    onEdited?.invoke()
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Acabou a pinça: o dedo que ficou continua arrastando dali, sem pular
                pinchStartSpan = 0f
                val keep = if (e.actionIndex == 0) 1 else 0
                startDrag(e.getX(keep), e.getY(keep))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; pinchStartSpan = 0f }
        }
        return true
    }

    private fun startDrag(x: Float, y: Float) {
        val r = selectedRect(RectF()) ?: run { dragging = false; return }
        dragOffsetX = r.centerX() - x
        dragOffsetY = r.centerY() - y
        dragging = true
    }

    private fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)

    /** O botão personalizado sob o ponto (eles ficam por cima dos de fábrica), ou null. */
    private fun customAt(x: Float, y: Float, slack: Float = 0.075f): HorizonCustomButton? {
        val r = RectF()
        return settings.customButtons.lastOrNull { b ->
            if (!customShown(b)) return@lastOrNull false
            rectOf(b, r)
            val slackX = r.width() * slack; val slackY = r.height() * slack
            x >= r.left - slackX && x <= r.right + slackX && y >= r.top - slackY && y <= r.bottom + slackY
        }
    }

    /**
     * Aperta ou solta as teclas de um botão personalizado, como o botão do editor padrão (ControlButton): teclas GLFW
     * e os especiais (teclado, esconder controles, mouse virtual, cliques, rolagem e o menu do launcher).
     */
    private fun pressKeys(b: HorizonCustomButton, down: Boolean) {
        for (k in b.keycodes) when (k) {
            0 -> {}
            ControlData.SPECIALBTN_KEYBOARD -> if (down) GameActivity.switchKeyboardState()
            ControlData.SPECIALBTN_TOGGLECTRL -> if (down) { controlsHidden = !controlsHidden; invalidate() }
            ControlData.SPECIALBTN_VIRTUALMOUSE -> if (down) GameActivity.toggleMouse(context)
            ControlData.SPECIALBTN_MOUSEPRI -> input.mouse(HorizonInput.MOUSE_ATTACK, down)
            ControlData.SPECIALBTN_MOUSESEC -> input.mouse(HorizonInput.MOUSE_USE, down)
            ControlData.SPECIALBTN_MOUSEMID -> input.mouse(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_MIDDLE.toInt(), down)
            // Como no ControlButton: a rolagem sai ao soltar
            ControlData.SPECIALBTN_SCROLLUP -> if (!down) CallbackBridge.sendScroll(0.0, -1.0)
            ControlData.SPECIALBTN_SCROLLDOWN -> if (!down) CallbackBridge.sendScroll(0.0, 1.0)
            ControlData.SPECIALBTN_MENU -> if (down) (context as? ControlButtonMenuListener)?.onClickedMenu()
            else -> if (k > 0) input.key(k, down)
        }
    }

    /** Liga ou desliga um botão personalizado: com clique contínuo, aperta e solta sem parar enquanto ligado. */
    private fun setCustom(b: HorizonCustomButton, down: Boolean) {
        if (!AutoClick.isEnabled(b.autoClickCps)) { pressKeys(b, down); return }
        if (down) {
            if (b in clickers) return
            var pressed = false
            val tick = object : Runnable {
                override fun run() {
                    if (clickers[b] !== this) return
                    pressed = !pressed
                    pressKeys(b, pressed)
                    handler.postDelayed(this, AutoClick.halfPeriodMs(b.autoClickCps))
                }
            }
            clickers[b] = tick
            handler.post(tick) // o primeiro clique sai na hora
        } else {
            val tick = clickers.remove(b) ?: return
            handler.removeCallbacks(tick)
            pressKeys(b, false) // nunca deixar a tecla presa
        }
    }

    private fun land(id: Int, x: Float, y: Float) {
        customAt(x, y)?.let { b ->
            if (b.toggle) {
                val on = latchedCustom.add(b)
                if (!on) latchedCustom.remove(b)
                setCustom(b, on)
            } else setCustom(b, true)
            // Fica com o papel mesmo alternando: passagem do mouse e deslizar continuam valendo
            fingers[id] = Finger(Role.Custom(b), x, y)
            return
        }
        val hit = controlAt(x, y)
        val baseRole: Role = when (val c = hit) {
            HorizonControl.MOVE -> if (moveFinger == null) {
                val r = rectOf(HorizonControl.MOVE, RectF())
                val dynamic = settings.dynamicJoystick && settings.mode != HorizonMode.DPAD && !r.contains(x, y)
                Role.Move(if (dynamic) x else r.centerX(), if (dynamic) y else r.centerY())
            } else lookRole(x, y)
            HorizonControl.CHAT -> { input.tapKey(HorizonInput.KEY_CHAT); Role.Ignore }
            HorizonControl.PAUSE -> { input.tapKey(HorizonInput.KEY_PAUSE); Role.Ignore }
            HorizonControl.INVENTORY -> { input.tapKey(HorizonInput.KEY_INVENTORY); Role.Ignore }
            HorizonControl.DEBUG -> { input.tapKey(HorizonInput.KEY_DEBUG); Role.Ignore }
            HorizonControl.PERSPECTIVE -> { input.tapKey(HorizonInput.KEY_PERSPECTIVE); Role.Ignore }
            HorizonControl.OFFHAND -> { input.tapKey(HorizonInput.KEY_OFFHAND); Role.Ignore }
            HorizonControl.SETTINGS -> { post { onOpenSettings() }; Role.Ignore }
            HorizonControl.SPRINT -> if (settings.sprintToggle) {
                sprintLatched = !sprintLatched
                input.key(HorizonInput.KEY_SPRINT, sprintLatched)
                Role.Ignore
            } else Role.Hold(c)
            HorizonControl.SNEAK -> when {
                settings.mode == HorizonMode.DPAD -> {
                    // O centro do D-pad agacha com dois toques
                    val now = SystemClock.uptimeMillis()
                    if (now - lastDpadSneakTap < DOUBLE_TAP_MS) {
                        lastDpadSneakTap = 0L
                        sneakLatched = !sneakLatched
                        input.key(HorizonInput.KEY_SNEAK, sneakLatched)
                    } else lastDpadSneakTap = now
                    Role.Ignore
                }
                settings.sneakToggle -> {
                    sneakLatched = !sneakLatched
                    input.key(HorizonInput.KEY_SNEAK, sneakLatched)
                    Role.Ignore
                }
                else -> Role.Hold(c)
            }
            HorizonControl.JUMP, HorizonControl.ATTACK, HorizonControl.USE, HorizonControl.SHIELD -> Role.Hold(c!!)
            null -> lookRole(x, y)
        }
        // Botões de um toque (chat, inventário, F5...) com passagem do mouse: o dedo continua girando a câmera
        val role = if (baseRole === Role.Ignore && hit != null && hit != HorizonControl.SETTINGS && settings.passThrough(hit)) Role.Drag else baseRole
        val finger = Finger(role, x, y)
        fingers[id] = finger
        if (role is Role.Move) moveFinger = finger
        if (role is Role.Hold) holdControl(role.control, true)
        if (role is Role.Look && worldGestures()) {
            // Parado por HOLD_MS sem arrastar: vira "segurar" (quebrar o bloco na mira)
            handler.postDelayed({
                val f = fingers[id]
                val look = f?.role as? Role.Look ?: return@postDelayed
                if (!look.dragged && look === role) {
                    look.committed = true
                    input.mouse(HorizonInput.MOUSE_ATTACK, true)
                    invalidate()
                }
            }, HOLD_MS)
        }
    }

    private fun lookRole(x: Float, y: Float) = Role.Look(x, y, SystemClock.uptimeMillis())

    /** Tocar e segurar no mundo age (os esquemas de toque, ou os de mira com essa opção ligada). */
    private fun worldGestures() = !settings.crosshair() || settings.crosshairGestures

    private fun move(id: Int, x: Float, y: Float) {
        val f = fingers[id] ?: return
        val dx = x - f.x
        val dy = y - f.y
        f.x = x; f.y = y
        val turns = when (val role = f.role) {
            is Role.Look -> {
                if (!role.dragged && hypot(x - role.startX, y - role.startY) > DRAG_SLOP * height) role.dragged = true
                role.dragged || role.committed
            }
            // Passagem do mouse dos botões de fábrica (o de atacar só nos esquemas com mira, como antes)
            is Role.Hold -> settings.passThrough(role.control) && (role.control != HorizonControl.ATTACK || settings.crosshair())
            Role.Drag -> true
            is Role.Custom -> {
                if (role.button.swipeable) swipe(role, x, y)
                // Passagem do mouse: arrastar no botão gira a câmera (só no jogo; nos menus não há câmera)
                role.button.passThrough && grabbing
            }
            else -> false
        }
        if (turns) {
            val s = baseSensitivity * settings.sensitivity
            input.look(dx * s * settings.sensitivityHorizontal, dy * s * settings.sensitivityVertical)
        }
    }

    /**
     * Deslizável: o dedo que sai do botão solta (o que alterna fica como está) e, ao entrar em outro botão deslizável,
     * aperta aquele — como arrastar o dedo por uma fileira de teclas no editor padrão.
     */
    private fun swipe(role: Role.Custom, x: Float, y: Float) {
        val r = rectOf(role.button, RectF())
        val inside = r.contains(x, y)
        if (inside == role.inside) {
            if (inside) return
            val other = customAt(x, y, 0f)?.takeIf { it.swipeable && it !== role.button } ?: return
            role.button = other
            role.inside = true
            if (other.toggle) { val on = latchedCustom.add(other); if (!on) latchedCustom.remove(other); setCustom(other, on) }
            else setCustom(other, true)
            return
        }
        role.inside = inside
        if (!role.button.toggle) setCustom(role.button, inside)
    }

    private fun lift(id: Int) {
        val f = fingers.remove(id) ?: return
        when (val role = f.role) {
            is Role.Move -> { moveFinger = null }
            is Role.Hold -> holdControl(role.control, false)
            // O que alterna continua ligado até o próximo toque
            is Role.Custom -> if (!role.button.toggle && role.inside) setCustom(role.button, false)
            is Role.Look -> {
                if (role.committed) input.mouse(HorizonInput.MOUSE_ATTACK, false)
                else if (worldGestures() && !role.dragged && SystemClock.uptimeMillis() - role.since < HOLD_MS) {
                    // Um toque rápido no mundo usa o item (colocar bloco, abrir porta, comer...)
                    input.clickMouse(HorizonInput.MOUSE_USE)
                }
            }
            Role.Ignore, Role.Drag -> {}
        }
    }

    private fun holdControl(c: HorizonControl, down: Boolean) {
        when (c) {
            HorizonControl.JUMP -> input.key(HorizonInput.KEY_JUMP, down)
            HorizonControl.SNEAK -> input.key(HorizonInput.KEY_SNEAK, down)
            HorizonControl.SPRINT -> input.key(HorizonInput.KEY_SPRINT, down)
            HorizonControl.ATTACK -> input.mouse(HorizonInput.MOUSE_ATTACK, down)
            HorizonControl.USE, HorizonControl.SHIELD -> input.mouse(HorizonInput.MOUSE_USE, down)
            else -> {}
        }
    }

    /** Vetor do joystick/D-pad a partir do dedo que anda, e as teclas WASD (e correr pela borda). */
    private fun updateMovement() {
        val f = moveFinger
        val role = f?.role as? Role.Move
        if (f == null || role == null) {
            moveVector = floatArrayOf(0f, 0f)
            input.move(0f, 0f)
            if (settings.sprintWithJoystick && !sprintLatched) input.key(HorizonInput.KEY_SPRINT, false)
            return
        }
        val radius = rectOf(HorizonControl.MOVE, RectF()).width() / 2f
        var vx = (f.x - role.anchorX) / radius
        var vy = (role.anchorY - f.y) / radius
        if (settings.mode == HorizonMode.DPAD) {
            vx = if (abs(vx) < 1f / 3f) 0f else sign(vx)
            vy = if (abs(vy) < 1f / 3f) 0f else sign(vy)
        }
        // Empurrar para frente além da borda corre; voltar para dentro para
        // Com folga: depois de correr, só para quando o dedo volta bem para dentro (senão o campo de visão pisca)
        val sprint = vy > (if (input.isDown(HorizonInput.KEY_SPRINT)) 0.85f else 1f)
        val length = max(1f, hypot(vx, vy))
        moveVector = floatArrayOf(vx / length, vy / length)
        input.move(moveVector[0], moveVector[1])
        if (settings.sprintWithJoystick && settings.mode != HorizonMode.DPAD && !sprintLatched) {
            input.key(HorizonInput.KEY_SPRINT, sprint)
        }
    }

    // ---------------------------------------------------------------------------------------------- desenho

    private fun sprite(name: String): Bitmap? = sprites.getOrPut(name) {
        runCatching { context.assets.open("horizon_touch/$name.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    private fun isPressed(c: HorizonControl): Boolean = when (c) {
        HorizonControl.SNEAK -> sneakLatched || fingers.values.any { (it.role as? Role.Hold)?.control == c }
        HorizonControl.SPRINT -> sprintLatched || fingers.values.any { (it.role as? Role.Hold)?.control == c }
        else -> fingers.values.any { (it.role as? Role.Hold)?.control == c }
    }

    override fun onDraw(canvas: Canvas) {
        // Fora do jogo só ficam os botões personalizados que aparecem nos menus
        if (!grabbing && !editing) { drawCustomButtons(canvas); return }
        for (c in HorizonControl.entries) {
            val shown = settings.visible(c)
            if (!shown && !editing) continue
            if (controlsHidden && !editing) continue
            val p = settings.placement(c)
            // Fora do editor vale a opacidade geral dos controles (menu do jogo)
            var alpha = ((if (editing) p.opacity else ControlsOpacity.of(p.opacity)) * 255).toInt().coerceIn(0, 255)
            // No editor, os escondidos aparecem bem apagados e nenhum some de vez (dá para achar e mexer)
            if (editing) alpha = if (shown) alpha.coerceAtLeast(70) else 45
            if (alpha == 0) continue
            spritePaint.alpha = alpha
            val r = rectOf(c, RectF())
            if (editing) {
                val isSelected = c == selected
                outlinePaint.strokeWidth = if (isSelected) 3f * resources.displayMetrics.density else resources.displayMetrics.density
                outlinePaint.color = if (isSelected) Color.rgb(255, 154, 61) else Color.argb(if (shown) 110 else 60, 255, 255, 255)
                canvas.drawRect(r, outlinePaint)
            }
            when (c) {
                HorizonControl.MOVE -> if (settings.mode == HorizonMode.DPAD) drawDpad(canvas, r) else drawStick(canvas, r)
                HorizonControl.SNEAK -> if (settings.mode == HorizonMode.DPAD) {
                    drawSprite(canvas, "dpad_middle", r, null)
                    if (sneakLatched) drawSprite(canvas, "sneak_pressed", r, null) else drawSprite(canvas, "sneak", r, null)
                } else drawButton(canvas, c, r)
                else -> drawButton(canvas, c, r)
            }
        }
        drawCustomButtons(canvas)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val skinDrawables = HashMap<String, Drawable?>()

    private fun skinDrawable(id: String): Drawable? = skinDrawables.getOrPut(id) { KeySkins.drawable(context, id)?.mutate() }

    /** Os botões personalizados: a peça lisa do Horizon com o texto do jogador por cima (como o editor padrão). */
    private fun drawCustomButtons(canvas: Canvas) {
        val r = RectF()
        for (b in settings.customButtons) {
            val p = settings.placement(b)
            var alpha = ((if (editing) p.opacity else ControlsOpacity.of(p.opacity)) * 255).toInt().coerceIn(0, 255)
            if (editing) alpha = alpha.coerceAtLeast(70)
            if (alpha == 0) continue
            rectOf(b, r)
            if (editing) {
                val isSelected = b === selectedCustom
                outlinePaint.strokeWidth = if (isSelected) 3f * resources.displayMetrics.density else resources.displayMetrics.density
                outlinePaint.color = if (isSelected) Color.rgb(255, 154, 61) else Color.argb(110, 255, 255, 255)
                canvas.drawRect(r, outlinePaint)
            }
            if (!customShown(b)) continue
            val pressed = b in latchedCustom || b in clickers ||
                fingers.values.any { val role = it.role as? Role.Custom; role?.button === b && role.inside }
            var showLabel = true
            when (b.style) {
                HorizonCustomButton.STYLE_COLOR -> {
                    // Como o botão do editor padrão: fundo, borda e cantos; apertado fica mais escuro
                    val radius = b.cornerRadius / 100f * min(r.width(), r.height()) / 2f
                    fillPaint.color = b.bgColor
                    fillPaint.alpha = (Color.alpha(b.bgColor) * alpha / 255f).toInt()
                    canvas.drawRoundRect(r, radius, radius, fillPaint)
                    if (pressed) {
                        fillPaint.color = Color.argb(alpha / 2, 0, 0, 0)
                        canvas.drawRoundRect(r, radius, radius, fillPaint)
                    }
                    if (b.strokeWidth > 0f) {
                        strokePaint.color = b.strokeColor
                        strokePaint.alpha = (Color.alpha(b.strokeColor) * alpha / 255f).toInt()
                        strokePaint.strokeWidth = b.strokeWidth * resources.displayMetrics.density
                        val inset = strokePaint.strokeWidth / 2f
                        val inner = RectF(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
                        canvas.drawRoundRect(inner, radius, radius, strokePaint)
                    }
                }
                HorizonCustomButton.STYLE_SKIN -> {
                    val skin = KeySkins.find(b.keySkin)
                    val d = skin?.let { skinDrawable(it.id) }
                    if (d != null) {
                        d.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                        d.state = if (pressed) intArrayOf(android.R.attr.state_pressed) else intArrayOf()
                        d.alpha = if (pressed) alpha * 3 / 4 else alpha
                        d.draw(canvas)
                        // Teclas com símbolo já dizem o que são; só as lisas levam o texto
                        showLabel = skin.blank
                    } else {
                        spritePaint.alpha = alpha
                        drawSprite(canvas, "dpad_middle", r, null)
                    }
                }
                else -> {
                    spritePaint.alpha = alpha
                    drawSprite(canvas, "dpad_middle", r, null)
                    if (pressed) { spritePaint.alpha = alpha / 2; drawSprite(canvas, "dpad_middle", r, null) }
                }
            }
            if (!showLabel || b.label.isEmpty()) continue
            // Texto do tamanho que couber: até 40% da altura, e encolhe se for largo demais
            labelPaint.alpha = alpha
            labelPaint.textSize = r.height() * 0.4f
            val maxWidth = r.width() * 0.84f
            val w = labelPaint.measureText(b.label)
            if (w > maxWidth) labelPaint.textSize *= maxWidth / w
            canvas.drawText(b.label, r.centerX(), r.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f, labelPaint)
        }
    }

    private fun drawButton(canvas: Canvas, c: HorizonControl, r: RectF) {
        val pressed = isPressed(c)
        val name = when (c) {
            HorizonControl.JUMP -> "jump"
            HorizonControl.SNEAK -> "sneak"
            HorizonControl.ATTACK -> "attack"
            HorizonControl.USE -> "use"
            HorizonControl.CHAT -> "chat"
            HorizonControl.PAUSE -> "pause"
            HorizonControl.INVENTORY -> "inventory"
            HorizonControl.DEBUG -> "debug"
            HorizonControl.PERSPECTIVE -> "camera"
            HorizonControl.OFFHAND -> "offhand"
            else -> null
        }
        if (name != null) {
            drawSprite(canvas, if (pressed) "${name}_pressed" else name, r, name)
            return
        }
        // Sem sprite no Starling (ele desenha só o texto): a peça lisa com um símbolo
        drawSprite(canvas, "dpad_middle", r, null)
        if (pressed) { spritePaint.alpha = spritePaint.alpha / 2; drawSprite(canvas, "dpad_middle", r, null) }
        val label = when (c) {
            HorizonControl.SPRINT -> "»"
            HorizonControl.SETTINGS -> "⚙"
            HorizonControl.SHIELD -> "◈"
            else -> ""
        }
        labelPaint.alpha = spritePaint.alpha
        labelPaint.textSize = r.height() * 0.5f
        canvas.drawText(label, r.centerX(), r.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f, labelPaint)
    }

    private fun drawSprite(canvas: Canvas, name: String, r: RectF, fallback: String?) {
        val bmp = sprite(name) ?: fallback?.let { sprite(it) } ?: return
        canvas.drawBitmap(bmp, null, r, spritePaint)
    }

    private fun drawStick(canvas: Canvas, base: RectF) {
        val role = moveFinger?.role as? Role.Move
        // Joystick dinâmico: a base vai para onde o dedo encostou
        val cx = role?.anchorX ?: base.centerX()
        val cy = role?.anchorY ?: base.centerY()
        val half = base.width() / 2f
        val frame = RectF(cx - half, cy - half, cx + half, cy + half)
        drawSprite(canvas, "stick", frame, null)
        val knobHalf = half * 0.42f
        val kx = cx + moveVector[0] * (half - knobHalf)
        val ky = cy - moveVector[1] * (half - knobHalf)
        drawSprite(canvas, "stick_knob", RectF(kx - knobHalf, ky - knobHalf, kx + knobHalf, ky + knobHalf), null)
    }

    private fun drawDpad(canvas: Canvas, r: RectF) {
        val cell = r.width() / 3f
        fun at(col: Int, row: Int) = RectF(r.left + cell * col, r.top + cell * row, r.left + cell * (col + 1), r.top + cell * (row + 1))
        val (vx, vy) = moveVector[0] to moveVector[1]
        drawSprite(canvas, if (vy > 0) "dpad_up_pressed" else "dpad_up", at(1, 0), "dpad_up")
        drawSprite(canvas, if (vy < 0) "dpad_down_pressed" else "dpad_down", at(1, 2), "dpad_down")
        drawSprite(canvas, if (vx < 0) "dpad_left_pressed" else "dpad_left", at(0, 1), "dpad_left")
        drawSprite(canvas, if (vx > 0) "dpad_right_pressed" else "dpad_right", at(2, 1), "dpad_right")
    }

    companion object {
        /** Um toque no mundo parado por este tempo vira "segurar" (quebrar). */
        const val HOLD_MS = 350L
        /** Dois toques no centro do D-pad mais perto que isto alternam o agachar. */
        const val DOUBLE_TAP_MS = 300L
        /** Um dedo que anda mais que isto (fração da altura da tela) gira a câmera em vez de ser um toque. */
        const val DRAG_SLOP = 0.018f
    }
}
