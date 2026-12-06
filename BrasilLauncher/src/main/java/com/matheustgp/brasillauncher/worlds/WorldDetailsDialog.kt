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

package com.matheustgp.brasillauncher.worlds

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.DialogWorldDetailsBinding
import com.matheustgp.brasillauncher.feature.version.Version
import com.matheustgp.brasillauncher.ui.view.PopupOpacity
import com.matheustgp.brasillauncher.utils.AppStrings
import com.matheustgp.worldmanager.WorldSummary
import com.matheustgp.worldmanager.world.AdvancementCatalog
import com.matheustgp.worldmanager.world.AdvancementReader
import com.matheustgp.worldmanager.world.AdvancementView
import com.matheustgp.worldmanager.world.AdvancementViews
import com.matheustgp.worldmanager.world.Frame
import com.matheustgp.worldmanager.world.DayPhase
import com.matheustgp.worldmanager.world.Difficulty
import com.matheustgp.worldmanager.world.WorldSettings
import com.matheustgp.worldmanager.world.WorldSettingsReader
import com.matheustgp.worldmanager.items.ItemIcons
import com.matheustgp.worldmanager.items.ItemNames
import com.matheustgp.worldmanager.items.ModAssets
import com.matheustgp.worldmanager.world.Dimension
import com.matheustgp.worldmanager.world.GameMode
import com.matheustgp.worldmanager.world.Location
import com.matheustgp.worldmanager.world.ItemStack
import com.matheustgp.worldmanager.world.PlayerData
import com.matheustgp.worldmanager.world.PlayerReader
import com.matheustgp.worldmanager.items.Prettify
import com.matheustgp.worldmanager.items.Translations
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Detalhes de um mundo, em três abas: Inventário (jogador, com ícones e nomes dos itens), Mundo (dificuldade, hora do dia, clima,
 * regras e pacotes de dados) e Conquistas (só as já conquistadas, num painel parecido com o do jogo).
 * Toda a leitura é feita pelo módulo WorldManager, em segundo plano; aqui só se desenha o resultado.
 */
class WorldDetailsDialog(
    context: Context,
    private val instanceName: String,
    private val world: WorldSummary,
    private val version: Version,
    private val startTab: Tab
) : Dialog(context, R.style.CustomDialogStyle) {
    enum class Tab { PLAYER, WORLD, ADVANCEMENTS }

    /** Tudo o que as abas precisam, lido de uma vez em segundo plano. */
    private class Data(
        val player: PlayerData?,
        val settings: WorldSettings?,
        val views: List<AdvancementView>?,
        val catalog: AdvancementCatalog,
        val names: ItemNames,
        val icons: Map<String, Bitmap>
    )

    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "world-details").apply { isDaemon = true } }
    private lateinit var binding: DialogWorldDetailsBinding
    private var data: Data? = null
    private var tab = startTab
    private var advTab: String? = null
    private val density get() = context.resources.displayMetrics.density
    private val textColor get() = ContextCompat.getColor(context, R.color.black_or_white)
    private val accent: Int
        get() = TypedValue().let { tv -> context.theme.resolveAttribute(R.attr.themeAccent, tv, true); tv.data }

    private fun dp(v: Float) = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogWorldDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = context.resources.displayMetrics
            setLayout((dm.widthPixels * 0.9f).toInt().coerceAtMost((dm.heightPixels * 1.4f).toInt()), (dm.heightPixels * 0.94f).toInt())
        }
        PopupOpacity.apply(binding.root)
        binding.detailsTitle.text = world.displayName
        binding.detailsSubtitle.text = instanceName
        binding.detailsClose.setOnClickListener { dismiss() }
        world.icon?.let { Glide.with(binding.detailsIcon).load(it).signature(com.bumptech.glide.signature.ObjectKey(it.lastModified())).override(128).into(binding.detailsIcon) }
            ?: binding.detailsIcon.setImageResource(R.drawable.ic_old_grass_block)
        binding.tabPlayer.setOnClickListener { select(Tab.PLAYER) }
        binding.tabWorld.setOnClickListener { select(Tab.WORLD) }
        binding.tabAdvancements.setOnClickListener { select(Tab.ADVANCEMENTS) }
        refreshTabs()
        worker.execute { loadData() }
    }

    override fun dismiss() {
        worker.shutdownNow()
        super.dismiss()
    }

    // ---------------------------------------------------------------- leitura (segundo plano)

    private fun loadData() {
        val ctx = WorldContext(version)
        var translations = runCatching { ctx.translations() }.getOrDefault(Translations.EMPTY)
        val player = runCatching { PlayerReader.read(world.folder) }.getOrNull()
        // Itens de mods: textura e nome vêm dos jars da pasta mods (só abertos se o jogador tem item de mod)
        val modIds = (player?.inventory.orEmpty() + player?.enderItems.orEmpty()).filter { it.id.contains(':') }.map { it.id.substringBefore(':') }.filter { it != "minecraft" && it != "legacy" }.toSet()
        val mods = if (modIds.isNotEmpty()) ModAssets(ctx.modJars()) else null
        if (mods != null) translations += runCatching { mods.translations(Locale.getDefault().toLanguageTag(), modIds) }.getOrDefault(Translations.EMPTY)
        val names = ItemNames(translations)
        val settings = runCatching { WorldSettingsReader.read(File(world.folder, "level.dat")) }.getOrNull()
        val report = runCatching { AdvancementReader.read(world.folder) }.getOrNull()
        val jar = ctx.jar
        val icons = HashMap<String, Bitmap>()
        var catalog = AdvancementCatalog.EMPTY
        var views: List<AdvancementView>? = null
        val iconSource = if (jar != null || mods != null) ItemIcons(jar ?: File(""), mods) else null
        try {
            if (iconSource != null && iconSource.isAvailable && report != null && !report.legacy) catalog = AdvancementCatalog.fromJar(iconSource)
            views = report?.let { AdvancementViews.achieved(it, catalog, translations) }
            // Ícones: itens do jogador (inventário e baú do Ender) e das conquistas feitas
            if (iconSource != null) {
                fun load(id: String?, damage: Int) {
                    if (id == null) return
                    val key = iconKey(id, damage)
                    if (key in icons) return
                    val bytes = iconSource.iconPng(id, damage) ?: return
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { icons[key] = it }
                }
                player?.inventory?.forEach { load(it.id, it.damage) }
                player?.enderItems?.forEach { load(it.id, it.damage) }
                views?.forEach { load(it.iconItem, 0) }
            }
        } finally {
            iconSource?.close()
            mods?.close()
        }
        val result = Data(player, settings, views, catalog, names, icons)
        ui.post {
            if (!isShowing) return@post
            data = result
            binding.detailsLoading.visibility = View.GONE
            render()
        }
    }

    private fun iconKey(id: String, damage: Int) = "$id#$damage"

    // ---------------------------------------------------------------- abas

    private fun select(t: Tab) {
        if (t == tab) return
        tab = t
        refreshTabs()
        render()
    }

    private fun refreshTabs() {
        for ((view, t) in listOf(binding.tabPlayer to Tab.PLAYER, binding.tabWorld to Tab.WORLD, binding.tabAdvancements to Tab.ADVANCEMENTS)) {
            view.alpha = if (t == tab) 1f else 0.6f
            view.isSelected = t == tab
        }
    }

    private fun render() {
        val d = data ?: return
        val content = binding.detailsContent
        content.removeAllViews()
        binding.detailsScroll.scrollTo(0, 0)
        when (tab) {
            Tab.PLAYER -> renderPlayer(content, d)
            Tab.WORLD -> renderWorld(content, d)
            Tab.ADVANCEMENTS -> renderAdvancements(content, d)
        }
    }

    // ---------------------------------------------------------------- pequenos blocos de interface

    private fun text(s: CharSequence, sizeSp: Float = 11f, bold: Boolean = false, alpha: Float = 1f, color: Int = textColor): TextView =
        TextView(context).apply {
            text = s
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            this.alpha = alpha
        }

    private fun section(parent: LinearLayout, title: String, trailing: String? = null) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(12f), dp(2f), dp(4f))
        }
        row.addView(text(title, 12f, bold = true, color = accent), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) row.addView(text(trailing, 10f, alpha = 0.7f))
        parent.addView(row)
    }

    private fun card(parent: LinearLayout): LinearLayout {
        val c = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_game_card)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return c
    }

    private fun row(parent: LinearLayout, label: String, value: String, highlight: Boolean = false) {
        val r = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3f), 0, dp(3f))
        }
        r.addView(text(label, 11f, alpha = 0.7f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(text(value, 11f, bold = true, color = if (highlight) accent else textColor).apply { gravity = Gravity.END; maxLines = 3 },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        parent.addView(r)
    }

    private fun bar(parent: LinearLayout, value: Float, max: Float, color: Int) {
        val p = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            this.max = 1000
            progress = if (max > 0f) (value / max * 1000f).toInt().coerceIn(0, 1000) else 0
            progressTintList = android.content.res.ColorStateList.valueOf(color)
        }
        parent.addView(p, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5f)).apply { bottomMargin = dp(4f) })
    }

    private fun empty(parent: LinearLayout, message: String) {
        parent.addView(text(message, 11f, alpha = 0.7f).apply { gravity = Gravity.CENTER; setPadding(dp(16f), dp(40f), dp(16f), dp(16f)) })
    }

    private fun fmt(v: Float?): String = v?.let { if (it == Math.floor(it.toDouble()).toFloat()) it.toInt().toString() else "%.1f".format(it) } ?: "?"

    private fun dimensionName(d: Dimension): String = when (d) {
        Dimension.Nether -> AppStrings.get(R.string.bl_dim_nether)
        Dimension.End -> AppStrings.get(R.string.bl_dim_end)
        Dimension.Overworld -> AppStrings.get(R.string.bl_dim_superficie)
        else -> d.toString()
    }

    private fun locationText(l: Location) = "${l.blockX}, ${l.blockY}, ${l.blockZ} (${dimensionName(l.dimension)})"

    private fun modeName(mode: GameMode): String = AppStrings.get(
        when (mode) {
            GameMode.SURVIVAL -> R.string.bl_modo_sobrevivencia
            GameMode.CREATIVE -> R.string.bl_modo_criativo
            GameMode.ADVENTURE -> R.string.bl_modo_aventura
            GameMode.SPECTATOR -> R.string.bl_modo_espectador
            GameMode.UNKNOWN -> R.string.bl_modo_desconhecido
        }
    )

    // ---------------------------------------------------------------- aba Inventário

    /** Célula quadrada de inventário. */
    private class SquareFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    private fun renderPlayer(content: LinearLayout, d: Data) {
        val p = d.player
        if (p == null) {
            empty(content, AppStrings.get(R.string.bl_sem_dados_jogador))
            return
        }
        // Detalhe do item tocado (fica no alto, onde se vê sem rolar)
        val detail = card(content)
        val detailTitle = text(AppStrings.get(R.string.bl_toque_para_ver_item), 11f, alpha = 0.75f)
        val detailBody = text("", 10f, alpha = 0.8f).apply { visibility = View.GONE }
        detail.addView(detailTitle)
        detail.addView(detailBody)
        val onItem: (ItemStack) -> Unit = { item ->
            detailTitle.alpha = 1f
            detailTitle.setTypeface(null, Typeface.BOLD)
            detailTitle.text = item.customName ?: d.names.nameOf(item.id, item.damage)
            val lines = ArrayList<String>()
            lines += item.id
            lines += AppStrings.get(R.string.bl_quantidade_item, item.count.toString())
            if (item.damage > 0) lines += AppStrings.get(R.string.bl_desgaste_item, item.damage.toString())
            if (item.enchantments.isNotEmpty()) {
                lines += AppStrings.get(R.string.bl_encantamentos) + ": " +
                    item.enchantments.joinToString(", ") { "${Prettify.name(it.id.substringAfter(':'))} ${it.level}" }
            }
            lines += item.lore
            detailBody.text = lines.joinToString("\n")
            detailBody.visibility = View.VISIBLE
        }

        // Estado do jogador
        section(content, AppStrings.get(R.string.bl_jogador))
        val st = card(content)
        val mode = if (p.gameMode == GameMode.UNKNOWN) world.info?.gameMode ?: GameMode.UNKNOWN else p.gameMode
        row(st, AppStrings.get(R.string.bl_modo_de_jogo), modeName(mode))
        p.health?.let { row(st, AppStrings.get(R.string.bl_vida), "${fmt(it)} / ${fmt(p.maxHealth ?: 20f)}"); bar(st, it, p.maxHealth ?: 20f, 0xFFE53935.toInt()) }
        p.food?.let { row(st, AppStrings.get(R.string.bl_fome), "$it / 20"); bar(st, it.toFloat(), 20f, 0xFFB8741A.toInt()) }
        p.xpLevel?.let {
            row(st, AppStrings.get(R.string.bl_experiencia), AppStrings.get(R.string.bl_nivel_xp, it.toString()))
            bar(st, p.xpProgress ?: 0f, 1f, 0xFF7CB342.toInt())
        }
        p.location?.let { row(st, AppStrings.get(R.string.bl_posicao), locationText(it)) }
        p.spawn?.let { row(st, AppStrings.get(R.string.bl_reaparecimento), locationText(it)) }
        p.lastDeath?.let { row(st, AppStrings.get(R.string.bl_ultima_morte), locationText(it), highlight = true) }

        // Armadura e mão secundária (capacete em cima, como no jogo)
        section(content, AppStrings.get(R.string.bl_armadura), AppStrings.get(R.string.bl_mao_secundaria))
        val eq = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val armor = p.armor()
        for (slot in intArrayOf(103, 102, 101, 100)) eq.addView(cell(armor[slot], p.selectedSlot == null, d, onItem, false), cellParams())
        eq.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        eq.addView(cell(p.offhand, false, d, onItem, false), cellParams())
        content.addView(eq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Mochila 3x9 e barra de atalhos
        section(content, AppStrings.get(R.string.bl_inventario))
        val bySlot = p.inventory.associateBy { it.slot }
        content.addView(grid((9..35).map { bySlot[it] }, d, onItem, null))
        content.addView(View(context), LinearLayout.LayoutParams(1, dp(6f)))
        content.addView(grid((0..8).map { bySlot[it] }, d, onItem, p.selectedSlot))

        // Baú do Ender
        if (p.enderItems.isNotEmpty()) {
            section(content, AppStrings.get(R.string.bl_bau_do_ender), p.enderItems.size.toString())
            val ender = p.enderItems.associateBy { it.slot }
            content.addView(grid((0..26).map { ender[it] }, d, onItem, null))
        }
    }

    private companion object { const val CELL = 44f }

    private fun cellParams() = LinearLayout.LayoutParams(dp(CELL), dp(CELL)).apply { marginEnd = dp(4f) }

    private fun grid(items: List<ItemStack?>, d: Data, onItem: (ItemStack) -> Unit, selected: Int?): GridLayout {
        val g = GridLayout(context).apply { columnCount = 9 }
        items.forEachIndexed { i, item ->
            val lp = GridLayout.LayoutParams(GridLayout.spec(i / 9), GridLayout.spec(i % 9)).apply {
                width = dp(CELL)
                height = dp(CELL)
                setMargins(dp(1.5f), dp(1.5f), dp(1.5f), dp(1.5f))
            }
            g.addView(cell(item, false, d, onItem, selected == i), lp)
        }
        return g
    }

    private fun cell(item: ItemStack?, unused: Boolean, d: Data, onItem: (ItemStack) -> Unit, selected: Boolean): View {
        val frame = SquareFrame(context)
        frame.background = GradientDrawable().apply {
            cornerRadius = dp(4f).toFloat()
            setColor(0x66000000)
            setStroke(if (selected) dp(2f) else dp(1f), if (selected) accent else 0x33FFFFFF)
        }
        if (item == null) return frame
        val bmp = d.icons[iconKey(item.id, item.damage)]
        if (bmp != null) {
            val img = ImageView(context).apply {
                // Sem suavização: as texturas são pixel art
                setImageDrawable(BitmapDrawable(context.resources, bmp).apply { isFilterBitmap = false })
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            }
            frame.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            // Sem textura (jar ausente ou item sem imagem): iniciais do nome
            frame.addView(text(d.names.nameOf(item.id, item.damage).take(2), 11f, bold = true, alpha = 0.8f, color = 0xFFFFFFFF.toInt()).apply { gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        if (item.count > 1) {
            frame.addView(text(item.count.toString(), 9f, bold = true, color = 0xFFFFFFFF.toInt()).apply {
                setShadowLayer(2f, 1f, 1f, 0xFF000000.toInt())
                setPadding(0, 0, dp(3f), dp(1f))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
        }
        if (item.enchantments.isNotEmpty()) {
            // Brilho roxo nos itens encantados
            frame.foreground = GradientDrawable().apply { cornerRadius = dp(4f).toFloat(); setColor(0x22B050FF) }
        }
        frame.setOnClickListener { onItem(item) }
        return frame
    }

    // ---------------------------------------------------------------- aba Mundo

    private fun renderWorld(content: LinearLayout, d: Data) {
        val s = d.settings
        if (s == null) {
            empty(content, AppStrings.get(R.string.bl_mundo_ilegivel))
            return
        }
        val info = card(content)
        val diff = when (s.difficulty) {
            Difficulty.PEACEFUL -> R.string.bl_dif_pacifico
            Difficulty.EASY -> R.string.bl_dif_facil
            Difficulty.NORMAL -> R.string.bl_dif_normal
            Difficulty.HARD -> R.string.bl_dif_dificil
            Difficulty.UNKNOWN -> R.string.bl_dif_desconhecida
        }.let { AppStrings.get(it) }
        row(info, AppStrings.get(R.string.bl_dificuldade), if (s.difficultyLocked == true) AppStrings.get(R.string.bl_dificuldade_travada, diff) else diff)
        if (s.hardcore) row(info, AppStrings.get(R.string.bl_modo_de_jogo), AppStrings.get(R.string.bl_hardcore), highlight = true)
        else world.info?.gameMode?.let { row(info, AppStrings.get(R.string.bl_modo_de_jogo), modeName(it)) }
        s.allowCommands?.let { row(info, AppStrings.get(R.string.bl_comandos_permitidos), AppStrings.get(if (it) R.string.bl_sim else R.string.bl_nao)) }
        s.clock?.let { c ->
            val phase = AppStrings.get(
                when (c.phase) {
                    DayPhase.DAY -> R.string.bl_fase_dia
                    DayPhase.SUNSET -> R.string.bl_fase_por_do_sol
                    DayPhase.NIGHT -> R.string.bl_fase_noite
                    DayPhase.SUNRISE -> R.string.bl_fase_amanhecer
                }
            )
            row(info, AppStrings.get(R.string.bl_hora_do_dia), "${AppStrings.get(R.string.bl_dia_n, c.dayNumber.toString())} · ${c.format()} · $phase")
        }
        row(
            info, AppStrings.get(R.string.bl_clima),
            AppStrings.get(if (s.thundering) R.string.bl_clima_tempestade else if (s.raining) R.string.bl_clima_chuva else R.string.bl_clima_limpo)
        )
        s.gameTimeTicks?.let {
            val minutes = it / 20 / 60
            row(info, AppStrings.get(R.string.bl_tempo_de_jogo), AppStrings.get(R.string.bl_duracao_h_min, (minutes / 60).toString(), (minutes % 60).toString()))
        }
        world.info?.spawn?.let { row(info, AppStrings.get(R.string.bl_reaparecimento), locationText(it)) }
        d.player?.lastDeath?.let { row(info, AppStrings.get(R.string.bl_ultima_morte), locationText(it), highlight = true) }

        if (s.gameRules.isNotEmpty()) {
            val changed = s.gameRules.count { !it.isDefault }
            section(content, AppStrings.get(R.string.bl_regras_do_jogo), if (changed > 0) AppStrings.get(R.string.bl_regras_alteradas, changed.toString()) else null)
            val rules = card(content)
            // As alteradas primeiro e destacadas
            for (r in s.gameRules.sortedBy { it.isDefault }) {
                val shown = when (r.value) {
                    "true" -> AppStrings.get(R.string.bl_sim)
                    "false" -> AppStrings.get(R.string.bl_nao)
                    else -> r.value
                }
                row(rules, r.name, shown, highlight = !r.isDefault)
            }
        }
        val packs = s.enabledDataPacks
        if (packs.isNotEmpty()) {
            section(content, AppStrings.get(R.string.bl_pacotes_de_dados), packs.size.toString())
            val c = card(content)
            packs.forEach { c.addView(text(Prettify.name(it.removePrefix("file/")), 11f).apply { setPadding(0, dp(2f), 0, dp(2f)) }) }
        }
    }

    // ---------------------------------------------------------------- aba Conquistas

    private val tabOrder = listOf("story", "nether", "end", "adventure", "husbandry", "achievement")

    private fun tabTitle(tab: String): String = when (tab) {
        "story" -> AppStrings.get(R.string.bl_aba_story)
        "nether" -> AppStrings.get(R.string.bl_aba_nether)
        "end" -> AppStrings.get(R.string.bl_aba_end)
        "adventure" -> AppStrings.get(R.string.bl_aba_adventure)
        "husbandry" -> AppStrings.get(R.string.bl_aba_husbandry)
        "achievement" -> AppStrings.get(R.string.bl_aba_achievement)
        else -> Prettify.name(tab)
    }

    private fun renderAdvancements(content: LinearLayout, d: Data) {
        val views = d.views
        if (views == null) {
            empty(content, AppStrings.get(R.string.bl_sem_dados_conquistas))
            return
        }
        if (views.isEmpty()) {
            empty(content, AppStrings.get(R.string.bl_nenhuma_conquista))
            return
        }
        val tabs = views.map { it.tab }.distinct().sortedWith(compareBy({ tabOrder.indexOf(it).let { i -> if (i < 0) 99 else i } }, { it }))
        val current = advTab?.takeIf { it in tabs } ?: tabs.first()
        advTab = current
        content.addView(text(AppStrings.get(R.string.bl_conquistas_feitas, views.size.toString()), 11f, bold = true, color = accent).apply { setPadding(dp(2f), 0, 0, dp(6f)) })

        // Abas das categorias, com "feitas de total" quando o jar traz as definições
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (t in tabs) {
            val done = views.count { it.tab == t }
            val total = d.catalog.totalInTab(t)
            val label = tabTitle(t) + "  " + if (total > 0) AppStrings.get(R.string.bl_x_de_y, done.toString(), total.toString()) else done.toString()
            chips.addView(text(label, 10f, bold = true).apply {
                setBackgroundResource(R.drawable.bg_game_tile)
                setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
                alpha = if (t == current) 1f else 0.6f
                setOnClickListener { advTab = t; render() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4f) })
        }
        content.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(chips) })

        val list = views.filter { it.tab == current }.sortedWith(compareByDescending<AdvancementView> { it.completedAt ?: "" }.thenBy { it.title })
        for (v in list) content.addView(advancementCard(v, d))
    }

    /** Linha de conquista no estilo do jogo: moldura do ícone muda conforme o tipo (tarefa, meta, desafio). */
    private fun advancementCard(v: AdvancementView, d: Data): View {
        val (border, titleColor) = when (v.frame) {
            Frame.TASK -> 0xFFD9C48A.toInt() to 0xFFFFFFFF.toInt()
            Frame.GOAL -> 0xFF8FC7F2.toInt() to 0xFFFFE08A.toInt()
            Frame.CHALLENGE -> 0xFFB968E8.toInt() to 0xFFE0A8FF.toInt()
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(6f).toFloat(); setColor(0xCC1B1B1B.toInt()); setStroke(dp(1f), 0x44FFFFFF) }
            setPadding(dp(8f), dp(8f), dp(10f), dp(8f))
        }
        val frame = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                // Metas são arredondadas e desafios têm cantos "cortados" (aqui, mais arredondados e com borda grossa)
                cornerRadius = when (v.frame) { Frame.TASK -> dp(2f); Frame.GOAL -> dp(16f); Frame.CHALLENGE -> dp(8f) }.toFloat()
                setColor(0xFF3A3A3A.toInt())
                setStroke(if (v.frame == Frame.CHALLENGE) dp(3f) else dp(2f), border)
            }
        }
        val bmp = v.iconItem?.let { d.icons[iconKey(it, 0)] }
        if (bmp != null) {
            frame.addView(ImageView(context).apply {
                setImageDrawable(BitmapDrawable(context.resources, bmp).apply { isFilterBitmap = false })
                setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            frame.addView(text(v.title.take(1).uppercase(), 14f, bold = true, color = border).apply { gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        row.addView(frame, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(v.title, 12f, bold = true, color = titleColor))
        if (v.description.isNotBlank()) col.addView(text(v.description, 10f, color = 0xFFBDBDBD.toInt()))
        v.completedAt?.takeIf { it.length >= 10 }?.let {
            col.addView(text(AppStrings.get(R.string.bl_conquistada_em, it.take(16)), 9f, color = 0xFF8A8A8A.toInt()))
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10f) })
        row.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) }
        return row
    }
}
