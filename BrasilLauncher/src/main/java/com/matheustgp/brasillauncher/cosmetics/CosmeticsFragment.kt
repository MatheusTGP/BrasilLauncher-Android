package com.matheustgp.brasillauncher.cosmetics

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentCosmeticsBinding
import com.matheustgp.brasillauncher.databinding.ItemSkinCardBinding

/** Tela "Cosméticos": escolhe o chapéu e o pet que aparecem no jogo. A escolha vale na próxima vez que o jogo abrir. */
class CosmeticsFragment : Fragment(R.layout.fragment_cosmetics) {
    private var _binding: FragmentCosmeticsBinding? = null
    private val binding get() = requireNotNull(_binding)
    private var slot = Cosmetics.Slot.HAT
    private val adapter = CardAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCosmeticsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.cosmeticsList.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.cosmeticsList.adapter = adapter
        binding.cosmeticsTabs.addTab(binding.cosmeticsTabs.newTab().setText(R.string.bl_cosmeticos_chapeus))
        binding.cosmeticsTabs.addTab(binding.cosmeticsTabs.newTab().setText(R.string.bl_cosmeticos_pets))
        binding.cosmeticsTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                slot = if (tab.position == 1) Cosmetics.Slot.PET else Cosmetics.Slot.HAT
                refresh()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refresh() {
        val b = _binding ?: return
        val ctx = requireContext()
        val current = Cosmetics.selected(ctx, slot)
        val cards = mutableListOf(Card(null, getString(R.string.bl_cosmeticos_nenhum), current == null) { choose(null) })
        Cosmetics.items(slot).forEach { item ->
            cards += Card(item, getString(item.name), current?.id == item.id) { choose(item) }
        }
        adapter.submit(cards)

        val hat = Cosmetics.selected(ctx, Cosmetics.Slot.HAT)
        val pet = Cosmetics.selected(ctx, Cosmetics.Slot.PET)
        if (hat != null) b.cosmeticsPreviewHat.setImageResource(hat.thumb) else b.cosmeticsPreviewHat.setImageDrawable(null)
        if (pet != null) b.cosmeticsPreviewPet.setImageResource(pet.thumb) else b.cosmeticsPreviewPet.setImageDrawable(null)
        b.cosmeticsPreviewHatName.text = hat?.let { getString(it.name) } ?: getString(R.string.bl_cosmeticos_sem_chapeu)
        b.cosmeticsPreviewPetName.text = pet?.let { getString(it.name) } ?: getString(R.string.bl_cosmeticos_sem_pet)
    }

    private fun choose(item: Cosmetics.Item?) {
        Cosmetics.select(requireContext(), slot, item)
        refresh()
    }

    private class Card(val item: Cosmetics.Item?, val label: String, val selected: Boolean, val onClick: () -> Unit)

    private class CardAdapter : RecyclerView.Adapter<CardAdapter.ViewHolder>() {
        private var cards: List<Card> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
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
                if (card.item != null) b.skinThumb.setImageResource(card.item.thumb) else b.skinThumb.setImageDrawable(null)
                b.skinThumbText.text = if (card.item == null) card.label else ""
                b.skinThumbText.visibility = if (card.item == null) View.VISIBLE else View.GONE
                b.skinLabel.text = card.label
                b.skinActive.visibility = if (card.selected) View.VISIBLE else View.GONE
                b.root.isSelected = card.selected
                b.root.setOnClickListener { card.onClick() }
            }
        }
    }
}
