package org.totschnig.myexpenses.viewmodel.data

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.kazy.fontdrawable.FontDrawable
import java.util.Locale
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.ui.UiUtils
import org.totschnig.myexpenses.viewmodel.getNaturalComparator
import org.totschnig.myexpenses.viewmodel.safeSortedWith

private const val CATEGORY_LABEL_PREFIX = "category:"

private data class RawIconCategory(val id: String, val icons: List<String>)

/**
 * Fallback mappings for Font Awesome 6 icon keys that were renamed or removed from the Free set
 * in Font Awesome 7, preserving resolution for existing databases, backups, and sync data.
 */
private val LEGACY_ICON_ALIASES: Map<String, String> =
    mapOf(
        "child-rifle" to "child-combatant",
        "handshake-simple" to "handshake",
        "handshake-simple-slash" to "handshake-slash",
        "headphones-simple" to "headphones",
        "user-large" to "user",
        "user-large-slash" to "user-slash",
        "vector-square" to "draw-polygon"
    )

sealed interface IIconInfo {
    fun label(resources: Resources): String

    fun asDrawable(
        context: Context,
        @AttrRes colorAttr: Int = com.google.android.material.R.attr.colorOnSurfaceVariant
    ): Drawable?

    companion object {
        @Volatile
        private var cachedIcons: Map<String, IconInfo>? = null

        @Volatile
        private var cachedCategories: List<RawIconCategory>? = null

        @Volatile
        private var cachedLabelsLocale: String? = null

        @Volatile
        private var cachedLabels: Map<String, String> = emptyMap()

        internal fun getFontAwesomeIcons(resources: Resources): Map<String, IconInfo> {
            cachedIcons?.let { return it }
            return synchronized(this) {
                cachedIcons ?: resources
                    .openRawResource(R.raw.fa_icons)
                    .bufferedReader(Charsets.UTF_8)
                    .use { reader ->
                        buildMap {
                            reader.forEachLine { line ->
                                if (line.isNotEmpty() && !line.startsWith("#")) {
                                    val firstTab = line.indexOf('\t')
                                    val secondTab = line.indexOf('\t', firstTab + 1)
                                    if (firstTab in 1..<secondTab) {
                                        val key = line.substring(0, firstTab)
                                        val unicode =
                                            line
                                                .substring(firstTab + 1, secondTab)
                                                .toInt(16)
                                                .toChar()
                                        val isBrand = line[secondTab + 1] == '1'
                                        put(key, IconInfo(key, unicode, isBrand))
                                    }
                                }
                            }
                        }
                    }.also { cachedIcons = it }
            }
        }

        private fun getFontAwesomeCategories(resources: Resources): List<RawIconCategory> {
            cachedCategories?.let { return it }
            return synchronized(this) {
                cachedCategories ?: run {
                    val extraIconsByCategory =
                        buildMap {
                            ExtraIcons.forEach { [key, extraIcon] ->
                                extraIcon.categories.forEach { categoryId ->
                                    getOrPut(categoryId) { mutableListOf() }.add(key)
                                }
                            }
                        }
                    resources
                        .openRawResource(R.raw.fa_categories)
                        .bufferedReader(Charsets.UTF_8)
                        .use { reader ->
                            buildList {
                                reader.forEachLine { line ->
                                    if (line.isNotEmpty() && !line.startsWith("#")) {
                                        val tab = line.indexOf('\t')
                                        if (tab > 0) {
                                            val categoryId = line.substring(0, tab)
                                            val faIcons = line.substring(tab + 1).split(',')
                                            val extraIcons = extraIconsByCategory[categoryId]
                                            val allIcons =
                                                if (extraIcons.isNullOrEmpty()) {
                                                    faIcons
                                                } else {
                                                    faIcons + extraIcons
                                                }
                                            add(RawIconCategory(categoryId, allIcons))
                                        }
                                    }
                                }
                            }
                        }
                }.also { cachedCategories = it }
            }
        }

        private fun getLabels(resources: Resources): Map<String, String> {
            val localeTag = resources.configuration.locales.toLanguageTags()
            val existing = cachedLabels
            if (localeTag == cachedLabelsLocale && existing.isNotEmpty()) {
                return existing
            }
            return synchronized(this) {
                if (localeTag == cachedLabelsLocale && cachedLabels.isNotEmpty()) {
                    cachedLabels
                } else {
                    val loaded =
                        resources
                            .openRawResource(R.raw.fa_labels)
                            .bufferedReader(Charsets.UTF_8)
                            .use { reader ->
                                buildMap {
                                    reader.forEachLine { line ->
                                        if (line.isNotEmpty() && !line.startsWith("#")) {
                                            val tab = line.indexOf('\t')
                                            if (tab > 0) {
                                                put(line.substring(0, tab), line.substring(tab + 1))
                                            }
                                        }
                                    }
                                }
                            }
                    cachedLabels = loaded
                    cachedLabelsLocale = localeTag
                    loaded
                }
            }
        }

        internal fun labelForKey(resources: Resources, key: String): String =
            getLabels(resources)[key] ?: key

        fun loadCategories(resources: Resources): List<IconCategory> {
            val labels = getLabels(resources)
            val locale =
                resources.configuration.locales
                    .takeIf { !it.isEmpty }
                    ?.get(0) ?: Locale.getDefault()
            val comparator = getNaturalComparator(locale)
            return getFontAwesomeCategories(resources)
                .map { entry ->
                    IconCategory(
                        id = entry.id,
                        label = labels[CATEGORY_LABEL_PREFIX + entry.id] ?: entry.id,
                        icons = entry.icons
                    )
                }.safeSortedWith(compareBy(comparator) { it.label })
        }

        fun resolveIcon(resources: Resources, icon: String): IIconInfo? {
            val canonicalKey = LEGACY_ICON_ALIASES[icon] ?: icon
            return getFontAwesomeIcons(resources)[canonicalKey] ?: ExtraIcons[icon] ?: run {
                CrashHandler.report(Exception("Unable to resolve icon $icon"))
                null
            }
        }

        fun resolveIconsForCategory(
            resources: Resources,
            category: IconCategory
        ): Map<String, IIconInfo> =
            buildMap {
                val faIcons = getFontAwesomeIcons(resources)
                category.icons.forEach { key ->
                    put(
                        key,
                        faIcons[key]
                            ?: ExtraIcons[key]
                            ?: throw IllegalArgumentException("no icon $key")
                    )
                }
            }

        private fun matchesSearch(
            label: String,
            key: String,
            searchTerm: String,
            tokens: List<String>
        ) = if (label.contains(searchTerm, ignoreCase = true) ||
            key.contains(searchTerm, ignoreCase = true)
        ) {
            true
        } else {
            val normalizedKey = key.replace('-', ' ')
            normalizedKey.contains(
                searchTerm,
                ignoreCase = true
            ) ||
                (
                    (tokens.size > 1) &&
                        tokens.all { token ->
                            label.contains(token, ignoreCase = true) ||
                                normalizedKey.contains(token, ignoreCase = true)
                        }
                    )
        }

        fun searchIcons(resources: Resources, searchTerm: String): Map<String, IIconInfo> =
            buildMap {
                val tokens = searchTerm.trim().split(' ').filter { it.isNotEmpty() }
                val labels = getLabels(resources)
                getFontAwesomeIcons(resources).forEach { [key, info] ->
                    val label = labels[key] ?: key
                    if (matchesSearch(label, key, searchTerm, tokens)) {
                        put(key, info)
                    }
                }
                ExtraIcons.forEach { [key, info] ->
                    val label = info.label(resources)
                    if (matchesSearch(label, key, searchTerm, tokens)) {
                        put(key, info)
                    }
                }
            }
    }
}

val fontAwesomeSolid = FontFamily(Font(R.font.fa_solid_900, FontWeight.Normal))
val fontAwesomeBrand = FontFamily(Font(R.font.fa_brands_400, FontWeight.Normal))

data class IconInfo(
    val key: String,
    val unicode: Char,
    val isBrand: Boolean
) : IIconInfo {
    val font: Int
        get() = if (isBrand) R.font.fa_brands_400 else R.font.fa_solid_900

    val fontFamily: FontFamily
        get() = if (isBrand) fontAwesomeBrand else fontAwesomeSolid

    override fun label(resources: Resources): String =
        IIconInfo.labelForKey(resources, key)

    override fun asDrawable(context: Context, @AttrRes colorAttr: Int): Drawable? =
        FontDrawable
            .Builder(context, unicode, ResourcesCompat.getFont(context, font))
            .setSizeDp(24)
            .setColor(UiUtils.getColor(context, colorAttr))
            .build()
}

data class ExtraIcon(
    @DrawableRes val drawable: Int,
    @StringRes val label: Int,
    val categories: List<String> = emptyList()
) : IIconInfo {
    override fun label(resources: Resources): String = resources.getString(label)

    override fun asDrawable(context: Context, @AttrRes colorAttr: Int): Drawable? =
        AppCompatResources.getDrawable(context, drawable)?.apply {
            setTint(UiUtils.getColor(context, colorAttr))
        }
}
