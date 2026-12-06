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

package com.matheustgp.brasillauncher.commands

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import org.json.JSONArray
import org.lwjgl.glfw.CallbackBridge

/**
 * Janela "Comandos rápidos" do menu do jogo: botões com os comandos mais usados (escritos para a versão do
 * Minecraft em execução) e uma área para o jogador guardar os próprios comandos.
 * O envio abre o chat (tecla T), digita o comando e aperta Enter, como se fosse no teclado.
 */
class QuickCommandsDialog(
    private val activity: Activity,
    /** Id da versão do Minecraft em execução (ex.: "1.20.1"). */
    private val minecraftVersion: String?,
    /** Fecha a gaveta do menu para o jogo voltar a receber as teclas. */
    private val closeMenu: () -> Unit
) {
    private val number = QuickCommands.versionNumber(minecraftVersion)
    private lateinit var dialog: AlertDialog
    private lateinit var savedBox: LinearLayout
    private val textColor get() = ContextCompat.getColor(activity, R.color.black_or_white)
    private val prefs = activity.getSharedPreferences("quick_commands", Context.MODE_PRIVATE)

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, activity.resources.displayMetrics).toInt()

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(10f))
        }
        root.addView(text(AppStrings.get(R.string.bl_comandos_rapidos), 15f, bold = true))
        root.addView(text(AppStrings.get(R.string.bl_envia_comandos_ao_chat_do_jogo), 10f, alpha = 0.65f))

        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val groups = QuickCommands.groups(number)
        if (groups.isEmpty()) {
            body.addView(text(AppStrings.get(R.string.bl_esta_versao_nao_tem_comandos), 11f).apply { setPadding(0, dp(14f), 0, dp(14f)) })
        } else {
            groups.forEach { group ->
                body.addView(text(AppStrings.get(group.title), 11f, bold = true, accent = true).apply { setPadding(0, dp(10f), 0, dp(4f)) })
                val grid = GridLayout(activity).apply { columnCount = 3 }
                group.commands.forEach { cmd ->
                    grid.addView(chip(AppStrings.get(cmd.label), cmd.text) { send(cmd.text) })
                }
                body.addView(grid)
            }
            body.addView(text(AppStrings.get(R.string.bl_meus_comandos), 11f, bold = true, accent = true).apply { setPadding(0, dp(12f), 0, dp(4f)) })
            savedBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(savedBox)
            renderSaved()
            body.addView(customRow())
        }
        root.addView(ScrollView(activity).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))

        dialog = AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme).setView(root).create()
        // Sem isso a janela do jogo não deixa o teclado abrir sobre o campo de comando
        dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        dialog.window?.setLayout(dp(420f).coerceAtMost(activity.resources.displayMetrics.widthPixels - dp(24f)), (activity.resources.displayMetrics.heightPixels * 0.9f).toInt())
    }

    private fun send(command: String) {
        dialog.dismiss()
        closeMenu()
        sendToGame(command)
    }

    // ---- comandos guardados pelo jogador ----

    private fun saved(): MutableList<String> {
        val raw = prefs.getString("custom", "[]") ?: "[]"
        return runCatching { JSONArray(raw).let { a -> MutableList(a.length()) { a.getString(it) } } }.getOrDefault(mutableListOf())
    }

    private fun persist(list: List<String>) = prefs.edit().putString("custom", JSONArray(list).toString()).apply()

    private fun renderSaved() {
        savedBox.removeAllViews()
        saved().forEach { cmd ->
            savedBox.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(chip("/$cmd", "/$cmd", full = true) { send("/$cmd") }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button("×") { persist(saved().also { it.remove(cmd) }); renderSaved() }, LinearLayout.LayoutParams(dp(34f), dp(32f)).apply { marginStart = dp(4f) })
            })
        }
    }

    private fun customRow(): View {
        val input = EditText(activity).apply {
            hint = AppStrings.get(R.string.bl_ex_give_p_diamond_64)
            setHintTextColor(0x80808080.toInt())
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setBackgroundResource(R.drawable.bg_search_box)
            setPadding(dp(10f), 0, dp(10f), 0)
        }
        fun cleaned() = input.text.toString().trim().removePrefix("/").trim()
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(-1, dp(36f)).apply { topMargin = dp(4f) })
            addView(LinearLayout(activity).apply {
                addView(button(AppStrings.get(R.string.bl_enviar_comando), accent = true) { cleaned().takeIf { it.isNotEmpty() }?.let { send("/$it") } },
                    LinearLayout.LayoutParams(0, dp(34f), 1f))
                addView(button(AppStrings.get(R.string.bl_guardar_comando)) {
                    val c = cleaned()
                    if (c.isNotEmpty() && c !in saved()) { persist(saved().also { it.add(c) }); renderSaved(); input.setText("") }
                }, LinearLayout.LayoutParams(0, dp(34f), 1f).apply { marginStart = dp(6f) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6f) })
        }
    }

    // ---- visual ----

    private fun text(value: String, sp: Float, bold: Boolean = false, alpha: Float = 1f, accent: Boolean = false) = TextView(activity).apply {
        text = value
        setTextColor(if (accent) ContextCompat.getColor(activity, R.color.accent_primary) else textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        this.alpha = alpha
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(label: String, accent: Boolean = false, onClick: () -> Unit) = TextView(activity).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (accent) 0xFFFFFFFF.toInt() else textColor)
        setBackgroundResource(if (accent) R.drawable.bg_button_accent else R.drawable.bg_button_neutral)
        setOnClickListener { onClick() }
    }

    /** Botão de comando: o nome em cima e o comando que será digitado embaixo. */
    private fun chip(label: String, command: String, full: Boolean = false, onClick: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_button_neutral)
        setPadding(dp(8f), dp(5f), dp(8f), dp(5f))
        addView(text(label, 11f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (!full) addView(text(command, 8f, alpha = 0.6f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; typeface = Typeface.MONOSPACE })
        setOnClickListener { onClick() }
        if (!full) layoutParams = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
            width = 0; setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
        }
    }

    companion object {
        /** Abre o chat (T), digita o comando e envia (Enter). Roda fora da thread da UI por causa das pausas. */
        fun sendToGame(command: String) {
            Thread {
                runCatching {
                    Thread.sleep(300) // o menu fecha e a janela do jogo volta a receber as teclas
                    CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_T.toInt(), CallbackBridge.getCurrentMods(), true)
                    Thread.sleep(40)
                    CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_T.toInt(), CallbackBridge.getCurrentMods(), false)
                    Thread.sleep(300) // a tela do chat abre
                    command.forEach { CallbackBridge.sendChar(it, 0); Thread.sleep(8) }
                    Thread.sleep(120)
                    CallbackBridge.sendKeyPress(LwjglGlfwKeycode.GLFW_KEY_ENTER.toInt())
                }
            }.start()
        }
    }
}
