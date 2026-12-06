package com.matheustgp.brasillauncher.ui.fragments

import com.matheustgp.brasillauncher.utils.AppStrings
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.ui.fragments.AboutInfo
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.FragmentBrasilAboutBinding
import com.matheustgp.brasillauncher.databinding.ItemAboutCreditBinding
import com.matheustgp.brasillauncher.utils.ZHTools

/** Tela Sobre: criador, informações do app, créditos/licenças e doação. */
class AboutFragment : Fragment(R.layout.fragment_brasil_about) {
    private var _binding: FragmentBrasilAboutBinding? = null
    private val binding get() = requireNotNull(_binding)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBrasilAboutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val activity = requireActivity()

        binding.aboutCreatorName.text = AboutInfo.CREATOR_NAME
        binding.aboutCreatorRole.text = AboutInfo.CREATOR_ROLE
        binding.aboutAvatar.text = AboutInfo.CREATOR_NAME.first().toString()

        binding.aboutRowVersion.infoLabel.text = AppStrings.get(R.string.bl_versao)
        binding.aboutRowVersion.infoValue.text = ZHTools.getVersionName()
        binding.aboutRowLicense.infoLabel.text = AppStrings.get(R.string.bl_licenca)
        binding.aboutRowLicense.infoValue.text = "GPL v3"
        binding.aboutRowBase.infoLabel.text = AppStrings.get(R.string.bl_baseado_em)
        binding.aboutRowBase.infoValue.text = "ZalithLauncher / PojavLauncher"

        binding.aboutDonateButton.setOnClickListener {
            if (AboutInfo.DONATE_URL.isBlank()) {
                Toast.makeText(activity, AppStrings.get(R.string.bl_o_link_de_doacao_ainda_sera), Toast.LENGTH_SHORT).show()
            } else {
                ZHTools.openLink(activity, AboutInfo.DONATE_URL)
            }
        }
        binding.aboutYoutubeButton.setOnClickListener { ZHTools.openLink(activity, AboutInfo.YOUTUBE_URL) }
        binding.aboutGplButton.setOnClickListener { ZHTools.openLink(activity, AboutInfo.GPL3_URL) }

        binding.aboutCredits.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = CreditsAdapter { ZHTools.openLink(activity, it.url) }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class CreditsAdapter(
        private val onClick: (AboutInfo.Credit) -> Unit
    ) : RecyclerView.Adapter<CreditsAdapter.ViewHolder>() {
        override fun getItemCount() = AboutInfo.CREDITS.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
            ItemAboutCreditBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val credit = AboutInfo.CREDITS[position]
            holder.binding.creditName.text = credit.name
            holder.binding.creditUrl.text = credit.url
            holder.binding.creditLicense.text = credit.license
            holder.itemView.setOnClickListener { onClick(credit) }
        }

        class ViewHolder(val binding: ItemAboutCreditBinding) : RecyclerView.ViewHolder(binding.root)
    }
}
