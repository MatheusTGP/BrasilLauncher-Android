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

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.KeyEvent
import com.matheustgp.brasillauncher.horizontouch.HorizonTouch
import com.matheustgp.brasillauncher.horizontouch.HorizonTouchSettings
import com.matheustgp.brasillauncher.utils.path.PathManager
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import net.kdt.pojavlaunch.customcontrols.ControlData
import net.kdt.pojavlaunch.customcontrols.CustomControls
import net.kdt.pojavlaunch.customcontrols.LayoutConverter
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Importa um layout de controles escolhido pelo jogador para a pasta `controlmap/`. Aceita:
 * - JSON do Pojav/Zalith/BrasilLauncher (versões 1 a 8, convertidas pelo [LayoutConverter] ao carregar);
 * - layouts do MojoLauncher (versão 9: as teclas são keycodes do Android em vez de GLFW, convertidas aqui de volta),
 *   em JSON ou no ZIP que o Mojo grava quando o layout tem imagens (`layout.json` + imagens; as imagens ficam de fora);
 * - o JSON do Toque Horizon (`horizon_touch.json`), que vira o layout do Toque Horizon.
 */
object ControlImporter {
    sealed class Result {
        /** Virou um layout novo na pasta de controles. */
        class Layout(val file: File) : Result()
        /** Era um layout do Toque Horizon e substituiu o atual. */
        object Horizon : Result()
    }

    /** Tamanho máximo aceito (o mesmo limite do Mojo para JSON). */
    private const val MAX_BYTES = 25L * 1024 * 1024

    /** Os botões especiais do Mojo que não existem aqui viram o teclado (o "pan" do teclado do Mojo). */
    private const val MOJO_SPECIALBTN_KEYBOARDPAN = -10

    /** Lê, converte e grava o layout. Lança exceção se o arquivo não for um layout compatível. */
    fun import(context: Context, uri: Uri): Result {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val data = input.readBytes()
            require(data.size <= MAX_BYTES) { "File too large" }
            data
        } ?: throw IllegalArgumentException("Could not open the file")

        val text = if (isZip(bytes)) jsonFromZip(bytes) else String(bytes, Charsets.UTF_8)
        val json = JSONObject(text.trim().removePrefix("﻿"))

        if (HorizonTouchSettings.Detect.isHorizonJson(json)) {
            HorizonTouchSettings.fromJson(json.toString()).save()
            return Result.Horizon
        }

        if (json.optInt("version", -1) == 9) convertMojoV9(json)

        // Valida antes de gravar: se o conversor não entende, não entra na lista
        val layout: CustomControls = LayoutConverter.loadFromJsonObject(context, json, json.toString(), null, false)
            ?: throw IllegalArgumentException("Unsupported controls layout")
        val target = uniqueFile(displayName(context, uri))
        layout.save(target.absolutePath)
        return Result.Layout(target)
    }

    /** Cria um layout vazio com o nome [name] e devolve o arquivo (ou null se o nome já existe). */
    fun createEmpty(name: String): File? {
        val clean = sanitizeName(name)
        val file = File(PathManager.DIR_CTRLMAP_PATH, "$clean.json")
        if (file.exists() || clean == HorizonTouch.PRESET_ID) return null
        file.parentFile?.mkdirs()
        CustomControls().save(file.absolutePath)
        return file
    }

    private fun isZip(bytes: ByteArray) = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun jsonFromZip(bytes: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                if (!entry.isDirectory && entry.name.substringAfterLast('/') == "layout.json") {
                    return zip.readBytes().toString(Charsets.UTF_8)
                }
            }
        }
        throw IllegalArgumentException("ZIP without layout.json")
    }

    /**
     * Mojo v9 -> v8: as teclas dos botões voltam de keycode do Android para GLFW, e a referência a imagem
     * (`bitmapTag`, que só existe no ZIP do Mojo) sai, para o botão ficar com a cor normal.
     */
    private fun convertMojoV9(json: JSONObject) {
        fun fix(button: JSONObject?) {
            if (button == null) return
            button.remove("bitmapTag")
            val keys = button.optJSONArray("keycodes") ?: return
            for (i in 0 until keys.length()) {
                val k = keys.optInt(i)
                keys.put(i, when {
                    k > 0 -> ANDROID_TO_GLFW[k] ?: 0
                    k == MOJO_SPECIALBTN_KEYBOARDPAN -> ControlData.SPECIALBTN_KEYBOARD
                    else -> k
                })
            }
        }
        fun each(array: JSONArray?, block: (JSONObject) -> Unit) {
            if (array == null) return
            for (i in 0 until array.length()) array.optJSONObject(i)?.let(block)
        }
        each(json.optJSONArray("mControlDataList")) { fix(it) }
        each(json.optJSONArray("mJoystickDataList")) { fix(it) }
        each(json.optJSONArray("mDrawerDataList")) { drawer ->
            fix(drawer.optJSONObject("properties"))
            each(drawer.optJSONArray("buttonProperties")) { fix(it) }
        }
        json.put("version", 8)
    }

    private fun displayName(context: Context, uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "layout"
        return name.substringAfterLast('/').substringBeforeLast('.')
    }

    private fun sanitizeName(name: String): String =
        name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "layout" }

    /** Um arquivo que ainda não existe: "nome.json", "nome (2).json"... (nunca sobrescreve um layout). */
    private fun uniqueFile(name: String): File {
        val dir = File(PathManager.DIR_CTRLMAP_PATH).also { it.mkdirs() }
        val base = sanitizeName(name).let { if (it == HorizonTouch.PRESET_ID) "${it}_import" else it }
        var file = File(dir, "$base.json")
        var n = 2
        while (file.exists()) file = File(dir, "$base ($n).json").also { n++ }
        return file
    }

    /** O contrário do `keyCodeFromGLFW` do MojoLauncher (LayoutConverter.java, LGPLv3): keycode Android -> GLFW. */
    private val ANDROID_TO_GLFW: Map<Int, Int> by lazy {
        mapOf(
            KeyEvent.KEYCODE_SPACE to LwjglGlfwKeycode.GLFW_KEY_SPACE.toInt(),
            KeyEvent.KEYCODE_APOSTROPHE to LwjglGlfwKeycode.GLFW_KEY_APOSTROPHE.toInt(),
            KeyEvent.KEYCODE_COMMA to LwjglGlfwKeycode.GLFW_KEY_COMMA.toInt(),
            KeyEvent.KEYCODE_MINUS to LwjglGlfwKeycode.GLFW_KEY_MINUS.toInt(),
            KeyEvent.KEYCODE_PERIOD to LwjglGlfwKeycode.GLFW_KEY_PERIOD.toInt(),
            KeyEvent.KEYCODE_SLASH to LwjglGlfwKeycode.GLFW_KEY_SLASH.toInt(),
            KeyEvent.KEYCODE_0 to LwjglGlfwKeycode.GLFW_KEY_0.toInt(),
            KeyEvent.KEYCODE_1 to LwjglGlfwKeycode.GLFW_KEY_1.toInt(),
            KeyEvent.KEYCODE_2 to LwjglGlfwKeycode.GLFW_KEY_2.toInt(),
            KeyEvent.KEYCODE_3 to LwjglGlfwKeycode.GLFW_KEY_3.toInt(),
            KeyEvent.KEYCODE_4 to LwjglGlfwKeycode.GLFW_KEY_4.toInt(),
            KeyEvent.KEYCODE_5 to LwjglGlfwKeycode.GLFW_KEY_5.toInt(),
            KeyEvent.KEYCODE_6 to LwjglGlfwKeycode.GLFW_KEY_6.toInt(),
            KeyEvent.KEYCODE_7 to LwjglGlfwKeycode.GLFW_KEY_7.toInt(),
            KeyEvent.KEYCODE_8 to LwjglGlfwKeycode.GLFW_KEY_8.toInt(),
            KeyEvent.KEYCODE_9 to LwjglGlfwKeycode.GLFW_KEY_9.toInt(),
            KeyEvent.KEYCODE_SEMICOLON to LwjglGlfwKeycode.GLFW_KEY_SEMICOLON.toInt(),
            KeyEvent.KEYCODE_EQUALS to LwjglGlfwKeycode.GLFW_KEY_EQUAL.toInt(),
            KeyEvent.KEYCODE_A to LwjglGlfwKeycode.GLFW_KEY_A.toInt(),
            KeyEvent.KEYCODE_B to LwjglGlfwKeycode.GLFW_KEY_B.toInt(),
            KeyEvent.KEYCODE_C to LwjglGlfwKeycode.GLFW_KEY_C.toInt(),
            KeyEvent.KEYCODE_D to LwjglGlfwKeycode.GLFW_KEY_D.toInt(),
            KeyEvent.KEYCODE_E to LwjglGlfwKeycode.GLFW_KEY_E.toInt(),
            KeyEvent.KEYCODE_F to LwjglGlfwKeycode.GLFW_KEY_F.toInt(),
            KeyEvent.KEYCODE_G to LwjglGlfwKeycode.GLFW_KEY_G.toInt(),
            KeyEvent.KEYCODE_H to LwjglGlfwKeycode.GLFW_KEY_H.toInt(),
            KeyEvent.KEYCODE_I to LwjglGlfwKeycode.GLFW_KEY_I.toInt(),
            KeyEvent.KEYCODE_J to LwjglGlfwKeycode.GLFW_KEY_J.toInt(),
            KeyEvent.KEYCODE_K to LwjglGlfwKeycode.GLFW_KEY_K.toInt(),
            KeyEvent.KEYCODE_L to LwjglGlfwKeycode.GLFW_KEY_L.toInt(),
            KeyEvent.KEYCODE_M to LwjglGlfwKeycode.GLFW_KEY_M.toInt(),
            KeyEvent.KEYCODE_N to LwjglGlfwKeycode.GLFW_KEY_N.toInt(),
            KeyEvent.KEYCODE_O to LwjglGlfwKeycode.GLFW_KEY_O.toInt(),
            KeyEvent.KEYCODE_P to LwjglGlfwKeycode.GLFW_KEY_P.toInt(),
            KeyEvent.KEYCODE_Q to LwjglGlfwKeycode.GLFW_KEY_Q.toInt(),
            KeyEvent.KEYCODE_R to LwjglGlfwKeycode.GLFW_KEY_R.toInt(),
            KeyEvent.KEYCODE_S to LwjglGlfwKeycode.GLFW_KEY_S.toInt(),
            KeyEvent.KEYCODE_T to LwjglGlfwKeycode.GLFW_KEY_T.toInt(),
            KeyEvent.KEYCODE_U to LwjglGlfwKeycode.GLFW_KEY_U.toInt(),
            KeyEvent.KEYCODE_V to LwjglGlfwKeycode.GLFW_KEY_V.toInt(),
            KeyEvent.KEYCODE_W to LwjglGlfwKeycode.GLFW_KEY_W.toInt(),
            KeyEvent.KEYCODE_X to LwjglGlfwKeycode.GLFW_KEY_X.toInt(),
            KeyEvent.KEYCODE_Y to LwjglGlfwKeycode.GLFW_KEY_Y.toInt(),
            KeyEvent.KEYCODE_Z to LwjglGlfwKeycode.GLFW_KEY_Z.toInt(),
            KeyEvent.KEYCODE_LEFT_BRACKET to LwjglGlfwKeycode.GLFW_KEY_LEFT_BRACKET.toInt(),
            KeyEvent.KEYCODE_BACKSLASH to LwjglGlfwKeycode.GLFW_KEY_BACKSLASH.toInt(),
            KeyEvent.KEYCODE_RIGHT_BRACKET to LwjglGlfwKeycode.GLFW_KEY_RIGHT_BRACKET.toInt(),
            KeyEvent.KEYCODE_GRAVE to LwjglGlfwKeycode.GLFW_KEY_GRAVE_ACCENT.toInt(),
            KeyEvent.KEYCODE_ESCAPE to LwjglGlfwKeycode.GLFW_KEY_ESCAPE.toInt(),
            KeyEvent.KEYCODE_ENTER to LwjglGlfwKeycode.GLFW_KEY_ENTER.toInt(),
            KeyEvent.KEYCODE_TAB to LwjglGlfwKeycode.GLFW_KEY_TAB.toInt(),
            KeyEvent.KEYCODE_DEL to LwjglGlfwKeycode.GLFW_KEY_BACKSPACE.toInt(),
            KeyEvent.KEYCODE_INSERT to LwjglGlfwKeycode.GLFW_KEY_INSERT.toInt(),
            KeyEvent.KEYCODE_FORWARD_DEL to LwjglGlfwKeycode.GLFW_KEY_DELETE.toInt(),
            KeyEvent.KEYCODE_DPAD_RIGHT to LwjglGlfwKeycode.GLFW_KEY_RIGHT.toInt(),
            KeyEvent.KEYCODE_DPAD_LEFT to LwjglGlfwKeycode.GLFW_KEY_LEFT.toInt(),
            KeyEvent.KEYCODE_DPAD_UP to LwjglGlfwKeycode.GLFW_KEY_UP.toInt(),
            KeyEvent.KEYCODE_DPAD_DOWN to LwjglGlfwKeycode.GLFW_KEY_DOWN.toInt(),
            KeyEvent.KEYCODE_PAGE_UP to LwjglGlfwKeycode.GLFW_KEY_PAGE_UP.toInt(),
            KeyEvent.KEYCODE_PAGE_DOWN to LwjglGlfwKeycode.GLFW_KEY_PAGE_DOWN.toInt(),
            KeyEvent.KEYCODE_MOVE_HOME to LwjglGlfwKeycode.GLFW_KEY_HOME.toInt(),
            KeyEvent.KEYCODE_MOVE_END to LwjglGlfwKeycode.GLFW_KEY_END.toInt(),
            KeyEvent.KEYCODE_CAPS_LOCK to LwjglGlfwKeycode.GLFW_KEY_CAPS_LOCK.toInt(),
            KeyEvent.KEYCODE_SCROLL_LOCK to LwjglGlfwKeycode.GLFW_KEY_SCROLL_LOCK.toInt(),
            KeyEvent.KEYCODE_NUM_LOCK to LwjglGlfwKeycode.GLFW_KEY_NUM_LOCK.toInt(),
            KeyEvent.KEYCODE_SYSRQ to LwjglGlfwKeycode.GLFW_KEY_PRINT_SCREEN.toInt(),
            KeyEvent.KEYCODE_BREAK to LwjglGlfwKeycode.GLFW_KEY_PAUSE.toInt(),
            KeyEvent.KEYCODE_F1 to LwjglGlfwKeycode.GLFW_KEY_F1.toInt(),
            KeyEvent.KEYCODE_F2 to LwjglGlfwKeycode.GLFW_KEY_F2.toInt(),
            KeyEvent.KEYCODE_F3 to LwjglGlfwKeycode.GLFW_KEY_F3.toInt(),
            KeyEvent.KEYCODE_F4 to LwjglGlfwKeycode.GLFW_KEY_F4.toInt(),
            KeyEvent.KEYCODE_F5 to LwjglGlfwKeycode.GLFW_KEY_F5.toInt(),
            KeyEvent.KEYCODE_F6 to LwjglGlfwKeycode.GLFW_KEY_F6.toInt(),
            KeyEvent.KEYCODE_F7 to LwjglGlfwKeycode.GLFW_KEY_F7.toInt(),
            KeyEvent.KEYCODE_F8 to LwjglGlfwKeycode.GLFW_KEY_F8.toInt(),
            KeyEvent.KEYCODE_F9 to LwjglGlfwKeycode.GLFW_KEY_F9.toInt(),
            KeyEvent.KEYCODE_F10 to LwjglGlfwKeycode.GLFW_KEY_F10.toInt(),
            KeyEvent.KEYCODE_F11 to LwjglGlfwKeycode.GLFW_KEY_F11.toInt(),
            KeyEvent.KEYCODE_F12 to LwjglGlfwKeycode.GLFW_KEY_F12.toInt(),
            KeyEvent.KEYCODE_NUMPAD_0 to LwjglGlfwKeycode.GLFW_KEY_KP_0.toInt(),
            KeyEvent.KEYCODE_NUMPAD_1 to LwjglGlfwKeycode.GLFW_KEY_KP_1.toInt(),
            KeyEvent.KEYCODE_NUMPAD_2 to LwjglGlfwKeycode.GLFW_KEY_KP_2.toInt(),
            KeyEvent.KEYCODE_NUMPAD_3 to LwjglGlfwKeycode.GLFW_KEY_KP_3.toInt(),
            KeyEvent.KEYCODE_NUMPAD_4 to LwjglGlfwKeycode.GLFW_KEY_KP_4.toInt(),
            KeyEvent.KEYCODE_NUMPAD_5 to LwjglGlfwKeycode.GLFW_KEY_KP_5.toInt(),
            KeyEvent.KEYCODE_NUMPAD_6 to LwjglGlfwKeycode.GLFW_KEY_KP_6.toInt(),
            KeyEvent.KEYCODE_NUMPAD_7 to LwjglGlfwKeycode.GLFW_KEY_KP_7.toInt(),
            KeyEvent.KEYCODE_NUMPAD_8 to LwjglGlfwKeycode.GLFW_KEY_KP_8.toInt(),
            KeyEvent.KEYCODE_NUMPAD_9 to LwjglGlfwKeycode.GLFW_KEY_KP_9.toInt(),
            KeyEvent.KEYCODE_NUMPAD_DOT to LwjglGlfwKeycode.GLFW_KEY_KP_DECIMAL.toInt(),
            KeyEvent.KEYCODE_NUMPAD_DIVIDE to LwjglGlfwKeycode.GLFW_KEY_KP_DIVIDE.toInt(),
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT to LwjglGlfwKeycode.GLFW_KEY_KP_SUBTRACT.toInt(),
            KeyEvent.KEYCODE_NUMPAD_ADD to LwjglGlfwKeycode.GLFW_KEY_KP_ADD.toInt(),
            KeyEvent.KEYCODE_NUMPAD_ENTER to LwjglGlfwKeycode.GLFW_KEY_KP_ENTER.toInt(),
            KeyEvent.KEYCODE_NUMPAD_EQUALS to LwjglGlfwKeycode.GLFW_KEY_KP_EQUAL.toInt(),
            KeyEvent.KEYCODE_SHIFT_LEFT to LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT.toInt(),
            KeyEvent.KEYCODE_CTRL_LEFT to LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL.toInt(),
            KeyEvent.KEYCODE_ALT_LEFT to LwjglGlfwKeycode.GLFW_KEY_LEFT_ALT.toInt(),
            KeyEvent.KEYCODE_SHIFT_RIGHT to LwjglGlfwKeycode.GLFW_KEY_RIGHT_SHIFT.toInt(),
            KeyEvent.KEYCODE_CTRL_RIGHT to LwjglGlfwKeycode.GLFW_KEY_RIGHT_CONTROL.toInt(),
            KeyEvent.KEYCODE_ALT_RIGHT to LwjglGlfwKeycode.GLFW_KEY_RIGHT_ALT.toInt(),
        )
    }
}
