package com.matheustgp.brasillauncher.ui.view

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/** RecyclerView que cresce com o conteúdo até [maxHeightPx] e rola daí em diante (o RecyclerView não tem `maxHeight`). */
class MaxHeightRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {
    /** Altura máxima em pixels; 0 = sem limite. */
    var maxHeightPx: Int = 0
        set(value) {
            field = value
            requestLayout()
        }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val capped = if (maxHeightPx > 0) View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST) else heightSpec
        super.onMeasure(widthSpec, capped)
    }
}
