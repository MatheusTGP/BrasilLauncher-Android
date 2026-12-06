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

package com.matheustgp.brasillauncher.gamefiles

import android.app.Activity
import android.view.DragAndDropPermissions
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.DragEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.drawerlayout.widget.DrawerLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.AppStrings
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.util.concurrent.Executors

/**
 * Liga tudo do "arrastar para o jogo" na tela do jogo:
 *  - a gaveta esquerda com o mini gerenciador ([GameFilesPanel]);
 *  - o ouvinte de arrastar e soltar (arquivo vindo da gaveta ou de outro app em janela dividida);
 *  - a importação para a pasta do jogo ([GameFileImporter]) em segundo plano;
 *  - a recarga de recursos (F3+T) depois de adicionar um resource pack.
 *
 * Nada disso roda enquanto você não usa: a gaveta só é montada ao abrir e o ouvinte só trabalha durante um arrastar.
 */
class GameFilesController(
    private val activity: Activity,
    private val drawer: DrawerLayout,
    private val filesView: FrameLayout,
    private val hint: TextView,
    private val cancelZone: TextView,
    private val gameDir: () -> File,
    private val minecraftVersion: () -> String?
) : GameFilesPanel.Callbacks {
    private val main = Handler(Looper.getMainLooper())
    private val panel = GameFilesPanel(activity, filesView, gameDir, this)

    /** Fontes aceitas: arquivo do armazenamento, ou conteúdo de outro app (URI `content://`). */
    private sealed class Source {
        class Local(val file: File) : Source()
        class Remote(val uri: Uri) : Source()
    }

    init {
        drawer.setOnDragListener { _, event -> onDrag(event) }
        setupCancelZone()
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                if (drawerView === filesView) panel.onOpened()
            }

            override fun onDrawerClosed(drawerView: View) {
                if (drawerView === filesView) panel.onClosed()
            }
        })
    }

    /** Botão "Arquivos do jogo" do menu: fecha o menu da direita e abre a gaveta da esquerda. */
    fun openPanel() {
        drawer.closeDrawers()
        drawer.openDrawer(filesView)
    }

    /** Botão "Recarregar recursos". */
    fun reloadResources() {
        drawer.closeDrawers()
        sendReload()
    }

    /** Resultado do seletor do Android ("Escolher no Android…"). `true` se era o nosso. */
    fun handleActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQUEST_PICK) return false
        if (resultCode != Activity.RESULT_OK || data == null) return true
        val uris = ArrayList<Uri>()
        data.data?.let { uris.add(it) }
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) } }
        importSources(uris.distinct().filter { it.scheme == "content" }.map { Source.Remote(it) }, null)
        return true
    }

    // ----- Callbacks da gaveta -----

    override fun onAdd(file: File) = importSources(listOf(Source.Local(file)), null)

    override fun onDragStarted() {
        // Fecha a gaveta depois do início do arrastar, para o jogo aparecer como alvo (o arrastar continua)
        main.post { drawer.closeDrawer(filesView) }
    }

    override fun onPickFromSystem() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        runCatching { activity.startActivityForResult(intent, REQUEST_PICK) }
            .onFailure { Logging.e(TAG, "No document picker", it) }
    }

    override fun onClose() = drawer.closeDrawer(filesView)

    // ----- Arrastar e soltar -----

    private fun onDrag(event: DragEvent): Boolean = when (event.action) {
        DragEvent.ACTION_DRAG_STARTED -> {
            // Aceita o arrastar da nossa gaveta ou qualquer arquivo de outro app (schematics e afins têm tipos variados);
            // o que o Minecraft não suporta é recusado na hora de soltar, com mensagem clara
            val accept = event.localState is DragPayload || event.clipDescription != null
            if (accept) showHint(true)
            accept
        }

        DragEvent.ACTION_DROP -> {
            handleDrop(event)
            true
        }

        DragEvent.ACTION_DRAG_ENDED -> {
            showHint(false)
            true
        }

        else -> true
    }

    private fun showHint(show: Boolean) {
        hint.animate().cancel()
        cancelZone.animate().cancel()
        if (show) {
            hint.alpha = 0f
            hint.visibility = View.VISIBLE
            hint.animate().alpha(1f).setDuration(150).start()
            cancelZone.animate().alpha(0.9f).setDuration(150).start()
        } else {
            hint.animate().alpha(0f).setDuration(150).withEndAction { hint.visibility = View.GONE }.start()
            cancelZone.animate().alpha(0f).setDuration(150).start()
            cancelZone.scaleX = 1f
            cancelZone.scaleY = 1f
        }
    }

    /**
     * Zona "Cancelar": soltar o arquivo aqui desiste sem adicionar nada. É uma View própria que consome o "soltar",
     * então o ouvinte da tela do jogo nem chega a ver esse drop. Fica sempre na tela, transparente fora do arrastar
     * (assim já recebe o início do arrastar), e não pega toques normais (não é clicável).
     */
    private fun setupCancelZone() {
        cancelZone.setOnDragListener { v, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> true
                DragEvent.ACTION_DRAG_ENTERED -> {
                    v.animate().scaleX(1.12f).scaleY(1.12f).alpha(1f).setDuration(100).start()
                    true
                }
                DragEvent.ACTION_DRAG_EXITED -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(0.9f).setDuration(100).start()
                    true
                }
                DragEvent.ACTION_DROP -> {
                    // Libera a permissão de arquivos de outro app, se havia
                    runCatching { if (event.localState !is DragPayload) activity.requestDragAndDropPermissions(event)?.release() }
                    toast(AppStrings.get(R.string.bl_arrasto_cancelado))
                    true
                }
                else -> true
            }
        }
    }

    private fun handleDrop(event: DragEvent) {
        val local = event.localState as? DragPayload
        if (local != null) {
            importSources(listOf(Source.Local(local.file)), null)
            return
        }
        val clip = event.clipData ?: return
        // Arquivo de outro app: precisa da permissão do arrastar para ler o conteúdo
        val permissions = runCatching { activity.requestDragAndDropPermissions(event) }.getOrNull()
        val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            .filter { it.scheme == "content" } // nunca file://: um app não pode nos fazer ler arquivos do launcher
        importSources(uris.map { Source.Remote(it) }, permissions)
    }

    // ----- Importação -----

    private fun importSources(sources: List<Source>, permissions: DragAndDropPermissions?) {
        if (sources.isEmpty()) {
            permissions?.release()
            return
        }
        val dir = gameDir()
        val mcVersion = minecraftVersion()
        EXECUTOR.execute {
            var addedResourcePack = false
            for (source in sources) {
                val name = when (source) {
                    is Source.Local -> source.file.name
                    is Source.Remote -> displayName(source.uri)
                }
                toast(AppStrings.get(R.string.bl_adicionando_arquivo, name))
                try {
                    val result = when (source) {
                        is Source.Local -> GameFileImporter.importFile(source.file, dir)
                        is Source.Remote -> GameFileImporter.importStream({ activity.contentResolver.openInputStream(source.uri) }, name, dir)
                    }
                    toast(successMessage(result))
                    if (result.kind == ImportKind.RESOURCE_PACK) addedResourcePack = true
                } catch (e: ModpackException) {
                    toast(AppStrings.get(R.string.bl_e_um_modpack, name), long = true)
                } catch (e: NoWorldException) {
                    toast(AppStrings.get(R.string.bl_sem_mundo_para_data_pack), long = true)
                } catch (e: UnknownKindException) {
                    toast(AppStrings.get(R.string.bl_tipo_nao_reconhecido_arquivo_2, name), long = true)
                } catch (e: Throwable) {
                    Logging.e(TAG, "Import failed: $name", e)
                    toast(if (e.message == "no space") AppStrings.get(R.string.bl_sem_espaco_livre) else AppStrings.get(R.string.bl_falha_adicionar_arquivo, name))
                }
            }
            permissions?.release()
            // Resource pack novo: recarrega os recursos para o jogo já enxergar (quando a versão tem F3+T)
            if (addedResourcePack && GameFileImporter.supportsResourceReload(mcVersion)) main.postDelayed({ sendReload() }, 600)
        }
    }

    private fun successMessage(r: ImportResult): String = when (r.kind) {
        ImportKind.RESOURCE_PACK -> AppStrings.get(R.string.bl_adicionado_resource_pack, r.name)
        ImportKind.SHADER_PACK -> AppStrings.get(R.string.bl_adicionado_shader, r.name)
        ImportKind.MOD -> AppStrings.get(R.string.bl_adicionado_mod, r.name)
        ImportKind.WORLD -> AppStrings.get(R.string.bl_adicionado_mundo, r.name)
        ImportKind.DATA_PACK -> AppStrings.get(R.string.bl_adicionado_data_pack, r.name, r.world.orEmpty())
        ImportKind.SCHEMATIC, ImportKind.WORLDEDIT_SCHEMATIC -> AppStrings.get(R.string.bl_adicionado_schematic, r.name)
        ImportKind.MODPACK -> r.name // não acontece: o importador recusa modpack antes
    }

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return GameFileImporter.safeName(fromProvider ?: uri.lastPathSegment)
    }

    private fun toast(text: String, long: Boolean = false) {
        main.post { Toast.makeText(activity, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
    }

    /** F3+T: o Minecraft recarrega os recursos. Só funciona com o jogo em primeiro plano. */
    private fun sendReload() {
        toast(AppStrings.get(R.string.bl_recursos_recarregando))
        val f3 = LwjglGlfwKeycode.GLFW_KEY_F3.toInt()
        val t = LwjglGlfwKeycode.GLFW_KEY_T.toInt()
        val mods = CallbackBridge.getCurrentMods()
        CallbackBridge.sendKeyPress(f3, mods, true)
        main.postDelayed({ CallbackBridge.sendKeyPress(t, mods, true) }, 40)
        main.postDelayed({ CallbackBridge.sendKeyPress(t, mods, false) }, 90)
        main.postDelayed({ CallbackBridge.sendKeyPress(f3, mods, false) }, 130)
    }

    private companion object {
        const val TAG = "GameFiles"
        const val REQUEST_PICK = 4711

        // Importar (copiar/extrair) é pesado: uma thread só, daemon, fora da principal
        val EXECUTOR = Executors.newSingleThreadExecutor { r -> Thread(r, "game-files-import").apply { isDaemon = true } }
    }
}
