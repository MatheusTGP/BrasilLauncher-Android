package com.matheustgp.brasillauncher.cosmetics

import androidx.annotation.StringRes
import com.matheustgp.brasillauncher.R

/**
 * Textos de cada espaço de cosmético na tela (aba, nome curto e "sem nada"). A tela monta as abas e os espaços a
 * partir de [Cosmetics.Slot.entries], então um espaço novo só precisa de uma linha aqui (e das strings).
 * Espaço sem linha aqui aparece com o nome do enum, para não quebrar a tela.
 */
data class SlotText(@StringRes val tab: Int?, @StringRes val kind: Int?, @StringRes val none: Int?)

@Suppress("REDUNDANT_ELSE_IN_WHEN")
val Cosmetics.Slot.text: SlotText
    get() = when (this) {
        Cosmetics.Slot.HAT -> SlotText(R.string.bl_cosmeticos_chapeus, R.string.bl_cosmeticos_tipo_chapeu, R.string.bl_cosmeticos_sem_chapeu)
        Cosmetics.Slot.FACE -> SlotText(R.string.bl_cosmeticos_rostos, R.string.bl_cosmeticos_tipo_rosto, R.string.bl_cosmeticos_sem_rosto)
        Cosmetics.Slot.BACK -> SlotText(R.string.bl_cosmeticos_costas, R.string.bl_cosmeticos_tipo_costas, R.string.bl_cosmeticos_sem_costas)
        Cosmetics.Slot.WRIST -> SlotText(R.string.bl_cosmeticos_pulsos, R.string.bl_cosmeticos_tipo_pulso, R.string.bl_cosmeticos_sem_pulso)
        Cosmetics.Slot.PET -> SlotText(R.string.bl_cosmeticos_pets, R.string.bl_cosmeticos_tipo_pet, R.string.bl_cosmeticos_sem_pet)
        else -> SlotText(null, null, null)
    }

