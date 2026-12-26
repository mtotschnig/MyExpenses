package org.totschnig.myexpenses.viewmodel.data

import android.content.res.Resources

data class IconCategory(
    val id: String,
    val label: String,
    val icons: List<String>
) {
    companion object {
        fun load(resources: Resources): List<IconCategory> =
            IIconInfo.loadCategories(resources)
    }
}
