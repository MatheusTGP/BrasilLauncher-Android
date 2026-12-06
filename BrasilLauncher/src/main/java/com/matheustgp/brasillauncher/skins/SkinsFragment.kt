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
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentBrasilSkinsBinding
import com.matheustgp.brasillauncher.databinding.ItemSkinCardBinding
import com.matheustgp.brasillauncher.event.AccountUpdateEvent
import com.matheustgp.brasillauncher.feature.accounts.AccountsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import java.io.File

/**
 * Tela "Skin e capa" de uma conta Microsoft: mostra a skin e a capa de frente e de costas, deixa escolher outra
 * skin (as da biblioteca: a da conta, já vista, e PNGs importados) e outra das capas que a conta possui.
 * A lógica do perfil, da biblioteca e do desenho está em Skins.kt.
 */
class SkinsFragment : Fragment(R.layout.fragment_brasil_skins) {
    private var _binding: FragmentBrasilSkinsBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var scope: CoroutineScope? = null

    private lateinit var account: MinecraftAccount
    private lateinit var importLauncher: ActivityResultLauncher<Array<String>>

    private var profile: McProfile? = null
    private var activeSkinFile: File? = null
    private var selectedSkinFile: File? = null
    private var selectedCapeId: String? = null
    private var capeTab = false
    private var busy = false

    private val skinBitmaps = HashMap<File, Bitmap>()
    private val capeBitmaps = HashMap<String, Bitmap>()
    private val adapter = CardAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importSkin(it) } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentBrasilSkinsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        val uuid = arguments?.getString(ARG_ACCOUNT_UUID).orEmpty()
        val found = AccountsManager.allAccounts.firstOrNull { it.uniqueUUID == uuid } ?: MinecraftAccount.loadFromUniqueUUID(uuid)
        if (found == null) {
            findNavController().popBackStack()
            return
        }
        account = found
        binding.skinsAccount.text = AppStrings.get(R.string.bl_conta_microsoft, account.username)

        binding.skinsBack.setOnClickListener { findNavController().popBackStack() }
        binding.skinsList.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.skinsList.adapter = adapter
        binding.skinsTabs.addTab(binding.skinsTabs.newTab().setText("Skins"))
        binding.skinsTabs.addTab(binding.skinsTabs.newTab().setText(AppStrings.get(R.string.bl_capas)))
        binding.skinsTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                capeTab = tab.position == 1
                refreshCards()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        binding.skinsImport.setOnClickListener { importLauncher.launch(arrayOf("image/png")) }
        binding.skinsDelete.setOnClickListener { confirmDelete() }
        binding.skinsApply.setOnClickListener { apply() }
        load()
    }

    // ---- Carregar ----

    private fun load() {
        setStatus(AppStrings.get(R.string.bl_carregando_a_skin_e_as_capas))
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchEverything() } }
            if (_binding == null) return@launch
            result.onSuccess {
                setStatus(null)
                selectedSkinFile = activeSkinFile
                selectedCapeId = profile?.activeCape?.id
                refreshCards()
            }.onFailure { e ->
                // Sem acesso à conta ainda dá para ver a biblioteca de skins do aparelho; só aplicar é que não funciona
                setStatus(null)
                selectedSkinFile = SkinLibrary.list().firstOrNull()
                toast(e.message ?: AppStrings.get(R.string.bl_nao_foi_possivel_carregar_a_conta))
                refreshCards()
            }
        }
    }

    /** Perfil + imagens. Roda na thread de rede. */
    private fun fetchEverything() {
        val loaded = MojangProfile.load(account)
        profile = loaded
        loaded.activeSkin?.let { skin ->
            val bitmap = MojangProfile.download(skin.url)
            val file = SkinLibrary.keep(skin, bitmap)
            skinBitmaps[file] = bitmap
            activeSkinFile = file
        }
        loaded.capes.forEach { cape ->
            if (cape.id !in capeBitmaps) runCatching { MojangProfile.download(cape.url) }.getOrNull()?.let { capeBitmaps[cape.id] = it }
        }
    }

    private fun skinBitmap(file: File): Bitmap? = skinBitmaps[file] ?: SkinLibrary.load(file)?.also { skinBitmaps[file] = it }

    // ---- Tela ----

    private fun setStatus(message: String?) {
        binding.skinsStatus.text = message.orEmpty()
        binding.skinsStatus.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun refreshCards() {
        if (_binding == null) return
        binding.skinsApply.text = if (capeTab) AppStrings.get(R.string.bl_usar_esta_capa) else AppStrings.get(R.string.bl_usar_esta_skin)
        binding.skinsImport.visibility = if (capeTab) View.GONE else View.VISIBLE
        binding.skinsDelete.visibility = if (capeTab) View.GONE else View.VISIBLE
        adapter.submit(if (capeTab) capeCards() else skinCards())
        refreshPreview()
    }

    private fun skinCards(): List<Card> = SkinLibrary.list().map { file ->
        val bitmap = skinBitmap(file)
        Card(
            label = file.nameWithoutExtension,
            thumb = bitmap?.let { SkinRenderer.front(it, SkinLibrary.isSlim(it), 4) },
            text = if (bitmap == null) AppStrings.get(R.string.bl_invalida) else null,
            active = file == activeSkinFile,
            selected = file == selectedSkinFile
        ) { selectedSkinFile = file; refreshCards() }
    }

    private fun capeCards(): List<Card> {
        val none = Card(AppStrings.get(R.string.bl_sem_capa), null, AppStrings.get(R.string.bl_sem_capa), profile?.activeCape == null, selectedCapeId == null) {
            selectedCapeId = null; refreshCards()
        }
        val capes = profile?.capes.orEmpty().map { cape ->
            Card(
                label = cape.alias.ifEmpty { AppStrings.get(R.string.bl_capa) },
                thumb = capeBitmaps[cape.id]?.let { SkinRenderer.capeFace(it, 6) },
                text = if (capeBitmaps[cape.id] == null) AppStrings.get(R.string.bl_sem_imagem) else null,
                active = cape.active,
                selected = cape.id == selectedCapeId
            ) { selectedCapeId = cape.id; refreshCards() }
        }
        return listOf(none) + capes
    }

    /** Frente e costas da skin escolhida, com a capa escolhida nas costas. */
    private fun refreshPreview() {
        val file = selectedSkinFile
        val skin = file?.let { skinBitmap(it) }
        if (skin == null) {
            binding.skinsPreviewFront.setImageDrawable(null)
            binding.skinsPreviewBack.setImageDrawable(null)
            binding.skinsPreviewInfo.text = ""
            return
        }
        val slim = SkinLibrary.isSlim(skin)
        val cape = selectedCapeId?.let { capeBitmaps[it] }
        binding.skinsPreviewFront.setImageBitmap(SkinRenderer.front(skin, slim, 10))
        binding.skinsPreviewBack.setImageBitmap(SkinRenderer.back(skin, slim, cape, 10))
        val capeName = profile?.capes?.firstOrNull { it.id == selectedCapeId }?.alias?.ifEmpty { null } ?: AppStrings.get(R.string.bl_none_f)
        binding.skinsPreviewInfo.text = AppStrings.get(R.string.bl_capa_2, if (slim) AppStrings.get(R.string.bl_bracos_finos) else AppStrings.get(R.string.bl_bracos_classicos), capeName)
    }

    // ---- Ações ----

    private fun apply() {
        if (busy) return
        if (capeTab) applyCape() else applySkin()
    }

    private fun applySkin() {
        val file = selectedSkinFile ?: return
        if (file == activeSkinFile) {
            toast(AppStrings.get(R.string.bl_esta_ja_e_a_skin_da))
            return
        }
        val bitmap = skinBitmap(file)
        if (bitmap == null || !SkinLibrary.isValidSkin(bitmap)) {
            toast(AppStrings.get(R.string.bl_esta_imagem_nao_e_uma_skin))
            return
        }
        runBusy(AppStrings.get(R.string.bl_enviando_a_skin)) {
            val updated = MojangProfile.uploadSkin(account, file, SkinLibrary.isSlim(bitmap))
            profile = updated
            activeSkinFile = file
            account.refreshLocalSkin()
            AppStrings.get(R.string.bl_skin_trocada_ela_vale_em_qualquer)
        }
    }

    private fun applyCape() {
        val capeId = selectedCapeId
        if (capeId == profile?.activeCape?.id) {
            toast(if (capeId == null) AppStrings.get(R.string.bl_a_conta_ja_esta_sem_capa) else AppStrings.get(R.string.bl_esta_ja_e_a_capa_da))
            return
        }
        runBusy(AppStrings.get(R.string.bl_trocando_a_capa)) {
            profile = MojangProfile.setCape(account, capeId)
            if (capeId == null) AppStrings.get(R.string.bl_capa_removida) else AppStrings.get(R.string.bl_capa_trocada)
        }
    }

    /** Roda uma chamada de rede mostrando o andamento; [block] devolve a mensagem de sucesso. */
    private fun runBusy(message: String, block: () -> String) {
        busy = true
        setStatus(message)
        binding.skinsApply.alpha = 0.5f
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            busy = false
            if (_binding == null) return@launch
            binding.skinsApply.alpha = 1f
            setStatus(null)
            result.onSuccess {
                EventBus.getDefault().post(AccountUpdateEvent())
                toast(it)
                refreshCards()
            }.onFailure { e -> toast(e.message ?: AppStrings.get(R.string.bl_nao_foi_possivel_aplicar)) }
        }
    }

    private fun importSkin(uri: Uri) {
        val context = requireContext().applicationContext
        scope?.launch {
            val file = withContext(Dispatchers.IO) {
                val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                val name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
                bytes?.let { SkinLibrary.import(it, name) }
            }
            if (_binding == null) return@launch
            if (file == null) {
                toast(AppStrings.get(R.string.bl_escolha_um_png_de_skin_valido))
            } else {
                selectedSkinFile = file
                refreshCards()
                toast(AppStrings.get(R.string.bl_skin_adicionada_a_biblioteca_toque_em))
            }
        }
    }

    private fun confirmDelete() {
        val file = selectedSkinFile ?: return
        if (file == activeSkinFile) {
            toast(AppStrings.get(R.string.bl_esta_e_a_skin_ativa_da))
            return
        }
        AlertDialog.Builder(requireContext(), R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_apagar_da_biblioteca))
            .setMessage(AppStrings.get(R.string.bl_apagar_do_aparelho_a_skin_que, file.nameWithoutExtension))
            .setPositiveButton(AppStrings.get(R.string.bl_apagar)) { _, _ ->
                SkinLibrary.delete(file)
                skinBitmaps.remove(file)
                selectedSkinFile = activeSkinFile
                refreshCards()
            }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()

    override fun onDestroyView() {
        scope?.cancel()
        scope = null
        super.onDestroyView()
        _binding = null
    }

    // ---- Lista de cards ----

    private class Card(
        val label: String,
        val thumb: Bitmap?,
        val text: String?,
        val active: Boolean,
        val selected: Boolean,
        val onClick: () -> Unit
    )

    private class CardAdapter : RecyclerView.Adapter<CardAdapter.ViewHolder>() {
        private var cards: List<Card> = emptyList()

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Card>) {
            cards = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = cards.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            ViewHolder(ItemSkinCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(cards[position])

        class ViewHolder(private val b: ItemSkinCardBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(card: Card) {
                b.skinThumb.setImageBitmap(card.thumb)
                b.skinThumbText.text = card.text.orEmpty()
                b.skinThumbText.visibility = if (card.thumb == null) View.VISIBLE else View.GONE
                b.skinLabel.text = card.label
                b.skinActive.visibility = if (card.active) View.VISIBLE else View.GONE
                b.root.isSelected = card.selected
                b.root.setOnClickListener { card.onClick() }
            }
        }
    }

    companion object {
        const val ARG_ACCOUNT_UUID = "account_uuid"
    }
}
