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

package com.matheustgp.brasillauncher.ui.adapters

import com.matheustgp.brasillauncher.utils.AppStrings
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ItemAccountCardBinding
import com.matheustgp.brasillauncher.feature.accounts.AccountUtils
import com.matheustgp.brasillauncher.utils.Logging
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.matheustgp.brasillauncher.skins.SkinLoader
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.io.File

/**
 * Lista de contas do BrasilLauncher: cada card mostra avatar, nome, tipo da conta,
 * o estado ("Ativa" / "Usar") e um menu com as ações da conta.
 */
class AccountCardAdapter(
    private val listener: Listener
) : RecyclerView.Adapter<AccountCardAdapter.ViewHolder>() {
    private val accounts: MutableList<MinecraftAccount> = mutableListOf()
    private var activeUuid: String? = null

    interface Listener {
        fun onSelect(account: MinecraftAccount)
        fun onRefresh(account: MinecraftAccount)
        fun onDelete(account: MinecraftAccount)
        fun onSetSkin(account: MinecraftAccount)
        fun onRemoveSkin(account: MinecraftAccount)
        fun onRemoveCape(account: MinecraftAccount)
        fun onOpenSkins(account: MinecraftAccount)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<MinecraftAccount>, activeUuid: String?) {
        accounts.clear()
        accounts.addAll(list)
        this.activeUuid = activeUuid
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAccountCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun getItemCount() = accounts.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(accounts[position])
    }

    inner class ViewHolder(private val binding: ItemAccountCardBinding) : RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind(account: MinecraftAccount) {
            val isActive = account.uniqueUUID == activeUuid
            val canRefresh = AccountUtils.isMicrosoftAccount(account) || AccountUtils.isOtherLoginAccount(account)

            binding.accountName.text = account.username
            val isLocal = !canRefresh
            val skinFile = File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".png")
            val hasSkin = isLocal && skinFile.isFile
            val hasCape = isLocal && File(PathManager.DIR_USER_SKIN, account.uniqueUUID + ".cape.png").isFile
            binding.accountType.text = when {
                AccountUtils.isMicrosoftAccount(account) -> AppStrings.get(R.string.bl_conta_microsoft_2)
                AccountUtils.isOtherLoginAccount(account) -> account.accountType
                hasSkin -> AppStrings.get(R.string.bl_conta_offline_skin_personalizada)
                hasCape -> AppStrings.get(R.string.bl_conta_offline_capa_personalizada)
                else -> AppStrings.get(R.string.bl_conta_offline)
            }
            binding.accountCard.isSelected = isActive
            bindAutoLogin(account)
            // Conta Microsoft: botão para trocar a skin e a capa (pela API da conta)
            binding.accountSkins.visibility = if (AccountUtils.isMicrosoftAccount(account)) android.view.View.VISIBLE else android.view.View.GONE
            binding.accountSkins.setOnClickListener { listener.onOpenSkins(account) }
            bindAvatar(account)
            bindAction(account, isActive)

            binding.root.setOnClickListener { listener.onSelect(account) }
            binding.accountMore.setOnClickListener { anchor ->
                PopupMenu(context, anchor).apply {
                    if (canRefresh) menu.add(0, MENU_REFRESH, 0, AppStrings.get(R.string.bl_atualizar_login))
                    if (isLocal) {
                        menu.add(0, MENU_SET_SKIN, 1, AppStrings.get(R.string.bl_definir_skin_png))
                        if (hasSkin) menu.add(0, MENU_REMOVE_SKIN, 2, AppStrings.get(R.string.bl_remover_skin))
                        if (hasCape) menu.add(0, MENU_REMOVE_CAPE, 2, AppStrings.get(R.string.bl_galeria_remover_capa))
                    }
                    menu.add(0, MENU_DELETE, 3, AppStrings.get(R.string.bl_excluir_conta))
                    setOnMenuItemClickListener { item ->
                        when (item.itemId) {
                            MENU_REFRESH -> listener.onRefresh(account)
                            MENU_DELETE -> listener.onDelete(account)
                            MENU_SET_SKIN -> listener.onSetSkin(account)
                            MENU_REMOVE_SKIN -> listener.onRemoveSkin(account)
                            MENU_REMOVE_CAPE -> listener.onRemoveCape(account)
                        }
                        true
                    }
                }.show()
            }
        }

        /** Switch "Login automático ao jogar" (contas Microsoft): ligado, o launcher só refaz o login quando o token expira. */
        private fun bindAutoLogin(account: MinecraftAccount) {
            val sw = binding.accountAutoLogin
            sw.setOnCheckedChangeListener(null)
            if (!AccountUtils.isMicrosoftAccount(account)) {
                sw.visibility = android.view.View.GONE
                return
            }
            sw.visibility = android.view.View.VISIBLE
            sw.isChecked = account.isAutoLoginEnabled
            sw.setOnCheckedChangeListener { _, enabled ->
                account.autoLogin = enabled
                // Relê o arquivo antes de gravar: o login pode ter renovado os tokens depois que esta lista foi carregada
                runCatching {
                    MinecraftAccount.loadFromUniqueUUID(account.uniqueUUID)?.let {
                        it.autoLogin = enabled
                        it.save()
                    }
                }.onFailure { e -> Logging.e("AccountCardAdapter", "Failed to save auto login option.", e) }
            }
        }

        private fun bindAvatar(account: MinecraftAccount) {
            runCatching {
                binding.accountAvatar.setImageDrawable(
                    SkinLoader.getAvatarDrawable(
                        context,
                        account,
                        context.resources.getDimensionPixelSize(R.dimen._40sdp)
                    )
                )
            }.onFailure { e ->
                Logging.e("AccountCardAdapter", "Failed to load avatar.", e)
            }
        }

        /** Conta ativa: pílula "✓ Ativa" laranja; demais: botão "Usar". */
        private fun bindAction(account: MinecraftAccount, isActive: Boolean) {
            binding.accountAction.apply {
                if (isActive) {
                    text = AppStrings.get(R.string.bl_ativa)
                    setTextColor(context.getColor(R.color.accent_primary))
                    setBackgroundResource(R.drawable.bg_pill_accent)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(
                        context.getDrawable(R.drawable.ic_check)?.mutate()?.apply {
                            setTint(context.getColor(R.color.accent_primary))
                        }, null, null, null
                    )
                    compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen._4sdp)
                    isClickable = false
                    setOnClickListener(null)
                } else {
                    text = AppStrings.get(R.string.bl_usar)
                    setTextColor(context.getColor(R.color.primary_text))
                    setBackgroundResource(R.drawable.bg_button_neutral)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
                    isClickable = true
                    setOnClickListener { listener.onSelect(account) }
                }
            }
        }
    }

    private companion object {
        const val MENU_REFRESH = 1
        const val MENU_DELETE = 2
        const val MENU_SET_SKIN = 3
        const val MENU_REMOVE_SKIN = 4
        const val MENU_REMOVE_CAPE = 5
    }
}
