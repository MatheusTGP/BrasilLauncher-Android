package com.matheustgp.brasillauncher.cosmetics

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentCosmeticsBinding
import com.matheustgp.brasillauncher.databinding.ItemCosmeticCardBinding
import com.matheustgp.brasillauncher.databinding.ItemCosmeticSlotBinding

/**
 * Tela "Cosméticos": escolhe o chapéu e o pet que aparecem no jogo. A escolha vale na próxima vez que o jogo abrir.
 *
 * À esquerda fica a vitrine: o item equipado da aba aberta flutua sobre um pedestal, e embaixo fica um espaço por tipo
 * (chapéu, pet...), que também troca a aba. À direita, as abas e a grade com os itens da aba. Abas e espaços saem de
 * [Cosmetics.Slot.entries] (textos em [text]), então um tipo novo aparece sozinho.
 */
class CosmeticsFragment : Fragment(R.layout.fragment_cosmetics) {
    private var _binding: FragmentCosmeticsBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var slot = Cosmetics.Slot.HAT
    private val adapter = CardAdapter()
    private var floatAnim: ObjectAnimator? = null
    /** O que a vitrine mostra agora (para só animar a troca quando muda de verdade). */
    private var stageShown: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCosmeticsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val b = binding
        val grid = GridLayoutManager(requireContext(), 4)
        b.cosmeticsList.layoutManager = grid
        b.cosmeticsList.adapter = adapter
        // Mais colunas em telas largas: um cartão a cada ~110sdp
        b.cosmeticsList.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val cell = resources.getDimensionPixelSize(R.dimen._110sdp).coerceAtLeast(1)
            val span = (v.width / cell).coerceIn(2, 6)
            if (grid.spanCount != span) v.post { grid.spanCount = span }
        }

        buildSlots()

        floatAnim = ObjectAnimator.ofFloat(
            b.cosmeticsStageImage, View.TRANSLATION_Y, 0f, -resources.getDimension(R.dimen._6sdp)
        ).apply {
            duration = FLOAT_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        floatAnim?.start()
    }

    override fun onPause() {
        floatAnim?.cancel()
        super.onPause()
    }

    override fun onDestroyView() {
        floatAnim?.cancel()
        floatAnim = null
        stageShown = null
        super.onDestroyView()
        _binding = null
    }

    private val slotViews = LinkedHashMap<Cosmetics.Slot, Pair<TextView, ItemCosmeticSlotBinding>>()

    /** Uma aba e um espaço na vitrine para cada tipo de cosmético que tem itens no catálogo. */
    private fun buildSlots() {
        val b = binding
        val inflater = layoutInflater
        b.cosmeticsTabs.removeAllViews()
        b.cosmeticsSlots.removeAllViews()
        slotViews.clear()
        val slots = Cosmetics.Slot.entries.filter { s -> Cosmetics.catalog.any { it.slot == s } }
            .ifEmpty { Cosmetics.Slot.entries }
        if (slot !in slots) slot = slots.first()
        val gap = resources.getDimensionPixelSize(R.dimen._4sdp)
        slots.forEachIndexed { i, s ->
            val tab = inflater.inflate(R.layout.item_cosmetic_tab, b.cosmeticsTabs, false) as TextView
            tab.text = s.text.tab?.let { getString(it) } ?: s.name
            tab.setOnClickListener { selectSlot(s) }
            b.cosmeticsTabs.addView(tab)

            val tile = ItemCosmeticSlotBinding.inflate(inflater, b.cosmeticsSlots, false)
            tile.root.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = gap
            }
            tile.slotName.text = s.text.kind?.let { getString(it) } ?: s.name
            tile.root.setOnClickListener { selectSlot(s) }
            b.cosmeticsSlots.addView(tile.root)
            slotViews[s] = tab to tile
        }
    }

    private fun selectSlot(newSlot: Cosmetics.Slot) {
        if (slot == newSlot) return
        slot = newSlot
        refresh()
    }

    private fun refresh() {
        val b = _binding ?: return
        val ctx = requireContext()
        val current = Cosmetics.selected(ctx, slot)

        // Abas e espaços equipados
        slotViews.forEach { (s, views) ->
            views.first.isSelected = s == slot
            bindSlot(views.second, s, Cosmetics.selected(ctx, s), s == slot)
        }

        // Grade: "nenhum", os itens e o aviso de que vem mais
        val cards = mutableListOf<Card>(Card.Item(null, getString(R.string.bl_cosmeticos_nenhum), current == null) { choose(null) })
        Cosmetics.items(slot).forEach { item ->
            cards += Card.Item(item, getString(item.name), current?.id == item.id) { choose(item) }
        }
        cards += Card.Soon
        adapter.submit(cards)

        // Vitrine
        b.cosmeticsStageLabel.setText(R.string.bl_cosmeticos_equipado)
        // A etiqueta só aparece quando há algo equipado
        b.cosmeticsStageLabel.visibility = if (current != null) View.VISIBLE else View.INVISIBLE
        val key = "${slot.name}:${current?.id}"
        val changed = stageShown != null && stageShown != key
        stageShown = key
        if (current != null) {
            StageFit.show(b.cosmeticsStageImage, current.thumb, resources.getDimension(R.dimen._9sdp))
            b.cosmeticsStageImage.contentDescription = getString(current.name)
            b.cosmeticsStageImage.visibility = View.VISIBLE
            b.cosmeticsStageEmpty.visibility = View.GONE
            b.cosmeticsStageName.text = getString(current.name)
            if (changed) pop(b.cosmeticsStageImage)
        } else {
            b.cosmeticsStageImage.setImageDrawable(null)
            b.cosmeticsStageImage.visibility = View.INVISIBLE
            b.cosmeticsStageEmpty.visibility = View.VISIBLE
            b.cosmeticsStageName.text = slot.text.none?.let { getString(it) } ?: getString(R.string.bl_cosmeticos_nenhum)
            if (changed) pop(b.cosmeticsStageEmpty)
        }
    }

    private fun bindSlot(v: ItemCosmeticSlotBinding, s: Cosmetics.Slot, item: Cosmetics.Item?, active: Boolean) {
        v.root.isSelected = active
        val kind = s.text.kind?.let { getString(it) } ?: s.name
        if (item != null) {
            v.slotThumb.setImageResource(item.thumb)
            v.slotThumb.alpha = 1f
            v.root.contentDescription = "$kind: ${getString(item.name)}"
        } else {
            v.slotThumb.setImageResource(R.drawable.ic_cosmetics_none)
            v.slotThumb.alpha = 0.35f
            v.root.contentDescription = s.text.none?.let { getString(it) } ?: kind
        }
    }

    /** Pequeno "pulo" ao trocar o item da vitrine. */
    private fun pop(view: View) {
        view.scaleX = 0.75f
        view.scaleY = 0.75f
        view.alpha = 0f
        view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320).setInterpolator(OvershootInterpolator(2f)).start()
    }

    private fun choose(item: Cosmetics.Item?) {
        Cosmetics.select(requireContext(), slot, item)
        refresh()
    }

    private sealed class Card {
        class Item(val item: Cosmetics.Item?, val label: String, val selected: Boolean, val onClick: () -> Unit) : Card()
        object Soon : Card()
    }

    private class CardAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var cards: List<Card> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Card>) {
            cards = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = cards.size

        override fun getItemViewType(position: Int) = if (cards[position] is Card.Soon) TYPE_SOON else TYPE_ITEM

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_SOON) {
                object : RecyclerView.ViewHolder(inflater.inflate(R.layout.item_cosmetic_soon, parent, false)) {}
            } else {
                ItemHolder(ItemCosmeticCardBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val card = cards[position]
            if (holder is ItemHolder && card is Card.Item) holder.bind(card)
        }

        class ItemHolder(private val b: ItemCosmeticCardBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(card: Card.Item) {
                if (card.item != null) {
                    b.cosmeticThumb.setImageResource(card.item.thumb)
                    b.cosmeticThumb.alpha = 1f
                    pad(R.dimen._6sdp)
                } else {
                    // "Nenhum": o ícone fica menor e apagado
                    b.cosmeticThumb.setImageResource(R.drawable.ic_cosmetics_none)
                    b.cosmeticThumb.alpha = 0.35f
                    pad(R.dimen._20sdp)
                }
                b.cosmeticLabel.text = card.label
                b.cosmeticCheck.visibility = if (card.selected) View.VISIBLE else View.GONE
                b.root.isSelected = card.selected
                b.root.contentDescription = card.label
                b.root.setOnClickListener { card.onClick() }
            }

            private fun pad(dimen: Int) {
                val p = b.root.resources.getDimensionPixelSize(dimen)
                b.cosmeticThumb.setPadding(p, p, p, p)
            }
        }

        companion object {
            const val TYPE_ITEM = 0
            const val TYPE_SOON = 1
        }
    }

    private companion object {
        const val FLOAT_MS = 1600L
    }
}
