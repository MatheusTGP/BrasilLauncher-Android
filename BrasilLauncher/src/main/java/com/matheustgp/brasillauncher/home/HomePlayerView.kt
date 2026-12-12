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

package com.matheustgp.brasillauncher.home

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.matheustgp.brasillauncher.skins.AndroidSkinCodec
import com.matheustgp.brasillauncher.skins.OfflineSkin
import com.matheustgp.brasillauncher.skins.PlayerScene
import com.matheustgp.brasillauncher.skins.SkinLoader
import com.matheustgp.brasillauncher.task.TaskExecutors
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.meshviewer.GlMesh
import com.matheustgp.meshviewer.MeshScene
import com.matheustgp.meshviewer.MeshView
import com.matheustgp.skinstudio.mesh.Poses
import com.matheustgp.skinstudio.skin.SkinCodec
import com.matheustgp.skinstudio.skin.SkinLayout
import com.matheustgp.skinstudio.skin.SkinModel
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.io.File

/**
 * O boneco 3D da skin da conta ativa na tela inicial: gira com o dedo e acena ao aparecer.
 *
 * Feito para não pesar:
 * - o OpenGL só desenha quando algo muda ([MeshView] em RENDERMODE_WHEN_DIRTY): parado, não gasta GPU nem bateria;
 * - a animação de entrada dura [INTRO_SECONDS] e para sozinha (o desenho contínuo só existe nesses segundos);
 * - a skin é lida e decodificada em segundo plano, e só de novo quando a conta ou o arquivo mudam;
 * - em aparelhos com pouca RAM (isLowRamDevice), ou com "Só o rosto" nos ajustes (AllSettings.homePlayerStyle), não há
 *   3D nem OpenGL: mostra o rosto da skin;
 * - o contexto OpenGL é mantido quando o app vai para segundo plano (setPreserveEGLContextOnPause): ao voltar, o boneco
 *   não refaz shaders e texturas. Ao trocar de tela a Home é recriada e a superfície também (isso é do GLSurfaceView).
 *
 * A superfície OpenGL fica por cima da janela (setZOrderMediaOverlay) para o fundo transparente funcionar; por isso
 * quem a usa esconde o boneco ([setSurfaceVisible]) quando um painel da própria tela passa por cima dele.
 */
class HomePlayerView(context: Context) : FrameLayout(context) {

    private val lite = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true ||
        com.matheustgp.brasillauncher.setting.AllSettings.homePlayerStyle.getValue() == "face"
    private val meshView: MeshView? = if (lite) null else MeshView(context).apply {
        setZOrderOnTop(true)
        preserveEGLContextOnPause = true
        holder.setFormat(PixelFormat.TRANSLUCENT)
        touchMode = MeshView.TouchMode.ORBIT
        lockPitch = true // gira só para os lados: o boneco não sai do plano do chão
        resetView(START_YAW, START_PITCH, START_ZOOM)
        setFocus(0f, FOCUS_Y, 0f)
    }
    private val face: ImageView? = if (lite) ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } else null

    private var scene: PlayerScene? = null

    /** Sombra no chão (um quadrado escuro e translúcido sob os pés), para o boneco não parecer solto. */
    private val shadow: GlMesh = run {
        val r = 7f; val y = 0.05f
        GlMesh(floatArrayOf(-r, y, -r, r, y, -r, r, y, r, -r, y, r), floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), intArrayOf(0, 3, 2, 0, 2, 1), null, 0x66000000, false)
    }
    private val bounds = floatArrayOf(-10f, -6f, -10f, 10f, 33f, 10f)
    private var skinKey: String? = null

    init {
        meshView?.let { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
        face?.let {
            val size = (resources.displayMetrics.density * 120).toInt()
            addView(it, LayoutParams(size, size, Gravity.CENTER))
        }
    }

    /** Mostra a skin de [account] (null = sem conta: o Steve padrão). Não faz nada se for a mesma skin já mostrada. */
    fun bindSkin(account: MinecraftAccount?) {
        val file = account?.let { File(PathManager.DIR_USER_SKIN, it.uniqueUUID + ".png") }
        val key = "${account?.uniqueUUID}:${file?.lastModified()}:${file?.length()}"
        if (key == skinKey) return
        skinKey = key
        val appContext = context.applicationContext

        val faceView = face
        if (faceView != null) {
            val size = faceView.layoutParams.width
            TaskExecutors.getDefault().execute {
                val drawable = runCatching {
                    if (account != null) SkinLoader.getAvatarDrawable(appContext, account, size)
                    // Sem conta: o rosto do Steve, como o boneco 3D faz
                    else appContext.assets.open("steve.png").use { input ->
                        android.graphics.drawable.BitmapDrawable(appContext.resources, SkinLoader.getAvatar(android.graphics.BitmapFactory.decodeStream(input), size))
                    }
                }.getOrNull()
                TaskExecutors.runInUIThread { if (skinKey == key && drawable != null) faceView.setImageDrawable(drawable) }
            }
            return
        }

        // A Home é recriada a cada troca de tela: com a skin já decodificada, o boneco aparece na hora e sem repetir o aceno
        decoded?.takeIf { it.key == key }?.let { show(it, intro = false); return }

        TaskExecutors.getDefault().execute {
            val skin = runCatching {
                // Skin HD vira 64x64 (como no jogo) e o modelo guardado pela galeria/busca vale sobre a detecção
                val bytes = file?.takeIf { it.isFile }?.readBytes()?.let { OfflineSkin.gamePng(it) }
                    ?: appContext.assets.open("steve.png").use { it.readBytes() }
                val model = account?.let { OfflineSkin.savedModel(it.uniqueUUID) }
                    ?.let { slim -> if (slim) SkinModel.SLIM else SkinModel.CLASSIC }
                SkinCodec.import(bytes, AndroidSkinCodec, model)
            }.onFailure { Logging.e("HomePlayerView", "Skin não carregou: $it") }.getOrNull() ?: return@execute
            val bitmap = Bitmap.createBitmap(skin.pixels, SkinLayout.SIZE, SkinLayout.SIZE, Bitmap.Config.ARGB_8888)
            val entry = Decoded(key, skin.model, bitmap)
            decoded = entry
            TaskExecutors.runInUIThread { if (skinKey == key) show(entry, intro = true) }
        }
    }

    private fun show(entry: Decoded, intro: Boolean) {
        val s = PlayerScene(entry.model, entry.bitmap)
        scene = s
        meshView?.setScene(MeshScene(s.scene.meshes + shadow, bounds))
        if (intro) playIntro()
    }

    /** A última skin decodificada (o bitmap é só lido pelas malhas: pode ser reaproveitado por uma view nova). */
    private class Decoded(val key: String, val model: com.matheustgp.skinstudio.skin.SkinModel, val bitmap: Bitmap)

    /** Acena por [INTRO_SECONDS] (balanço dos braços e pernas que vai parando) e volta a só desenhar sob demanda. */
    private fun playIntro() {
        val view = meshView ?: return
        val items = scene?.items ?: return
        view.frameListener = MeshView.FrameListener { t ->
            val fade = (1f - t / INTRO_SECONDS).coerceAtLeast(0f)
            val pose = Poses.walk(t * 0.6f)
            items.forEach { it.mesh.angleX = (pose[it.part.part] ?: 0f) * 0.45f * fade }
            if (fade == 0f) post { stopIntro() }
        }
        view.animating = true
    }

    private fun stopIntro() {
        val view = meshView ?: return
        view.animating = false
        view.frameListener = null
        scene?.items?.forEach { it.mesh.angleX = 0f }
        view.invalidateScene()
    }

    /** Some com a superfície 3D (ela fica por cima dos outros elementos da tela) enquanto um painel passa por cima. */
    fun setSurfaceVisible(visible: Boolean) {
        meshView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun onResume() {
        meshView?.let { it.onResume(); it.visibility = View.VISIBLE }
    }

    /**
     * Ao sair da Home a superfície some já: ela fica por cima de tudo (setZOrderOnTop) e, sem isso, ficava visível
     * sobre a tela seguinte durante a transição e sumia de repente (a "piscada").
     */
    fun onPause() {
        meshView?.let { if (it.animating) stopIntro(); it.visibility = View.INVISIBLE; it.onPause() }
    }

    private companion object {
        @Volatile private var decoded: Decoded? = null

        const val INTRO_SECONDS = 2.4f
        const val START_YAW = 28f
        const val START_PITCH = 10f
        const val START_ZOOM = 1.1f
        const val FOCUS_Y = 18.5f
    }
}
