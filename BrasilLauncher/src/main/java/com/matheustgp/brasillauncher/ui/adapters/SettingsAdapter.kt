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
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.game.MicTester
import com.matheustgp.brasillauncher.ui.fragments.SettingItem
import com.matheustgp.brasillauncher.ui.fragments.SettingsCatalog
import com.matheustgp.brasillauncher.ui.ThemeColor
import com.matheustgp.brasillauncher.ui.ThemeManager
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.controls.ControlEditorActivity
import com.matheustgp.brasillauncher.controls.ControlsRepository
import com.matheustgp.brasillauncher.databinding.ItemControlLayoutRowBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingControlsBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingMicBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingHeaderBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingMousePreviewBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingSliderBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingSwitchBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingThemePickerBinding
import com.matheustgp.brasillauncher.databinding.ItemSettingValueBinding
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.ui.dialog.EditTextDialog
import com.matheustgp.brasillauncher.utils.ZHTools
import com.matheustgp.brasillauncher.utils.image.ImageUtils

/**
 * Mostra os itens de uma categoria de configurações. Cada alteração é salva na hora pela
 * própria unidade de configuração ([SettingItem] -> `unit.put(...).save()`).
 */
class SettingsAdapter(
    private val onAction: (String) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var allItems: List<SettingItem> = emptyList()
    private var visibleItems: List<SettingItem> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun setItems(items: List<SettingItem>) {
        allItems = items
        visibleItems = items.filter { it.visible() }
        notifyDataSetChanged()
    }

    /** Reavalia a visibilidade dos itens (alguns dependem do valor de outros). */
    @SuppressLint("NotifyDataSetChanged")
    private fun refreshVisibility() {
        val newVisible = allItems.filter { it.visible() }
        if (newVisible.size != visibleItems.size || newVisible.zip(visibleItems).any { (a, b) -> a !== b }) {
            visibleItems = newVisible
            notifyDataSetChanged()
        }
    }

    override fun getItemCount() = visibleItems.size

    override fun getItemViewType(position: Int) = when (visibleItems[position]) {
        is SettingItem.Header -> TYPE_HEADER
        is SettingItem.Switch -> TYPE_SWITCH
        is SettingItem.Slider -> TYPE_SLIDER
        is SettingItem.MousePreview -> TYPE_MOUSE
        is SettingItem.ThemePicker -> TYPE_THEME
        is SettingItem.ControlLayouts -> TYPE_CONTROLS
        is SettingItem.MicTest -> TYPE_MIC
        is SettingItem.Choice, is SettingItem.Text, is SettingItem.Action -> TYPE_VALUE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderHolder(ItemSettingHeaderBinding.inflate(inflater, parent, false))
            TYPE_SWITCH -> SwitchHolder(ItemSettingSwitchBinding.inflate(inflater, parent, false))
            TYPE_SLIDER -> SliderHolder(ItemSettingSliderBinding.inflate(inflater, parent, false))
            TYPE_MOUSE -> MousePreviewHolder(ItemSettingMousePreviewBinding.inflate(inflater, parent, false))
            TYPE_THEME -> ThemePickerHolder(ItemSettingThemePickerBinding.inflate(inflater, parent, false))
            TYPE_CONTROLS -> ControlLayoutsHolder(ItemSettingControlsBinding.inflate(inflater, parent, false))
            TYPE_MIC -> MicHolder(ItemSettingMicBinding.inflate(inflater, parent, false))
            else -> ValueHolder(ItemSettingValueBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = visibleItems[position]) {
            is SettingItem.Header -> (holder as HeaderHolder).bind(item)
            is SettingItem.Switch -> (holder as SwitchHolder).bind(item)
            is SettingItem.Slider -> (holder as SliderHolder).bind(item)
            is SettingItem.MousePreview -> (holder as MousePreviewHolder).bind()
            is SettingItem.ThemePicker -> (holder as ThemePickerHolder).bind()
            is SettingItem.ControlLayouts -> (holder as ControlLayoutsHolder).bind()
            is SettingItem.MicTest -> (holder as MicHolder).bind()
            else -> (holder as ValueHolder).bind(item)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder === mousePreview) mousePreview = null
        if (holder === micHolder) micHolder = null
    }

    /** Layouts de controles: cada um com miniatura; tocar seleciona, e o botão abre o editor. */
    private inner class ControlLayoutsHolder(private val binding: ItemSettingControlsBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind() {
            val entries = ControlsRepository.entries()
            binding.controlsList.removeAllViews()

            entries.forEach { entry ->
                val row = ItemControlLayoutRowBinding.inflate(LayoutInflater.from(context), binding.controlsList, false)
                row.controlTitle.text = entry.title
                row.controlDescription.text = entry.description
                // Sem miniatura não precisa nem ler/interpretar o arquivo de cada layout: abre mais rápido
                if (AllSettings.controlPreviews.getValue()) {
                    row.controlPreviewFrame.visibility = View.VISIBLE
                    if (com.matheustgp.brasillauncher.horizontouch.HorizonTouch.isHorizonLayout(entry.path)) row.controlPreview.setHorizon()
                    else row.controlPreview.setLayout(ControlsRepository.load(context, entry))
                } else {
                    row.controlPreviewFrame.visibility = View.GONE
                }
                row.controlRadio.isChecked = entry.path == ControlsRepository.selectedPath()
                row.controlRow.isSelected = row.controlRadio.isChecked
                row.controlRow.setOnClickListener {
                    ControlsRepository.select(entry)
                    bind() // redesenha com a nova seleção
                }
                binding.controlsList.addView(row.root)
            }

            binding.controlsEditButton.setOnClickListener {
                val selected = ControlsRepository.selectedPath()
                // O Toque Horizon tem o editor próprio (o arquivo dele na pasta é só o marcador da escolha)
                if (com.matheustgp.brasillauncher.horizontouch.HorizonTouch.isHorizonLayout(selected)) {
                    com.matheustgp.brasillauncher.horizontouch.HorizonTouchEditorActivity.open(context)
                } else {
                    ControlEditorActivity.open(context, selected.takeIf { java.io.File(it).exists() })
                }
            }
            binding.controlsNewButton.setOnClickListener { createLayout() }
            binding.controlsImportButton.setOnClickListener { onAction(SettingsCatalog.ACTION_CONTROLS_IMPORT) }
        }

        /** Pede um nome, cria um layout vazio, seleciona e abre no editor. */
        private fun createLayout() {
            EditTextDialog.Builder(context)
                .setTitle(AppStrings.get(R.string.bl_controles_novo_layout))
                .setHintText(AppStrings.get(R.string.bl_controles_nome_layout))
                .setAsRequired()
                .setConfirmListener { editText, _ ->
                    val file = com.matheustgp.brasillauncher.controls.ControlImporter.createEmpty(editText.text.toString())
                    if (file == null) {
                        editText.error = AppStrings.get(R.string.bl_controles_nome_existe)
                        return@setConfirmListener false
                    }
                    AllSettings.defaultCtrl.put(file.absolutePath).save()
                    bind()
                    ControlEditorActivity.open(context, file.absolutePath)
                    true
                }
                .showDialog()
        }
    }

    /** Bolinhas de cor: tocar em uma troca a cor de destaque do launcher inteiro na hora. */
    private inner class ThemePickerHolder(private val binding: ItemSettingThemePickerBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind() {
            val selected = ThemeManager.current()
            binding.themeName.text = AppStrings.get(R.string.bl_cor_principal_da_interface, selected.label)
            binding.themeSwatches.removeAllViews()

            val size = context.resources.getDimensionPixelSize(R.dimen._24sdp)
            val margin = context.resources.getDimensionPixelSize(R.dimen._3sdp)
            ThemeColor.entries.chunked(7).forEach { chunk ->
                val row = LinearLayout(context).apply { gravity = android.view.Gravity.START; setPadding(0, margin, 0, margin) }
                binding.themeSwatches.addView(row)
                chunk.forEach { color ->
                val swatch = View(context)
                swatch.layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(0, 0, margin * 3, 0) }
                swatch.background = GradientDrawable().apply {
                    if (color == ThemeColor.CLASSIC) {
                        // O Clássico muda também o formato dos botões: a bolinha dele é quadrada, como os botões do tema
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = margin.toFloat()
                    } else shape = GradientDrawable.OVAL
                    setColor(color.swatchFor(context))
                    if (color == ThemeColor.AMOLED) {
                        // A bolinha branca some no fundo preto e o anel de seleção branco não apareceria nela: usa cinza
                        setStroke(margin, if (color == selected) 0xFF8A8A8A.toInt() else 0xFF4A4A4A.toInt())
                    } else if (color == selected) setStroke(margin, if ((context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES) 0xFFFFFFFF.toInt() else 0xFF2B2B2B.toInt())
                }
                swatch.contentDescription = color.label
                swatch.setOnClickListener {
                    (context.findActivity())?.let { ThemeManager.select(it, color) }
                }
                row.addView(swatch)
                }
            }
        }
    }

    /** Prévia do cursor atualmente visível (para atualizar enquanto o slider de tamanho se move). */
    private var mousePreview: MousePreviewHolder? = null

    /** Redesenha a lista de layouts de controles (depois de importar um). */
    @SuppressLint("NotifyDataSetChanged")
    fun refreshControls() {
        val index = visibleItems.indexOfFirst { it is SettingItem.ControlLayouts }
        if (index >= 0) notifyItemChanged(index)
    }

    /** Recarrega a prévia do cursor (depois de escolher ou importar uma imagem). */
    fun refreshMousePreview() {
        mousePreview?.refresh()
    }

    private inner class MousePreviewHolder(private val binding: ItemSettingMousePreviewBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind() {
            mousePreview = this
            binding.mousePickButton.setOnClickListener { onAction(SettingsCatalog.ACTION_MOUSE_PICK) }
            binding.mouseImportButton.setOnClickListener { onAction(SettingsCatalog.ACTION_MOUSE_IMPORT) }
            refresh()
        }

        fun refresh() {
            binding.mousePreviewName.text = ZHTools.getCustomMouseFile()?.name ?: AppStrings.get(R.string.bl_padrao)
            update(AllSettings.mouseScale.getValue())
        }

        /** Mesma conta do jogo (Touchpad.updateMouseScale): o cursor aparece no tamanho real em pixels. */
        fun update(scale: Int) {
            val area = binding.mousePreviewArea
            if (area.width <= 0 || area.height <= 0) {
                area.post { update(scale) }
                return
            }
            val drawable = ZHTools.getCustomMouseDrawable(context) ?: return
            val dimension = ImageUtils.resizeWithRatio(
                drawable.intrinsicWidth.coerceAtLeast(1), drawable.intrinsicHeight.coerceAtLeast(1), scale
            )
            val realWidth = (dimension.width * 0.5).toInt().coerceAtLeast(1)
            val realHeight = (dimension.height * 0.5).toInt().coerceAtLeast(1)

            // Se o cursor real não couber na área da prévia, reduz só a exibição.
            val factor = minOf(1f, area.width.toFloat() / realWidth, area.height.toFloat() / realHeight)
            binding.mousePreviewImage.setImageDrawable(drawable)
            binding.mousePreviewImage.layoutParams = FrameLayout.LayoutParams(
                (realWidth * factor).toInt().coerceAtLeast(1),
                (realHeight * factor).toInt().coerceAtLeast(1),
                Gravity.CENTER
            )
            binding.mousePreviewSize.text = "$realWidth × $realHeight px"
            binding.mousePreviewHint.visibility = if (factor < 1f) View.VISIBLE else View.GONE
            binding.mousePreviewHint.text = AppStrings.get(R.string.bl_previa_reduzida_para_caber_na_area)
        }
    }

    private inner class HeaderHolder(private val binding: ItemSettingHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SettingItem.Header) {
            binding.settingHeader.text = item.title
        }
    }

    private inner class SwitchHolder(private val binding: ItemSettingSwitchBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SettingItem.Switch) {
            binding.settingTitle.text = item.title
            binding.settingSummary.text = item.summary
            binding.settingSwitch.isChecked = item.unit.getValue()
            binding.settingRow.setOnClickListener {
                val newValue = !binding.settingSwitch.isChecked
                binding.settingSwitch.isChecked = newValue
                item.unit.put(newValue).save()
                refreshVisibility()
                // A lista de layouts depende desta opção: redesenha
                if (item.unit === AllSettings.controlPreviews) notifyDataSetChanged()
                // A busca de plugins roda uma vez ao abrir o launcher: a mudança vale na próxima abertura
                if (item.unit === AllSettings.loadPlugins) {
                    Toast.makeText(binding.root.context, AppStrings.get(R.string.bl_reinicie_o_launcher_para_aplicar), Toast.LENGTH_SHORT).show()
                }
                // A fonte vale para o app todo: recria a tela para reaplicar o tema com (ou sem) a fonte
                if (item.unit === AllSettings.minecraftFont) binding.root.context.findActivity()?.let { ThemeManager.recreateWithFade(it) }
            }
        }
    }

    private inner class SliderHolder(private val binding: ItemSettingSliderBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SettingItem.Slider) {
            binding.settingTitle.text = item.title
            binding.settingSummary.text = item.summary

            val seekBar = binding.settingSeekbar
            seekBar.setOnSeekBarChangeListener(null)
            seekBar.max = item.max
            seekBar.min = item.min
            seekBar.progress = item.unit.getValue().coerceIn(item.min, item.max)
            binding.settingValue.text = valueText(seekBar.progress, item.suffix)

            seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    binding.settingValue.text = valueText(progress, item.suffix)
                    if (item.unit === AllSettings.mouseScale) mousePreview?.update(progress)
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}

                override fun onStopTrackingTouch(bar: SeekBar) {
                    item.unit.put(bar.progress).save()
                }
            })
        }

        private fun valueText(progress: Int, suffix: String) = "$progress $suffix".trim()
    }

    private inner class ValueHolder(private val binding: ItemSettingValueBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind(item: SettingItem) {
            when (item) {
                is SettingItem.Choice -> bindChoice(item)
                is SettingItem.Text -> bindText(item)
                is SettingItem.Action -> bindAction(item)
                else -> {}
            }
        }

        private fun bindChoice(item: SettingItem.Choice) {
            binding.settingTitle.text = item.title
            binding.settingSummary.text = item.summary
            fun current() = item.values.indexOf(item.unit.getValue()).takeIf { it >= 0 }
            binding.settingValue.text = current()?.let { item.entries[it] } ?: item.unit.getValue().ifBlank { item.entries.firstOrNull().orEmpty() }
            binding.settingRow.setOnClickListener {
                AlertDialog.Builder(context, R.style.CustomAlertDialogTheme)
                    .setTitle(item.title)
                    .setSingleChoiceItems(item.entries.toTypedArray(), current() ?: -1) { dialog, which ->
                        if (which != current()) {
                            item.unit.put(item.values[which]).save()
                            binding.settingValue.text = item.entries[which]
                            // Modo claro/escuro vale na hora (recria a tela com as cores do modo escolhido)
                            if (item.unit === AllSettings.launcherTheme) ThemeManager.applyDayNight()
                            // A resolução personalizada tem duas linhas (predefinição e texto): atualiza as duas
                            if (item.unit === AllSettings.customResolution) binding.root.post { notifyDataSetChanged() }
                            if (item.restartRequired) {
                                Toast.makeText(context, AppStrings.get(R.string.bl_reinicie_o_launcher_para_aplicar), Toast.LENGTH_SHORT).show()
                            }
                        }
                        dialog.dismiss()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }

        private fun bindText(item: SettingItem.Text) {
            binding.settingTitle.text = item.title
            binding.settingSummary.text = item.summary
            fun show() {
                binding.settingValue.text = item.unit.getValue().ifBlank { AppStrings.get(R.string.bl_vazio) }
            }
            show()
            binding.settingRow.setOnClickListener {
                EditTextDialog.Builder(context)
                    .setTitle(item.title)
                    .setMessage(item.summary)
                    .setEditText(item.unit.getValue())
                    .setConfirmListener { editBox, _ ->
                        editBox.filters = arrayOf(InputFilter.LengthFilter(item.maxLength))
                        item.unit.put(editBox.text.toString().take(item.maxLength)).save()
                        show()
                        true
                    }.showDialog()
            }
        }

        private fun bindAction(item: SettingItem.Action) {
            binding.settingTitle.text = item.title
            binding.settingSummary.text = item.summary
            binding.settingValue.text = item.value(binding.root.context)
            binding.settingRow.setOnClickListener { onAction(item.id) }
        }
    }


    // ---- Microfone: permissão e teste ----
    private var micHolder: MicHolder? = null
    private var micTester: MicTester? = null

    /** Relê o estado da permissão (depois do pedido ou de voltar das configurações do app). */
    fun refreshMic() {
        micHolder?.refresh()
        // A linha de notificações fica na mesma seção e muda pelo mesmo caminho (pedido ou configurações do app)
        notifyItemRangeChanged(0, itemCount, "permissions")
    }

    /** Para o teste em andamento (ao sair da tela). */
    fun stopMicTest() {
        micTester?.cancel()
    }

    private inner class MicHolder(private val binding: ItemSettingMicBinding) : RecyclerView.ViewHolder(binding.root) {
        private val context get() = binding.root.context

        fun bind() {
            micHolder = this
            binding.micPermissionButton.setOnClickListener { onAction(SettingsCatalog.ACTION_MIC_PERMISSION) }
            binding.micTestButton.setOnClickListener {
                val tester = micTester
                if (tester?.running == true) {
                    tester.cancel()
                } else if (!granted()) {
                    onAction(SettingsCatalog.ACTION_MIC_PERMISSION)
                } else {
                    micTester = MicTester(
                        onLevel = { level -> if (micHolder === this) binding.micLevel.progress = level },
                        onPhase = { phase -> if (micHolder === this) showPhase(phase) }
                    ).also { it.start() }
                }
            }
            refresh()
        }

        private fun granted() =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun refresh() {
            val granted = granted()
            binding.micStatus.text = if (granted) AppStrings.get(R.string.bl_permitido) else AppStrings.get(R.string.bl_nao_permitido_toque_em_permitir)
            binding.micPermissionButton.visibility = if (granted) View.GONE else View.VISIBLE
            if (micTester?.running != true) {
                binding.micTestPhase.text = if (granted) AppStrings.get(R.string.bl_pronto_para_testar) else AppStrings.get(R.string.bl_permita_o_microfone_para_testar)
                binding.micTestButton.text = AppStrings.get(R.string.bl_testar)
            }
        }

        private fun showPhase(phase: MicTester.Phase) {
            when (phase) {
                is MicTester.Phase.Recording -> {
                    binding.micTestPhase.text = AppStrings.get(R.string.bl_gravando_fale_alguma_coisa)
                    binding.micTestButton.text = AppStrings.get(R.string.bl_parar)
                }
                is MicTester.Phase.Playing -> binding.micTestPhase.text = AppStrings.get(R.string.bl_tocando_a_gravacao)
                is MicTester.Phase.Done -> {
                    binding.micLevel.progress = 0
                    binding.micTestPhase.text = AppStrings.get(R.string.bl_teste_concluido)
                    binding.micTestButton.text = AppStrings.get(R.string.bl_testar)
                }
                is MicTester.Phase.Error -> {
                    binding.micLevel.progress = 0
                    binding.micTestPhase.text = phase.message
                    binding.micTestButton.text = AppStrings.get(R.string.bl_testar)
                }
            }
        }
    }
    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_SWITCH = 1
        const val TYPE_SLIDER = 2
        const val TYPE_VALUE = 3
        const val TYPE_MOUSE = 4
        const val TYPE_THEME = 5
        const val TYPE_CONTROLS = 6
        const val TYPE_MIC = 7
    }
}

/** Activity que contém este Context (o contexto de uma view pode vir embrulhado). */
private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
