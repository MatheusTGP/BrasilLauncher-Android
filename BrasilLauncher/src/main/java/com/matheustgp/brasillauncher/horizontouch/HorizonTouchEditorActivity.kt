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
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.activity.BaseActivity
import com.matheustgp.brasillauncher.utils.AppStrings

/**
 * Editor do layout do Toque Horizon: os controles na tela, como no jogo, sobre um cenário de fundo. Tocar seleciona,
 * arrastar move e a pinça muda o tamanho; o painel ajusta tamanho, opacidade, visibilidade e o esquema.
 *
 * Mexe numa cópia do `horizon_touch.json` e só grava ao salvar. As posições são as do esquema escolhido (cada esquema
 * guarda as suas), em frações da tela, então o layout serve em qualquer tamanho de tela.
 */
class HorizonTouchEditorActivity : BaseActivity() {
    private lateinit var settings: HorizonTouchSettings
    private lateinit var touchView: HorizonTouchView
    private var changed = false

    private lateinit var panelBody: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var hintView: TextView
    private lateinit var schemeButton: Button
    private lateinit var controlSection: LinearLayout
    private lateinit var sizeLabel: TextView
    private lateinit var sizeBar: SeekBar
    private lateinit var opacityLabel: TextView
    private lateinit var opacityBar: SeekBar
    private lateinit var visibleSwitch: SwitchCompat
    /** Passagem do mouse de um botão de fábrica (o joystick e a engrenagem não têm). */
    private lateinit var passThroughSwitch: SwitchCompat
    private lateinit var customSection: LinearLayout
    /** Evita que mudar os controles do painel por código conte como edição. */
    private var binding = false

    private val controlNames: Array<String> by lazy { resources.getStringArray(R.array.bl_htouch_controles) }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = HorizonTouchSettings.copyOf(HorizonTouchSettings.load())

        val root = FrameLayout(this)
        root.addView(SceneView(this), match())
        touchView = HorizonTouchView(this) {}.apply {
            settings = this@HorizonTouchEditorActivity.settings
            editing = true
            onSelect = { bindSelection() }
            onEdited = { changed = true; bindSelection() }
        }
        root.addView(touchView, match())
        root.addView(buildPanel(), FrameLayout.LayoutParams(dp(300f), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            topMargin = dp(56f)
        })
        setContentView(root)
        bindSelection()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = askToExit()
        })
    }

    private fun match() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    override fun shouldIgnoreNotch() = AllSettings.ignoreNotch.getValue()

    // ---------------------------------------------------------------------------------------------- painel

    @SuppressLint("SetTextI18n")
    private fun buildPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(Color.argb(235, 28, 18, 10))
                setStroke(dp(1f), Color.argb(90, 255, 154, 61))
            }
            // O painel consome o toque: não seleciona nem arrasta o que está embaixo dele
            isClickable = true
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            paint.isFakeBoldText = true
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val collapse = TextView(this).apply {
            text = "▾"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(10f), 0, dp(4f), 0)
        }
        collapse.setOnClickListener {
            val open = panelBody.visibility != View.VISIBLE
            panelBody.visibility = if (open) View.VISIBLE else View.GONE
            collapse.text = if (open) "▾" else "▸"
        }
        header.addView(collapse)
        panel.addView(header)

        panelBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(panelBody)

        hintView = smallText(AppStrings.get(R.string.bl_htouch_editor_dica)).apply { setPadding(0, dp(4f), 0, dp(4f)) }
        panelBody.addView(hintView)

        schemeButton = pillButton("") { pickScheme() }
        panelBody.addView(schemeButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34f)).apply { topMargin = dp(4f) })

        controlSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sizeLabel = smallText("")
        sizeBar = seekBar(450 - 45) { v ->
            val p = currentPlacement() ?: return@seekBar
            p.size = (v + 45) / 1000f
            p.sanitize()
            edited()
        }
        opacityLabel = smallText("")
        opacityBar = seekBar(100) { v ->
            val p = currentPlacement() ?: return@seekBar
            p.opacity = v / 100f
            edited()
        }
        visibleSwitch = SwitchCompat(this).apply {
            text = AppStrings.get(R.string.bl_htouch_visivel)
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, on ->
                val c = touchView.selected
                if (binding || c == null) return@setOnCheckedChangeListener
                // Ligado: volta a seguir o esquema e, se o esquema esconderia, força a aparecer
                settings.buttonVisibility[c.ordinal] = HorizonVisibility.FOLLOW_SCHEME
                if (!on) settings.buttonVisibility[c.ordinal] = HorizonVisibility.HIDDEN
                else if (!settings.visible(c)) settings.buttonVisibility[c.ordinal] = HorizonVisibility.SHOWN
                edited()
            }
        }
        controlSection.addView(sizeLabel)
        controlSection.addView(sizeBar)
        controlSection.addView(opacityLabel)
        controlSection.addView(opacityBar)
        controlSection.addView(visibleSwitch)
        passThroughSwitch = SwitchCompat(this).apply {
            text = AppStrings.get(R.string.customctrl_passthru)
            setTextColor(Color.WHITE)
            setOnCheckedChangeListener { _, on ->
                val c = touchView.selected
                if (binding || c == null) return@setOnCheckedChangeListener
                settings.setPassThrough(c, on)
                edited()
            }
        }
        controlSection.addView(passThroughSwitch)

        // Setas de ajuste fino da posição (para qualquer controle selecionado)
        val nudgeRow = LinearLayout(this).apply { setPadding(0, dp(4f), 0, 0) }
        listOf("◀" to (-STEP to 0f), "▲" to (0f to -STEP), "▼" to (0f to STEP), "▶" to (STEP to 0f)).forEach { (arrow, d) ->
            nudgeRow.addView(pillButton(arrow) { nudge(d.first, d.second) },
                LinearLayout.LayoutParams(0, dp(30f), 1f).apply { marginEnd = dp(4f) })
        }
        controlSection.addView(nudgeRow)

        // Só para os botões personalizados: editar (tudo), duplicar, excluir, copiar e colar estilo
        customSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun customRow(vararg buttons: Pair<String, () -> Unit>) = customSection.addView(LinearLayout(this).apply {
            setPadding(0, dp(4f), 0, 0)
            buttons.forEach { (text, onClick) ->
                addView(pillButton(text, onClick = onClick), LinearLayout.LayoutParams(0, dp(32f), 1f).apply { marginEnd = dp(4f) })
            }
        })
        customRow(
            AppStrings.get(R.string.bl_htouch_editar_botao) to { touchView.selectedCustom?.let { editCustom(it) }; Unit },
            AppStrings.get(R.string.bl_htouch_duplicar) to { touchView.selectedCustom?.let { duplicateCustom(it) }; Unit },
            AppStrings.get(R.string.bl_htouch_excluir) to {
                touchView.selectedCustom?.let { b ->
                    settings.customButtons.remove(b)
                    touchView.selectCustom(null)
                    edited()
                }
                Unit
            }
        )
        customRow(
            AppStrings.get(R.string.bl_copy_style) to {
                touchView.selectedCustom?.let { copiedStyle = HorizonCustomButton.copyOf(it) }
                Unit
            },
            AppStrings.get(R.string.bl_paste_style) to {
                val from = copiedStyle
                val to = touchView.selectedCustom
                if (from != null && to != null) { to.copyStyleFrom(from); to.sanitize(); edited() }
                Unit
            }
        )
        controlSection.addView(customSection)
        panelBody.addView(controlSection)

        panelBody.addView(pillButton("+  " + AppStrings.get(R.string.bl_htouch_adicionar_botao)) { addCustom() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34f)).apply { topMargin = dp(8f) })

        val actions = LinearLayout(this).apply { setPadding(0, dp(8f), 0, 0) }
        fun action(label: String, accent: Boolean, onClick: () -> Unit) = actions.addView(
            pillButton(label, accent, onClick),
            LinearLayout.LayoutParams(0, dp(34f), 1f).apply { marginEnd = dp(4f) }
        )
        action(AppStrings.get(R.string.bl_htouch_restaurar_esquema), false) {
            settings.resetCurrentMode()
            edited()
        }
        action(AppStrings.get(R.string.bl_htouch_salvar), true) { saveAndExit() }
        panelBody.addView(actions)
        return panel
    }

    private fun smallText(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.argb(200, 247, 238, 230))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    }

    private fun pillButton(label: String, accent: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(if (accent) Color.rgb(42, 20, 5) else Color.WHITE)
        setPadding(dp(6f), 0, dp(6f), 0)
        minHeight = 0; minimumHeight = 0
        background = GradientDrawable().apply {
            cornerRadius = dp(9f).toFloat()
            setColor(if (accent) Color.rgb(255, 154, 61) else Color.argb(255, 52, 34, 20))
        }
        setOnClickListener { onClick() }
    }

    private fun seekBar(max: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
        this.max = max
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    private fun edited() {
        changed = true
        touchView.invalidate()
        bindSelection()
    }

    /** A posição (sem espelho) do que está selecionado: um controle de fábrica ou um botão personalizado. */
    private fun currentPlacement(): HorizonPlacement? =
        touchView.selectedCustom?.place ?: touchView.selected?.let { settings.storedPlacement(it) }

    /** Põe no painel os valores do controle selecionado (ou a dica, se nenhum). */
    private fun bindSelection() {
        binding = true
        val c = touchView.selected
        val custom = touchView.selectedCustom
        titleView.text = when {
            custom != null -> custom.label.ifBlank { AppStrings.get(R.string.bl_htouch_botao_personalizado) }
            c != null -> controlNames.getOrElse(c.ordinal) { c.name }
            else -> AppStrings.get(R.string.bl_htouch_editor_titulo)
        }
        schemeButton.text = AppStrings.get(R.string.bl_htouch_esquema) + ": " + AppStrings.get(schemeLabel())
        val p = currentPlacement()
        hintView.visibility = if (p == null) View.VISIBLE else View.GONE
        controlSection.visibility = if (p == null) View.GONE else View.VISIBLE
        visibleSwitch.visibility = if (c != null) View.VISIBLE else View.GONE
        val canPass = c != null && c != HorizonControl.MOVE && c != HorizonControl.SETTINGS
        passThroughSwitch.visibility = if (canPass) View.VISIBLE else View.GONE
        if (canPass) passThroughSwitch.isChecked = settings.passThrough(c!!)
        customSection.visibility = if (custom != null) View.VISIBLE else View.GONE
        if (p != null) {
            sizeLabel.text = AppStrings.get(R.string.bl_htouch_tamanho) + ": " + Math.round(p.size * 1000) / 10f + "%"
            sizeBar.progress = (p.size * 1000).toInt() - 45
            opacityLabel.text = AppStrings.get(R.string.bl_htouch_opacidade) + ": " + Math.round(p.opacity * 100) + "%"
            opacityBar.progress = Math.round(p.opacity * 100)
            if (c != null) visibleSwitch.isChecked = settings.visible(c)
        }
        binding = false
    }

    // ---------------------------------------------------------------------------------------------- botões personalizados

    /** Estilo copiado ("Copiar estilo"), para colar em outro botão personalizado. */
    private var copiedStyle: HorizonCustomButton? = null

    /** Cria um botão no meio da tela (largar item, tecla Q), seleciona e já abre a edição completa. */
    private fun addCustom() {
        val b = HorizonCustomButton().apply {
            keycodes[0] = LwjglGlfwKeycode.GLFW_KEY_Q.toInt()
            label = "Q"
        }
        settings.customButtons.add(b)
        touchView.selectCustom(b)
        edited()
        editCustom(b)
    }

    /** A edição completa (as mesmas opções do editor padrão); só vale ao confirmar. */
    private fun editCustom(b: HorizonCustomButton) {
        HorizonButtonDialog.show(this, b) { result ->
            val index = settings.customButtons.indexOfFirst { it === b }
            if (index < 0) return@show
            settings.customButtons[index] = result
            touchView.selectCustom(result)
            edited()
        }
    }

    /** Uma cópia do botão, um pouco ao lado, já selecionada. */
    private fun duplicateCustom(b: HorizonCustomButton) {
        val copy = HorizonCustomButton.copyOf(b)
        copy.place.x += 0.04f
        copy.place.y += 0.04f
        copy.sanitize()
        settings.customButtons.add(copy)
        touchView.selectCustom(copy)
        edited()
    }

    /** Ajuste fino da posição (as setas do painel): meio por cento da tela por toque. */
    private fun nudge(dx: Float, dy: Float) {
        val p = currentPlacement() ?: return
        p.x += if (settings.leftHanded) -dx else dx
        p.y += dy
        p.sanitize()
        edited()
    }

    private val schemes = listOf(
        Triple(HorizonMode.CROSSHAIR, false, R.string.bl_htouch_esquema_joystick_mira),
        Triple(HorizonMode.TAP, false, R.string.bl_htouch_esquema_joystick_toque),
        Triple(HorizonMode.DPAD, false, R.string.bl_htouch_esquema_dpad_toque),
        Triple(HorizonMode.DPAD, true, R.string.bl_htouch_esquema_dpad_mira)
    )

    private fun schemeLabel() = schemes.firstOrNull { it.first == settings.mode && it.second == settings.splitControls }?.third
        ?: R.string.bl_htouch_esquema_joystick_mira

    private fun pickScheme() {
        val current = schemes.indexOfFirst { it.first == settings.mode && it.second == settings.splitControls }
        AlertDialog.Builder(this)
            .setTitle(AppStrings.get(R.string.bl_htouch_esquema))
            .setSingleChoiceItems(schemes.map { AppStrings.get(it.third) }.toTypedArray(), current) { dialog, which ->
                val (mode, split, _) = schemes[which]
                settings.mode = mode
                settings.splitControls = split
                settings.sanitize()
                // Cada esquema tem as suas posições: a seleção continua, mas pode estar em outro lugar
                touchView.settings = settings
                edited()
                dialog.dismiss()
            }
            .show()
    }

    // ---------------------------------------------------------------------------------------------- sair

    private fun saveAndExit() {
        settings.sanitize()
        settings.save()
        finish()
    }

    private fun askToExit() {
        if (!changed) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle(AppStrings.get(R.string.bl_htouch_salvar_alteracoes))
            .setPositiveButton(AppStrings.get(R.string.bl_htouch_salvar)) { _, _ -> saveAndExit() }
            .setNegativeButton(AppStrings.get(R.string.bl_htouch_descartar)) { _, _ -> finish() }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    /** Um cenário simples atrás dos controles (céu, chão e a mira), para ter noção de como fica no jogo. */
    private class SceneView(context: Context) : View(context) {
        private val sky = Paint()
        private val ground = Paint().apply { color = Color.rgb(74, 112, 52) }
        private val dirt = Paint().apply { color = Color.rgb(110, 78, 50) }
        private val cross = Paint().apply { color = Color.WHITE; strokeWidth = 3f }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            sky.shader = LinearGradient(0f, 0f, 0f, h * 0.62f, Color.rgb(96, 150, 230), Color.rgb(170, 205, 245), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h * 0.62f, sky)
            canvas.drawRect(0f, h * 0.62f, w, h * 0.68f, ground)
            canvas.drawRect(0f, h * 0.68f, w, h, dirt)
            val s = h * 0.02f
            canvas.drawLine(w / 2 - s, h / 2, w / 2 + s, h / 2, cross)
            canvas.drawLine(w / 2, h / 2 - s, w / 2, h / 2 + s, cross)
        }
    }

    companion object {
        /** Passo das setas de ajuste fino: meio por cento da tela. */
        private const val STEP = 0.005f

        fun open(context: Context) {
            context.startActivity(Intent(context, HorizonTouchEditorActivity::class.java))
        }
    }
}
