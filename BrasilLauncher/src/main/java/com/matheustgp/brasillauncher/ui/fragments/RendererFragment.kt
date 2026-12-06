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

package com.matheustgp.brasillauncher.ui.fragments

import com.matheustgp.brasillauncher.utils.AppStrings
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.matheustgp.brasillauncher.ui.navigateToTopLevel
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentRendererBinding
import com.matheustgp.brasillauncher.databinding.ItemRendererCardBinding
import com.matheustgp.brasillauncher.renderer.RendererInterface
import com.matheustgp.brasillauncher.renderer.Renderers
import com.matheustgp.brasillauncher.setting.AllSettings

/**
 * Tela de seleção do renderizador gráfico.
 * A escolha é salva em [AllSettings.renderer] pelo identificador único do renderizador.
 */
class RendererFragment : Fragment(R.layout.fragment_renderer) {
    private var _binding: FragmentRendererBinding? = null
    private val binding get() = requireNotNull(_binding)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRendererBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        Renderers.init()
        val renderers = Renderers.getCompatibleRenderers(requireContext()).second
        val items = renderers.map { it.toItem() }

        // Mesma regra do Renderers.setCurrentRenderer: valor salvo inválido cai no primeiro compatível.
        val saved = AllSettings.renderer.getValue()
        val selectedId = items.firstOrNull { it.uniqueId == saved }?.uniqueId ?: items.firstOrNull()?.uniqueId

        val adapter = RendererAdapter(items, selectedId) { item ->
            AllSettings.renderer.put(item.uniqueId).save()
        }

        // Largura útil aproximada (tela menos a barra lateral) dividida pela largura de um card.
        val widthDp = resources.configuration.screenWidthDp - SIDEBAR_WIDTH_DP
        val spanCount = (widthDp / CARD_MIN_WIDTH_DP).coerceIn(1, 4)
        binding.rendererList.apply {
            layoutManager = GridLayoutManager(requireContext(), spanCount)
            this.adapter = adapter
            itemAnimator = null
        }

        binding.rendererAdvancedButton.setOnClickListener {
            navigateToTopLevel(R.id.settingsFragment)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun RendererInterface.toItem(): RendererItem {
        val info = UNIQUE_INFO[getUniqueIdentifier()] ?: RENDERER_INFO[getRendererId()] ?: EXTRA_INFO
        return RendererItem(
            uniqueId = getUniqueIdentifier(),
            rendererId = getRendererId(),
            name = if (info === EXTRA_INFO) getRendererName() else info.name,
            description = info.description?.let { AppStrings.get(it) }
                ?: AppStrings.get(R.string.bl_renderizador_adicional_instalado_no_launcher),
            range = AppStrings.get(info.range),
            how = AppStrings.get(info.how),
            best = AppStrings.get(info.best),
            watch = AppStrings.get(info.watch),
            shaders = AppStrings.get(info.shaders),
            badge = info.badge?.let { AppStrings.get(it) },
            colors = info.colors
        )
    }

    private data class RendererItem(
        val uniqueId: String,
        val rendererId: String,
        val name: String,
        val description: String,
        val range: String,
        val how: String,
        val best: String,
        val watch: String,
        val shaders: String,
        val badge: String?,
        val colors: IntArray
    )

    /** Dados de um renderizador na tela: textos (ids de string, resolvidos na hora) e as cores do fundo do card. */
    private class RendererInfo(
        val name: String,
        val description: Int?,
        val range: Int,
        val how: Int,
        val best: Int,
        val watch: Int,
        val badge: Int?,
        val colors: IntArray,
        /** Se roda shaders (OptiFine/Iris): resposta curta testada no aparelho, ou o motivo de não rodar. */
        val shaders: Int
    )

    private class RendererAdapter(
        private val items: List<RendererItem>,
        selectedId: String?,
        private val onSelected: (RendererItem) -> Unit
    ) : RecyclerView.Adapter<RendererAdapter.ViewHolder>() {
        private var selectedId: String? = selectedId
        private val expanded = HashSet<String>()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemRendererCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(binding)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val isSelected = item.uniqueId == selectedId
            holder.bind(item, isSelected, item.uniqueId in expanded)
            holder.binding.rendererMore.setOnClickListener {
                if (!expanded.add(item.uniqueId)) expanded.remove(item.uniqueId)
                notifyItemChanged(holder.bindingAdapterPosition)
            }
            holder.itemView.setOnClickListener {
                if (item.uniqueId == selectedId) return@setOnClickListener
                val previous = items.indexOfFirst { it.uniqueId == selectedId }
                selectedId = item.uniqueId
                if (previous >= 0) notifyItemChanged(previous)
                notifyItemChanged(holder.bindingAdapterPosition)
                onSelected(item)
            }
        }

        class ViewHolder(val binding: ItemRendererCardBinding) : RecyclerView.ViewHolder(binding.root) {
            fun bind(item: RendererItem, isSelected: Boolean, isExpanded: Boolean) {
                binding.rendererName.text = item.name
                binding.rendererDescription.text = item.description
                binding.rendererRange.text = item.range
                binding.rendererRange.typeface = pixelFont(binding.root.context)
                binding.rendererBadge.isVisible = item.badge != null
                binding.rendererBadge.text = item.badge
                binding.rendererHow.text = item.how
                binding.rendererBest.text = item.best
                binding.rendererWatch.text = item.watch
                binding.rendererShaders.text = item.shaders
                binding.rendererDetails.isVisible = isExpanded
                binding.rendererMore.setText(if (isExpanded) R.string.bl_rinfo_less else R.string.bl_rinfo_more)
                binding.rendererRadio.isChecked = isSelected
                binding.rendererCard.isSelected = isSelected
                binding.rendererThumb.setImageDrawable(thumbnailFor(item))
            }

            /**
             * Fonte estilo Minecraft: usa `res/font/minecraft` quando existir (ex.: Monocraft, licença OFL);
             * sem ela, cai numa monoespaçada em negrito.
             */
            private fun pixelFont(context: Context): Typeface {
                val id = context.resources.getIdentifier("minecraft", "font", context.packageName)
                return (if (id != 0) ResourcesCompat.getFont(context, id) else null)
                    ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }

            /**
             * Usa a imagem `renderer_thumb_<rendererId>` (ex.: renderer_thumb_opengles3) quando existir
             * em res/drawable; caso contrário, um degradê com as cores do renderizador.
             */
            private fun thumbnailFor(item: RendererItem) = run {
                val context = binding.root.context
                val resId = context.resources.getIdentifier(
                    "renderer_thumb_${item.rendererId}", "drawable", context.packageName
                )
                if (resId != 0) context.getDrawable(resId)
                else GradientDrawable(GradientDrawable.Orientation.TL_BR, item.colors)
            }
        }
    }

    companion object {
        /** Nome amigável do renderizador (usado também na Home). */
        fun displayName(renderer: RendererInterface): String =
            (UNIQUE_INFO[renderer.getUniqueIdentifier()] ?: RENDERER_INFO[renderer.getRendererId()])?.name ?: renderer.getRendererName()

        private const val SIDEBAR_WIDTH_DP = 200
        private const val CARD_MIN_WIDTH_DP = 190

        private fun info(
            name: String, description: Int, range: Int, how: Int, best: Int, watch: Int, badge: Int?, c1: Long, c2: Long,
            shaders: Int = R.string.bl_rinfo_shaders_nao
        ) = RendererInfo(name, description, range, how, best, watch, badge, intArrayOf(c1.toInt(), c2.toInt()), shaders)

        /** Renderizador de plugin (sem entrada própria): textos genéricos e o fundo marrom padrão. */
        private val EXTRA_INFO = RendererInfo(
            "", null, R.string.bl_rinfo_range_extra,
            R.string.bl_rinfo_extra_how, R.string.bl_rinfo_extra_best, R.string.bl_rinfo_extra_watch, R.string.bl_rinfo_badge_extra,
            intArrayOf(0xFF3A2211.toInt(), 0xFF8A4A18.toInt()),
            R.string.bl_rinfo_shaders_incerto
        )

        /**
         * Renderizadores que dividem o mesmo id com outro (o VulkanZink e o Kopper usam o mesmo id nativo, que é o que
         * o código nativo reconhece): o card deles é escolhido pelo identificador único.
         */
        private val UNIQUE_INFO by lazy {
            mapOf(
                com.matheustgp.brasillauncher.renderer.renderers.VulkanZinkModernRenderer.UNIQUE_ID to info(
                    "VulkanZink", R.string.bl_zink_moderno_desc, R.string.bl_rinfo_range_all,
                    R.string.bl_rinfo_zink_how, R.string.bl_rinfo_zink_best, R.string.bl_rinfo_zink_watch, null, 0xFF6A1E0E, 0xFFE8581A, R.string.bl_rinfo_shaders_lento
                ),
                com.matheustgp.brasillauncher.renderer.renderers.KopperZinkModernRenderer.UNIQUE_ID to info(
                    "Kopper Zink", R.string.bl_kopper_moderno_desc, R.string.bl_rinfo_range_all,
                    R.string.bl_rinfo_kopper_how, R.string.bl_rinfo_kopper_best, R.string.bl_rinfo_kopper_watch, null, 0xFF7A1E0E, 0xFFFF6A3A, R.string.bl_rinfo_shaders_sim
                ),
            )
        }

        private val RENDERER_INFO = mapOf(
            "auto" to info("Auto", R.string.bl_auto_renderizador_descricao, R.string.bl_rinfo_range_auto,
                R.string.bl_rinfo_auto_how, R.string.bl_rinfo_auto_best, R.string.bl_rinfo_auto_watch, R.string.bl_rinfo_badge_recommended, 0xFF2A4A6A, 0xFF7AB5F2, R.string.bl_rinfo_shaders_auto),
            "opengles3" to info("Krypton", R.string.bl_compatibilidade_e_boa_performance_em_maioria, R.string.bl_rinfo_range_all,
                R.string.bl_rinfo_krypton_how, R.string.bl_rinfo_krypton_best, R.string.bl_rinfo_krypton_watch, null, 0xFF7A3E0E, 0xFFF2A65A),
            "opengles3_ltw" to info("LTW", R.string.bl_ltw_descricao, R.string.bl_rinfo_range_117,
                R.string.bl_rinfo_ltw_how, R.string.bl_rinfo_ltw_best, R.string.bl_rinfo_ltw_watch, R.string.bl_rinfo_badge_experimental, 0xFF1F5A63, 0xFF6CC4C9),
            "opengles_mobileglues" to info("MobileGlues", R.string.bl_suporte_a_opengl_4_0_melhor, R.string.bl_rinfo_range_all,
                R.string.bl_rinfo_mg_how, R.string.bl_rinfo_mg_best, R.string.bl_rinfo_mg_watch, null, 0xFF8A4A18, 0xFFFFC27A, R.string.bl_rinfo_shaders_incerto),
            "opengles2" to info("GL4ES", R.string.bl_boa_performance_em_dispositivos_mais_antigos, R.string.bl_rinfo_range_old,
                R.string.bl_rinfo_gl4es_how, R.string.bl_rinfo_gl4es_best, R.string.bl_rinfo_gl4es_watch, null, 0xFF4A5A2A, 0xFFB5C77A),
            "vulkan_zink" to info("VulkanZink", R.string.bl_renderizador_vulkan_melhor_desempenho_em_dis, R.string.bl_rinfo_range_all,
                R.string.bl_rinfo_zink_how, R.string.bl_rinfo_zink_best, R.string.bl_rinfo_zink_watch, null, 0xFF6A1E0E, 0xFFE8581A, R.string.bl_rinfo_shaders_lento),
            "opengles3_desktopgl_zink_kopper" to info("Kopper Zink", R.string.bl_zink_com_kopper_opengl_4_6, R.string.bl_rinfo_range_all,
                R.string.bl_rinfo_kopper_how, R.string.bl_rinfo_kopper_best, R.string.bl_rinfo_kopper_watch, null, 0xFF7A1E0E, 0xFFFF6A3A, R.string.bl_rinfo_shaders_sim),
            "gallium_virgl" to info("VirGL", R.string.bl_renderizacao_alternativa_com_boa_compatibili, R.string.bl_rinfo_range_all,
                R.string.bl_rinfo_virgl_how, R.string.bl_rinfo_virgl_best, R.string.bl_rinfo_virgl_watch, null, 0xFF3A3A1E, 0xFF9A8A3A)
        )
    }
}
