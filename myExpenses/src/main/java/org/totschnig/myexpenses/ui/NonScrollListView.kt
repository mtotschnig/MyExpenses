package org.totschnig.myexpenses.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.ListView

// https://stackoverflow.com/a/24629341/1199911
class NonScrollListView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ListView(context, attrs, defStyleAttr) {

    public override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val heightmeasurespecCustom = MeasureSpec.makeMeasureSpec(
            Int.MAX_VALUE shr 2,
            MeasureSpec.AT_MOST
        )
        super.onMeasure(widthMeasureSpec, heightmeasurespecCustom)
        val params = layoutParams
        params.height = measuredHeight
    }
}
