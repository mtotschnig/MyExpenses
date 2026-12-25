package org.totschnig.myexpenses.util

import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.util.ui.UiUtils
import org.totschnig.myexpenses.util.ui.resolveThemeColor

fun configureSearch(activity: Activity, menu: Menu, callback: (String) -> Boolean) {
    (activity.getSystemService(Context.SEARCH_SERVICE) as? SearchManager)?.let { manager ->
        (menu.findItem(R.id.SEARCH_COMMAND).actionView as? SearchView)?.let {
            it.setSearchableInfo(manager.getSearchableInfo(activity.componentName))
            it.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String) = false

                override fun onQueryTextChange(newText: String) = callback(newText)
            })
        }
    }
}

fun Menu.prepareSearch(filter: String?) {
    findItem(R.id.SEARCH_COMMAND)?.let { item ->
        if (!TextUtils.isEmpty(filter)) {
            item.expandActionView()
            (item.actionView as? SearchView)?.apply {
                setQuery(filter, false)
                clearFocus()
            }
        }
    }
}

fun MenuItem.populateWithSync(accountNames: Array<String>) {
    setEnabledAndVisible(accountNames.isNotEmpty())
    subMenu?.let {
        it.clear()
        for (account in accountNames) {
            it.add(itemId, Menu.NONE, Menu.NONE, account)
        }
    }
}

fun Menu.prepareSync(
    context: Context
) {
    val accountNames = GenericAccountService.getAccountNames(context)
    findItem(R.id.SYNC_COMMAND)?.let { item ->
        item.setEnabledAndVisible(accountNames.isNotEmpty())
        item.subMenu?.let {
            it.findItem(R.id.SYNC_COMMAND_EXPORT)?.populateWithSync(accountNames)
            it.findItem(R.id.SYNC_COMMAND_IMPORT)?.populateWithSync(accountNames)
        }
    }
}

fun MenuItem.setEnabledAndVisible(enabled: Boolean) {
    setEnabled(enabled).isVisible = enabled
}

fun BaseActivity.checkMenuIcon(
    menuItem: MenuItem,
    @DrawableRes uncheckedIcon: Int
) {
    if (!menuItem.isChecked) {
        menuItem.setIcon(uncheckedIcon)
    } else {
        menuItem.icon = createCheckedIconDrawable(this, uncheckedIcon)
    }
}

fun createCheckedIconDrawable(context: Context, @DrawableRes icon: Int): LayerDrawable {
    // Resolve theme colors
    val colorOnSurface =
        resolveThemeColor(context, com.google.android.material.R.attr.colorOnSurface)
    val colorSurfaceVariant =
        resolveThemeColor(context, com.google.android.material.R.attr.colorSurfaceVariant)

    // Convert dp to px helper
    fun dp(value: Float): Int = UiUtils.dp2Px(value, context.resources)

    // Outer oval with stroke
    val shadowWidth = dp(1.5f)
    val outerOval = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setStroke(shadowWidth, colorOnSurface)
        cornerRadius = dp(16f).toFloat()
    }

    // Slightly smaller oval with solid color and padding
    val innerOval = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colorSurfaceVariant)
        cornerRadius = dp(14.5f).toFloat()
    }

    // Actual icon drawable
    val iconDrawable = ContextCompat.getDrawable(context, icon)

    return LayerDrawable(
        arrayOf(
            outerOval,
            innerOval,
            iconDrawable!!
        )
    ).apply {
        setLayerInset(
            1,
            shadowWidth,
            shadowWidth,
            shadowWidth,
            shadowWidth
        )
        setLayerGravity(2, Gravity.CENTER)
        setLayerSize(0, dp(24f), dp(24f))
        setLayerSize(1, dp(21f), dp(21f))
        setLayerSize(2, dp(18f), dp(18f))
    }
}
