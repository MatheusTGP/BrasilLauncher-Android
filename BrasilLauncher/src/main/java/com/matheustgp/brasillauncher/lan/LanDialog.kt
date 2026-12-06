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

package com.matheustgp.brasillauncher.lan

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.versions.ServersFile
import java.io.File

/**
 * Janela "Jogar com amigos (LAN)" do menu do jogo. Duas abas:
 *  - De perto: mesma rede Wi-Fi ou ponto de acesso (o Minecraft anuncia o mundo por multicast);
 *  - À distância: sala online com código, pelo Terracotta.
 */
class LanDialog(
    private val activity: Activity,
    /** Pasta do jogo da instância em execução (para adicionar servidores). */
    private val gameDir: () -> File?
) {
    private var tab = 0
    private lateinit var dialog: AlertDialog
    private lateinit var content: LinearLayout
    private lateinit var tabNear: TextView
    private lateinit var tabFar: TextView

    private val foundWorlds = ArrayList<LanWorld>()
    private var scanning = false
    private var codeDraft = ""
    private var manualDraft = ""

    private val stateListener: (LanState) -> Unit = { if (tab == 1 && dialog.isShowing) renderFar() }

    private val textColor get() = ContextCompat.getColor(activity, R.color.black_or_white)

    private fun dp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, activity.resources.displayMetrics).toInt()

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(10f))
        }

        // Cabeçalho
        root.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(activity).apply {
                setBackgroundResource(R.drawable.bg_icon_circle_accent)
                setImageResource(R.drawable.ic_servers)
                setColorFilter(0xFFFFFFFF.toInt())
                setPadding(dp(7f), dp(7f), dp(7f), dp(7f))
            }, LinearLayout.LayoutParams(dp(30f), dp(30f)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(AppStrings.get(R.string.bl_jogar_com_amigos_lan), 15f, bold = true))
                addView(text(AppStrings.get(R.string.bl_de_perto_na_mesma_rede_ou), 10f, alpha = 0.65f))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10f) })
        })

        // Abas
        tabNear = tabView(AppStrings.get(R.string.bl_de_perto)) { select(0) }
        tabFar = tabView(AppStrings.get(R.string.bl_a_distancia)) { select(1) }
        root.addView(LinearLayout(activity).apply {
            addView(tabNear, LinearLayout.LayoutParams(0, dp(30f), 1f))
            addView(tabFar, LinearLayout.LayoutParams(0, dp(30f), 1f).apply { marginStart = dp(6f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })

        content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(content, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(200f)).apply { topMargin = dp(8f) })

        root.addView(button(AppStrings.get(R.string.bl_fechar), accent = false) { dialog.dismiss() },
            LinearLayout.LayoutParams(-1, dp(30f)).apply { topMargin = dp(8f) })

        dialog = AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme).setView(root).create()
        dialog.setOnDismissListener { LanManager.removeListener(stateListener) }
        LanManager.addListener(stateListener)
        select(0)
        // O diálogo precisa poder receber o teclado: por padrão a janela do jogo não deixa o teclado abrir sobre ela
        dialog.window?.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }
        dialog.show()
    }

    /** Campo de texto que abre o teclado ao tocar (e mostra o teclado de novo se ele foi fechado). */
    private fun inputField(hintText: String, draft: String, onChange: (String) -> Unit) = EditText(activity).apply {
        hint = hintText
        setText(draft)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextColor(textColor)
        setHintTextColor(0x80808080.toInt())
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { onChange(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        setOnClickListener { showKeyboard(this) }
        setOnFocusChangeListener { v, focused -> if (focused) showKeyboard(v) }
    }

    private fun showKeyboard(view: View) {
        view.requestFocus()
        view.post {
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** Texto da área de transferência (para quem não consegue digitar no jogo). */
    private fun clipboardText(): String {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString().orEmpty().trim()
    }

    private fun select(index: Int) {
        tab = index
        paintTab(tabNear, index == 0)
        paintTab(tabFar, index == 1)
        if (index == 0) renderNear() else renderFar()
    }

    // ---------------------------------------------------------------- De perto

    private fun renderNear() {
        content.removeAllViews()
        val on = LanNearby.isMulticastOn()
        content.addView(card {
            addView(text(if (on) AppStrings.get(R.string.bl_lan_discovery_on) else AppStrings.get(R.string.bl_lan_discovery_off), 11f, bold = true))
            addView(text(
                if (on) AppStrings.get(R.string.bl_o_minecraft_consegue_ver_mundos_abertos)
                else AppStrings.get(R.string.bl_sem_isso_o_android_bloqueia_os),
                10f, alpha = 0.7f
            ))
            if (!on) addView(button(AppStrings.get(R.string.bl_ligar_agora), accent = true) {
                LanNearby.enableMulticast(activity)
                renderNear()
            }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
        })

        content.addView(card {
            addView(text(AppStrings.get(R.string.bl_seu_endereco_na_rede), 11f, bold = true))
            val addresses = LanNearby.addresses()
            if (addresses.isEmpty()) {
                addView(text(AppStrings.get(R.string.bl_sem_rede_local_conecte_ao_wi), 10f, alpha = 0.7f))
            } else {
                addresses.forEach { addr ->
                    addView(LinearLayout(activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(text("${addr.label}: ${addr.ip}", 11f, mono = true), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(button(AppStrings.get(R.string.bl_copiar), accent = false) { copy(addr.ip) }, LinearLayout.LayoutParams(dp(70f), dp(24f)))
                    })
                }
            }
            addView(text(
                "No jogo: Pausa › Abrir para LAN. Os amigos na mesma rede veem o mundo em Multiplayer. " +
                        AppStrings.get(R.string.bl_se_nao_aparecer_eles_podem_usar),
                10f, alpha = 0.7f
            ).apply { setPadding(0, dp(4f), 0, 0) })
        })

        // Plano B quando a descoberta não funciona (Wi-Fi que bloqueia multicast, emulador...): endereço digitado
        content.addView(card {
            addView(text(AppStrings.get(R.string.bl_conectar_por_endereco), 11f, bold = true))
            addView(text(
                AppStrings.get(R.string.bl_o_anfitriao_abre_o_mundo_para) +
                        AppStrings.get(R.string.bl_aqui_voce_digita_o_ip_do),
                10f, alpha = 0.7f
            ))
            val manual = inputField("192.168.0.10:25565", manualDraft) { manualDraft = it }
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(manual, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button(AppStrings.get(R.string.bl_colar), accent = false) {
                    val pasted = clipboardText()
                    if (pasted.isEmpty()) toast(AppStrings.get(R.string.bl_a_area_de_transferencia_esta_vazia)) else manual.setText(pasted)
                }, LinearLayout.LayoutParams(dp(60f), dp(28f)).apply { marginStart = dp(6f) })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(button(AppStrings.get(R.string.bl_adicionar_a_lista_do_jogo), accent = true) {
                val address = manual.text.toString().trim()
                if (!Regex("^[A-Za-z0-9._-]+(:\\d{1,5})?$").matches(address)) toast(AppStrings.get(R.string.bl_digite_no_formato_ip_porta_por))
                else addServer(AppStrings.get(R.string.bl_amigo_lan), address)
            }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(4f) })
        })

        content.addView(card {
            addView(text(AppStrings.get(R.string.bl_mundos_encontrados), 11f, bold = true))
            addView(button(if (scanning) AppStrings.get(R.string.bl_procurando) else AppStrings.get(R.string.bl_procurar_mundos_na_rede), accent = true) {
                if (!scanning) startScan()
            }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(4f) })
            if (foundWorlds.isEmpty()) {
                addView(text(if (scanning) AppStrings.get(R.string.bl_escutando_por_6_segundos) else AppStrings.get(R.string.bl_nenhum_mundo_encontrado_ainda), 10f, alpha = 0.7f))
            }
            foundWorlds.forEach { world ->
                addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4f), 0, 0)
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(world.motd, 11f, bold = true))
                        addView(text(world.address, 10f, mono = true, alpha = 0.7f))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(button(AppStrings.get(R.string.bl_copiar), accent = false) { copy(world.address) }, LinearLayout.LayoutParams(dp(64f), dp(24f)))
                    addView(button(AppStrings.get(R.string.bl_adicionar), accent = true) { addServer(world.motd, world.address) },
                        LinearLayout.LayoutParams(dp(78f), dp(24f)).apply { marginStart = dp(4f) })
                })
            }
        })
    }

    private fun startScan() {
        scanning = true
        foundWorlds.clear()
        renderNear()
        Thread({
            LanNearby.scan(6000) { world ->
                activity.runOnUiThread { if (dialog.isShowing) { foundWorlds += world; if (tab == 0) renderNear() } }
            }
            activity.runOnUiThread {
                scanning = false
                if (dialog.isShowing && tab == 0) renderNear()
            }
        }, "LanScan").start()
    }

    // ---------------------------------------------------------------- À distância

    private fun renderFar() {
        content.removeAllViews()
        if (!LanManager.ensureStarted(activity)) {
            content.addView(card {
                addView(text(AppStrings.get(R.string.bl_a_sala_online_nao_pode_iniciar), 11f, bold = true))
                addView(text(LanManager.initError.orEmpty(), 10f, alpha = 0.7f))
            })
            return
        }
        when (val s = LanManager.state.value) {
            null, is LanState.Waiting -> renderIdle()
            is LanState.HostScanning -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_procurando_o_seu_mundo_lan), 12f, bold = true))
                addView(text(AppStrings.get(R.string.bl_abra_o_seu_mundo_e_use), 10f, alpha = 0.75f))
                addView(button(AppStrings.get(R.string.bl_cancelar), accent = false) { LanManager.stop() }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
            })
            is LanState.HostStarting -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_criando_a_sala), 12f, bold = true))
                addView(text(AppStrings.get(R.string.bl_conectando_aos_servidores_de_apoio_pode), 10f, alpha = 0.75f))
            })
            is LanState.HostOk -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_sala_aberta_envie_este_codigo_aos), 11f, bold = true))
                addView(text(s.code, 16f, bold = true, mono = true).apply { setTextIsSelectable(true); setPadding(0, dp(4f), 0, dp(4f)) })
                addView(button(AppStrings.get(R.string.bl_copiar_codigo), accent = true) { copy(s.code) }, LinearLayout.LayoutParams(-1, dp(28f)))
                addPlayers(s.players)
                addView(button(AppStrings.get(R.string.bl_encerrar_sala), accent = false) { LanManager.stop() }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
            })
            is LanState.GuestConnecting, is LanState.GuestStarting -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_conectando_a_sala), 12f, bold = true))
                val difficulty = (s as? LanState.GuestStarting)?.difficulty.orEmpty()
                addView(text(
                    if (difficulty.isEmpty()) AppStrings.get(R.string.bl_procurando_o_anfitriao)
                    else AppStrings.get(R.string.bl_procurando_o_anfitriao_dificuldade_da_conexa, difficultyLabel(difficulty)),
                    10f, alpha = 0.75f
                ))
                addView(button(AppStrings.get(R.string.bl_cancelar), accent = false) { LanManager.stop() }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
            })
            is LanState.GuestOk -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_conectado_entre_no_mundo_por_este), 11f, bold = true))
                addView(text(s.address, 16f, bold = true, mono = true).apply { setTextIsSelectable(true); setPadding(0, dp(4f), 0, dp(4f)) })
                addView(text(AppStrings.get(R.string.bl_em_multiplayer_use_conexao_direta_ou), 10f, alpha = 0.7f))
                addView(LinearLayout(activity).apply {
                    addView(button(AppStrings.get(R.string.bl_copiar), accent = false) { copy(s.address) }, LinearLayout.LayoutParams(0, dp(28f), 1f))
                    addView(button(AppStrings.get(R.string.bl_adicionar_a_lista_do_jogo), accent = true) { addServer(AppStrings.get(R.string.bl_sala_online), s.address) },
                        LinearLayout.LayoutParams(0, dp(28f), 2f).apply { marginStart = dp(6f) })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f) })
                addPlayers(s.players)
                addView(button(AppStrings.get(R.string.bl_sair_da_sala), accent = false) { LanManager.stop() }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
            })
            is LanState.Failure -> content.addView(card {
                addView(text(AppStrings.get(R.string.bl_a_conexao_falhou), 12f, bold = true))
                addView(text(LanState.FAILURE_MESSAGES.getOrElse(s.type) { AppStrings.get(R.string.bl_erro_desconhecido, s.type) }, 10f, alpha = 0.8f))
                addView(button(AppStrings.get(R.string.bl_voltar), accent = true) { LanManager.stop() }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
            })
        }
    }

    private fun renderIdle() {
        val name = playerName()
        content.addView(card {
            addView(text(AppStrings.get(R.string.bl_sou_o_anfitriao), 12f, bold = true))
            addView(text(AppStrings.get(R.string.bl_1_abra_o_seu_mundo_e), 10f, alpha = 0.75f))
            addView(button(AppStrings.get(R.string.bl_criar_sala), accent = true) { LanManager.host(name) }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(6f) })
        })
        content.addView(card {
            addView(text(AppStrings.get(R.string.bl_vou_entrar_na_sala_de_um), 12f, bold = true))
            addView(text(AppStrings.get(R.string.bl_cole_o_codigo_que_o_anfitriao), 10f, alpha = 0.75f))
            val input = inputField(AppStrings.get(R.string.bl_codigo_da_sala), codeDraft) { codeDraft = it }
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(input, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button(AppStrings.get(R.string.bl_colar), accent = false) {
                    val pasted = clipboardText()
                    if (pasted.isEmpty()) toast(AppStrings.get(R.string.bl_a_area_de_transferencia_esta_vazia)) else input.setText(pasted)
                }, LinearLayout.LayoutParams(dp(60f), dp(28f)).apply { marginStart = dp(6f) })
            }, LinearLayout.LayoutParams(-1, -2))
            addView(button(AppStrings.get(R.string.bl_entrar_na_sala), accent = true) {
                val code = input.text.toString().trim()
                when {
                    code.isEmpty() -> toast(AppStrings.get(R.string.bl_digite_o_codigo_da_sala))
                    !LanManager.isValidCode(code) -> toast(AppStrings.get(R.string.bl_esse_codigo_nao_parece_valido))
                    else -> LanManager.join(code, name) { toast(AppStrings.get(R.string.bl_nao_foi_possivel_entrar_com_esse)) }
                }
            }, LinearLayout.LayoutParams(-1, dp(28f)).apply { topMargin = dp(4f) })
        })
        content.addView(text(
            AppStrings.get(R.string.bl_a_sala_usa_conexao_direta_entre) +
                    AppStrings.get(R.string.bl_o_jogo_continua_funcionando_normalmente),
            9f, alpha = 0.55f
        ).apply { setPadding(dp(4f), dp(2f), dp(4f), 0) })
    }

    private fun LinearLayout.addPlayers(players: List<LanPlayer>) {
        if (players.isEmpty()) return
        addView(text(AppStrings.get(R.string.bl_na_sala), 10f, bold = true).apply { setPadding(0, dp(6f), 0, 0) })
        players.forEach { p ->
            val role = when (p.kind) {
                LanPlayer.Kind.HOST -> AppStrings.get(R.string.bl_anfitriao)
                LanPlayer.Kind.LOCAL -> AppStrings.get(R.string.bl_voce)
                LanPlayer.Kind.GUEST -> "convidado"
            }
            addView(text("• ${p.name} ($role)", 10f, alpha = 0.8f))
        }
    }

    private fun difficultyLabel(raw: String) = when (raw.uppercase()) {
        "EASIEST" -> AppStrings.get(R.string.bl_muito_facil)
        "SIMPLE" -> AppStrings.get(R.string.bl_facil)
        "MEDIUM" -> AppStrings.get(R.string.bl_media)
        "TOUGH" -> AppStrings.get(R.string.bl_dificil)
        else -> raw.lowercase()
    }

    private fun playerName(): String =
        AccountsManager.currentAccount?.username?.takeIf { it.isNotBlank() } ?: AppStrings.get(R.string.bl_jogador)

    // ---------------------------------------------------------------- ações

    private fun copy(value: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("LAN", value))
        toast(AppStrings.get(R.string.bl_copiado, value))
    }

    /** Coloca o endereço na lista de servidores da instância (o jogo lê o servers.dat ao abrir o Multiplayer). */
    private fun addServer(name: String, address: String) {
        val dir = gameDir()
        if (dir == null) {
            toast(AppStrings.get(R.string.bl_nao_foi_possivel_achar_a_pasta))
            return
        }
        Thread({
            val result = runCatching {
                val file = ServersFile(dir.also { it.mkdirs() })
                if (file.list().any { it.address.equals(address, ignoreCase = true) }) false
                else { file.add(name, address); true }
            }
            activity.runOnUiThread {
                toast(
                    result.fold(
                        onSuccess = { added -> if (added) AppStrings.get(R.string.bl_adicionado_a_lista_de_servidores_abra) else AppStrings.get(R.string.bl_esse_endereco_ja_esta_na_lista) },
                        onFailure = { AppStrings.get(R.string.bl_nao_foi_possivel_gravar_na_lista) }
                    )
                )
            }
        }, "LanAddServer").start()
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- peças de interface

    private fun text(value: String, sp: Float, bold: Boolean = false, mono: Boolean = false, alpha: Float = 1f) =
        TextView(activity).apply {
            text = value
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            this.alpha = alpha
            typeface = if (mono) Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
            else Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun button(label: String, accent: Boolean, onClick: () -> Unit) = TextView(activity).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (accent) 0xFFFFFFFF.toInt() else textColor)
        setBackgroundResource(if (accent) R.drawable.bg_button_accent else R.drawable.bg_button_neutral)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun tabView(label: String, onClick: () -> Unit) = button(label, accent = false, onClick = onClick)

    private fun paintTab(view: TextView, selected: Boolean) {
        view.setBackgroundResource(if (selected) R.drawable.bg_button_accent else R.drawable.bg_button_neutral)
        view.setTextColor(if (selected) 0xFFFFFFFF.toInt() else textColor)
    }

    private fun card(build: LinearLayout.() -> Unit) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_value_pill)
        setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(6f) }
        build()
    }
}
