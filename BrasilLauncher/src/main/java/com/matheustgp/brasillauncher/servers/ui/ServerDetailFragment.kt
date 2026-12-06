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

package com.matheustgp.brasillauncher.servers.ui

import com.matheustgp.brasillauncher.utils.AppStrings
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentServerDetailBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.feature.version.VersionsManager
import com.matheustgp.brasillauncher.mods.ui.ZoomImageView
import com.matheustgp.brasillauncher.servers.PingResult
import com.matheustgp.brasillauncher.servers.ServerEntry
import com.matheustgp.brasillauncher.servers.ServerPinger
import com.matheustgp.brasillauncher.versions.ServersFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Detalhes de um servidor: banner grande, ícone, nome, números e imagens. O ping só é medido aqui,
 * depois que o usuário abre o servidor (a lista não faz nenhuma conexão com os servidores).
 */
class ServerDetailFragment : Fragment(R.layout.fragment_server_detail) {
    private var _binding: FragmentServerDetailBinding? = null
    private val binding get() = requireNotNull(_binding)

    private var scope: CoroutineScope? = null
    private lateinit var server: ServerEntry
    private var pinging = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentServerDetailBinding.bind(view)
        val entry = arguments?.getString(ARG_SERVER)?.let(ServerEntry::fromRaw)
        if (entry == null) {
            findNavController().navigateUp()
            return
        }
        server = entry
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        binding.detailBack.setOnClickListener { findNavController().navigateUp() }
        bindServer()
        binding.cardPing.setOnClickListener { measurePing() }
        measurePing()
    }

    private fun bindServer() {
        val s = server
        val number = NumberFormat.getIntegerInstance(Locale.getDefault())
        val context = requireContext()

        binding.detailName.text = s.name
        binding.detailVerified.visibility = if (s.verified) View.VISIBLE else View.GONE
        binding.detailAddress.text = s.address
        // Ícone de copiar ao lado do endereço: tocar nele copia o IP
        val copyIcon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_copy)?.mutate()
        val copySize = resources.getDimensionPixelSize(R.dimen._11sdp)
        copyIcon?.setBounds(0, 0, copySize, copySize)
        binding.detailAddress.setCompoundDrawablesRelative(null, null, copyIcon, null)
        binding.detailAddress.compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen._4sdp)
        binding.detailAddress.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(0xE6FFFFFF.toInt())
        setStatus(s.online)

        // Banner grande e ícone: carregados com tamanho limitado para não pesar na memória
        if (!s.banner.isNullOrBlank()) {
            Glide.with(this).load(s.banner).override(1280, 480).centerCrop().into(binding.detailBanner)
        }
        val radius = resources.getDimensionPixelSize(R.dimen._8sdp)
        Glide.with(this).load(s.icon).override(256).transform(RoundedCorners(radius))
            .placeholder(R.drawable.ic_servers).error(R.drawable.ic_servers).into(binding.detailIcon)

        binding.valuePing.text = "…"
        binding.hintPing.text = AppStrings.get(R.string.bl_medindo)
        binding.valuePlayers.text = number.format(s.playersOnline)
        binding.hintPlayers.text = AppStrings.get(R.string.bl_de, number.format(s.playersMax))
        binding.valueVersion.text = s.version?.takeIf { it.isNotBlank() && it.length <= 14 } ?: "—"
        binding.hintVersion.text = if (s.isBedrock) "Bedrock" else "Java"
        binding.valueVotes.text = number.format(s.votesMonth)
        binding.hintVotes.text = AppStrings.get(R.string.bl_no_total, number.format(s.votesTotal))
        binding.valueRating.text = if (s.ratingCount > 0) "${String.format(Locale.getDefault(), "%.1f", s.ratingAverage)} ★" else "—"
        binding.hintRating.text = if (s.ratingCount > 0) AppStrings.get(R.string.bl_avaliacoes, s.ratingCount) else AppStrings.get(R.string.bl_sem_avaliacoes)

        val created = s.createdAtMillis
        binding.valueCreated.text = if (created > 0) SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(created)) else "—"
        binding.hintCreated.text = if (created > 0) relativeAge(created) else ""

        binding.valueVerified.text = if (s.verified) AppStrings.get(R.string.bl_verificado) else AppStrings.get(R.string.bl_nao_verificado)
        binding.valueVerified.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (s.verified) R.drawable.ic_verified else 0, 0, 0, 0
        )
        binding.valueVerified.compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen._4sdp)
        binding.valueVerified.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        binding.hintVerified.text = if (s.verified) "pelo minecraftserve.rs" else AppStrings.get(R.string.bl_ainda_sem_o_selo)

        binding.valueEdition.text = if (s.isBedrock) "Bedrock" else "Java"
        binding.hintEdition.text = "porta ${s.port}"

        binding.detailTagline.text = s.tagline.ifBlank { AppStrings.get(R.string.bl_este_servidor_ainda_nao_tem_uma) }
        val motd = s.motd?.takeIf { it.isNotBlank() }
        binding.detailMotd.visibility = if (motd == null) View.GONE else View.VISIBLE
        binding.detailMotd.text = motd?.let { "MOTD: $it" }

        buildTags(s.tags)
        buildImages(s)

        // O endereço do topo e o botão copiam a mesma coisa
        binding.actionCopy.setOnClickListener { copyAddress() }
        binding.detailAddress.setOnClickListener { copyAddress() }
        binding.actionSend.setOnClickListener { sendToInstance() }
        binding.actionSite.setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
                .onFailure { Toast.makeText(context, AppStrings.get(R.string.bl_nao_foi_possivel_abrir_o_site), Toast.LENGTH_SHORT).show() }
        }
    }

    /** Escolhe uma instância e coloca este servidor na lista de servidores dela (servers.dat). */
    private fun sendToInstance() {
        val context = requireContext()
        if (server.isBedrock) {
            Toast.makeText(context, AppStrings.get(R.string.bl_servidores_bedrock_nao_funcionam_nas_instanc), Toast.LENGTH_LONG).show()
            return
        }
        val versions = VersionsManager.getVersions().filter { it.isValid() }
        if (versions.isEmpty()) {
            Toast.makeText(context, AppStrings.get(R.string.bl_nenhuma_instancia_instalada), Toast.LENGTH_SHORT).show()
            return
        }
        // A instância selecionada no launcher vem primeiro
        val current = VersionsManager.getCurrentVersion()?.getVersionName()
        val sorted = versions.sortedByDescending { it.getVersionName() == current }
        val labels = sorted.map { if (it.getVersionName() == current) "${it.getVersionName()}  (selecionada)" else it.getVersionName() }.toTypedArray()
        AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
            .setTitle(AppStrings.get(R.string.bl_enviar_para_qual_instancia))
            .setItems(labels) { _, index -> addToInstance(sorted[index]) }
            .setNegativeButton(AppStrings.get(R.string.bl_cancelar), null)
            .show()
    }

    private fun addToInstance(version: Version) {
        val context = requireContext()
        val s = server
        scope?.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = version.getGameDir().also { it.mkdirs() }
                    val file = ServersFile(dir)
                    if (file.list().any { it.address.equals(s.address, ignoreCase = true) }) false
                    else { file.add(s.name, s.address); true }
                }
            }
            result.onSuccess { added ->
                val message = if (added) AppStrings.get(R.string.bl_foi_adicionado_a_instancia, s.name, version.getVersionName())
                else AppStrings.get(R.string.bl_ja_esta_na_lista_da_instancia, s.name, version.getVersionName())
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, AppStrings.get(R.string.bl_nao_foi_possivel_gravar_o_servidor), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun copyAddress() {
        val context = requireContext()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(AppStrings.get(R.string.bl_endereco_do_servidor), server.address))
        Toast.makeText(context, AppStrings.get(R.string.bl_endereco_copiado, server.address), Toast.LENGTH_SHORT).show()
    }

    private fun setStatus(online: Boolean) {
        binding.detailStatus.text = if (online) "● Online" else "● Offline"
        val color = if (online) 0xFF3DDC84.toInt() else 0xFFFF6B6B.toInt()
        binding.detailStatus.setTextColor(color)
        binding.detailStatus.background = GradientDrawable().apply {
            cornerRadius = 100f
            setColor((color and 0x00FFFFFF) or 0x33000000)
        }
    }

    private fun relativeAge(millis: Long): String {
        val days = ((System.currentTimeMillis() - millis) / 86_400_000L).toInt()
        return when {
            days <= 0 -> AppStrings.get(R.string.bl_today)
            days == 1 -> AppStrings.get(R.string.bl_yesterday)
            days < 60 -> AppStrings.get(R.string.bl_ha_dias, days)
            days < 365 -> AppStrings.get(R.string.bl_ha_meses, days / 30)
            days / 365 == 1 -> AppStrings.get(R.string.bl_ago_year, 1)
            else -> AppStrings.get(R.string.bl_ago_years, days / 365)
        }
    }

    private fun buildTags(tags: List<String>) {
        val container = binding.detailTags
        container.removeAllViews()
        container.visibility = if (tags.isEmpty()) View.GONE else View.VISIBLE
        val accent = requireContext().getColor(R.color.accent_primary)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        tags.forEach { tag ->
            container.addView(TextView(requireContext()).apply {
                text = tag.replaceFirstChar { it.uppercase() }
                setTextColor(accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14f).toFloat()
                    setColor((accent and 0x00FFFFFF) or 0x26000000)
                }
            }, ViewGroup.MarginLayoutParams(-2, -2).apply { marginEnd = dp(6f) })
        }
    }

    /** Banner e ícone em miniatura; tocar abre a imagem inteira com zoom. */
    private fun buildImages(s: ServerEntry) {
        val urls = listOfNotNull(s.banner, s.icon).filter { it.isNotBlank() }
        val visible = if (urls.isEmpty()) View.GONE else View.VISIBLE
        binding.detailImagesTitle.visibility = visible
        binding.detailImagesScroll.visibility = visible
        val container = binding.detailImages
        container.removeAllViews()
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
        urls.forEach { url ->
            val isBanner = url == s.banner
            val thumb = ImageView(requireContext()).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.bg_selectable_card)
                setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
                setOnClickListener { openViewer(url) }
            }
            Glide.with(this).load(url).override(if (isBanner) 640 else 256).into(thumb)
            container.addView(thumb, ViewGroup.MarginLayoutParams(if (isBanner) dp(210f) else dp(80f), dp(80f)).apply { marginEnd = dp(8f) })
        }
    }

    private fun openViewer(url: String) {
        val context = requireContext()
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val zoom = ZoomImageView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        Glide.with(this).load(url).override(2048).into(zoom)
        dialog.setContentView(zoom)
        dialog.show()
    }

    /** Mede o ping do servidor (em segundo plano). Só roda aqui, depois que o usuário abre o servidor. */
    private fun measurePing() {
        if (pinging || _binding == null) return
        pinging = true
        binding.valuePing.text = "…"
        binding.valuePing.setTextColor(binding.valuePlayers.currentTextColor)
        binding.hintPing.text = AppStrings.get(R.string.bl_medindo)
        val s = server
        scope?.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ServerPinger.ping(s.host, s.port, s.isBedrock) } }
            pinging = false
            if (_binding == null) return@launch
            result.onSuccess { showPing(it) }.onFailure {
                binding.valuePing.text = "—"
                binding.hintPing.text = AppStrings.get(R.string.bl_sem_resposta_toque_para_tentar)
            }
        }
    }

    private fun showPing(ping: PingResult) {
        val number = NumberFormat.getIntegerInstance(Locale.getDefault())
        binding.valuePing.text = "${ping.latencyMs} ms"
        binding.valuePing.setTextColor(
            when {
                ping.latencyMs < 80 -> 0xFF3DDC84.toInt()
                ping.latencyMs < 180 -> 0xFFFFC107.toInt()
                else -> 0xFFFF6B6B.toInt()
            }
        )
        binding.hintPing.text = when {
            ping.latencyMs < 80 -> AppStrings.get(R.string.bl_excelente_toque_para_medir)
            ping.latencyMs < 180 -> AppStrings.get(R.string.bl_bom_toque_para_medir)
            else -> AppStrings.get(R.string.bl_alto_toque_para_medir)
        }
        setStatus(true)
        // O servidor respondeu agora: os números dele valem mais que os da lista (que atualiza a cada minuto)
        ping.playersOnline?.let { binding.valuePlayers.text = number.format(it) }
        ping.playersMax?.let { binding.hintPlayers.text = AppStrings.get(R.string.bl_de, number.format(it)) }
        ping.version?.takeIf { it.isNotBlank() && it.length <= 14 }?.let { binding.valueVersion.text = it }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scope?.cancel()
        scope = null
        _binding = null
    }

    companion object {
        const val ARG_SERVER = "server_json"
    }
}
