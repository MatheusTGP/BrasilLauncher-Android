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

package com.matheustgp.brasillauncher.skins

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Activity
import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogSkinSearchBinding
import com.matheustgp.brasillauncher.feature.accounts.AccountType
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import com.matheustgp.brasillauncher.utils.path.PathManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Buscar skin" (tela de Contas): procura a skin de um jogador, mostra de frente e de costas e deixa baixar o PNG
 * ou usá-la como skin da conta offline atual. A busca e o download estão em [SkinSearch].
 *
 * @param onSkinApplied chamado quando a skin foi definida em uma conta offline (para a lista de contas se atualizar)
 */
class SkinSearchDialog(private val activity: Activity, private val onSkinApplied: () -> Unit) {
    private val binding = DialogSkinSearchBinding.inflate(LayoutInflater.from(activity))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var searchJob: Job? = null
    private var found: FoundSkin? = null

    fun show() {
        val dialog = AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setView(binding.root)
            .setNegativeButton(AppStrings.get(R.string.bl_fechar), null)
            .create()
        dialog.setOnDismissListener { scope.cancel() }

        binding.skinSearchButton.setOnClickListener { search() }
        binding.skinGalleryButton.setOnClickListener {
            dialog.dismiss()
            SkinGalleryDialog(activity, onSkinApplied).show()
        }
        binding.skinSearchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
        }
        binding.skinDownloadButton.setOnClickListener { download() }
        binding.skinUseButton.setOnClickListener { useOnOfflineAccount() }
        dialog.show()
    }

    private fun setStatus(message: String?) {
        binding.skinSearchStatus.text = message.orEmpty()
        binding.skinSearchStatus.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun search() {
        val text = binding.skinSearchInput.text.toString()
        (activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(binding.skinSearchInput.windowToken, 0)
        found = null
        binding.skinResult.visibility = View.GONE
        setStatus(AppStrings.get(R.string.bl_buscando))
        searchJob?.cancel()
        searchJob = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { SkinSearch.find(text) } }
            result.onSuccess { show(it) }.onFailure { setStatus(it.message ?: AppStrings.get(R.string.bl_nao_foi_possivel_buscar_a_skin)) }
        }
    }

    private fun show(skin: FoundSkin) {
        val bitmap = BitmapFactory.decodeByteArray(skin.png, 0, skin.png.size)
        if (bitmap == null || !SkinLibrary.isValidSkin(bitmap)) {
            setStatus(AppStrings.get(R.string.bl_a_skin_recebida_nao_tem_um))
            return
        }
        found = skin
        setStatus(null)
        binding.skinPreviewFront.setImageBitmap(SkinRenderer.front(bitmap, skin.slim, 8))
        binding.skinPreviewBack.setImageBitmap(SkinRenderer.back(bitmap, skin.slim, null, 8))
        binding.skinResultName.text = skin.name
        binding.skinResultInfo.text = "${if (skin.slim) "Modelo fino (Alex)" else AppStrings.get(R.string.bl_modelo_classico_steve)} · ${bitmap.width}×${bitmap.height}"
        binding.skinUseButton.visibility = if (offlineAccount() != null) View.VISIBLE else View.GONE
        binding.skinResult.visibility = View.VISIBLE
    }

    private fun download() {
        val skin = found ?: return
        binding.skinDownloadButton.isEnabled = false
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { SkinSearch.saveToDevice(activity, skin) } }
            binding.skinDownloadButton.isEnabled = true
            result.onSuccess {
                Toast.makeText(activity, AppStrings.get(R.string.bl_skin_salva_em_tambem_na_biblioteca, it), Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(activity, AppStrings.get(R.string.bl_nao_foi_possivel_salvar_3, it.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** A conta atual, se for offline (a skin só pode ser trocada à mão nessas). */
    private fun offlineAccount() = AccountsManager.currentAccount?.takeIf {
        it.accountType == AccountType.LOCAL.type && !AccountUtils.isOtherLoginAccount(it)
    }

    private fun useOnOfflineAccount() {
        val skin = found ?: return
        val account = offlineAccount() ?: return
        runCatching {
            PathManager.DIR_USER_SKIN.mkdirs()
            File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png").writeBytes(skin.png)
            // O perfil encontrado diz o modelo (braços finos ou clássicos): o jogo usa ele em vez de adivinhar pela imagem
            OfflineSkin.saveModel(account.uniqueUUID, skin.slim)
        }.onSuccess {
            Toast.makeText(activity, AppStrings.get(R.string.bl_skin_de_definida_na_conta, skin.name, account.username), Toast.LENGTH_LONG).show()
            onSkinApplied()
        }.onFailure {
            Toast.makeText(activity, AppStrings.get(R.string.bl_nao_foi_possivel_definir_a_skin), Toast.LENGTH_LONG).show()
        }
    }
}
