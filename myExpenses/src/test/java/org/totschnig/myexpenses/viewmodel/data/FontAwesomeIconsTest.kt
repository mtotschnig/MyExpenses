package org.totschnig.myexpenses.viewmodel.data

import android.app.Application
import android.content.res.XmlResourceParser
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.R
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class FontAwesomeIconsTest {

    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private val resources
        get() = context.resources

    @Test
    fun loadsAllFontAwesomeIconsAndLabels() {
        val icons = IIconInfo.getFontAwesomeIcons(resources)
        assertThat(icons).hasSize(1992)

        icons.forEach { (key, info) ->
            assertWithMessage("Icon $key should resolve")
                .that(IIconInfo.resolveIcon(resources, key))
                .isEqualTo(info)
            assertWithMessage("Icon $key should have a non-empty label")
                .that(info.label(resources))
                .isNotEmpty()
        }
    }

    @Test
    fun resolvesLegacyV6Aliases() {
        val expectedMappings = mapOf(
            "child-rifle" to "child-combatant",
            "handshake-simple" to "handshake",
            "handshake-simple-slash" to "handshake-slash",
            "headphones-simple" to "headphones",
            "user-large" to "user",
            "user-large-slash" to "user-slash",
            "vector-square" to "draw-polygon"
        )

        expectedMappings.forEach { (legacyKey, canonicalKey) ->
            val resolved = IIconInfo.resolveIcon(resources, legacyKey)
            val canonical = IIconInfo.resolveIcon(resources, canonicalKey)
            assertWithMessage("Legacy key $legacyKey should resolve to $canonicalKey")
                .that(resolved)
                .isEqualTo(canonical)
            assertThat(resolved).isInstanceOf(IconInfo::class.java)
        }
    }

    @Test
    fun loadsAllCategoriesAndResolvesEveryIcon() {
        val categories = IconCategory.load(resources)
        assertThat(categories).hasSize(68)

        categories.forEach { category ->
            assertWithMessage("Category ${category.id} should have a human-readable label")
                .that(category.label)
                .isNotEmpty()
            val resolvedIcons = IIconInfo.resolveIconsForCategory(resources, category)
            assertWithMessage("Category ${category.id} should not be empty")
                .that(resolvedIcons)
                .isNotEmpty()
        }

        val moneyCategory = categories.first { it.id == "money" }
        val moneyIcons = IIconInfo.resolveIconsForCategory(resources, moneyCategory)
        assertThat(moneyIcons).containsKey("mortgage")
        assertThat(moneyIcons).containsKey("taxes")
        assertThat(moneyIcons).containsKey("piggy-bank")
    }

    @Test
    fun resolvesAllDefaultCategoryXmlIcons() {
        val parser: XmlResourceParser = resources.getXml(R.xml.categories)
        var resolvedCount = 0
        parser.use {
            var eventType = it.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    val iconName = it.getAttributeValue(null, "icon")
                    if (iconName != null) {
                        assertWithMessage("Default category icon '$iconName' should resolve")
                            .that(IIconInfo.resolveIcon(resources, iconName))
                            .isNotNull()
                        resolvedCount++
                    }
                }
                eventType = it.next()
            }
        }
        assertThat(resolvedCount).isGreaterThan(50)
    }

    @Test
    fun searchesFontAwesomeAndExtraIcons() {
        val faResults = IIconInfo.searchIcons(resources, "piggy")
        assertThat(faResults).containsKey("piggy-bank")

        val extraResults = IIconInfo.searchIcons(resources, "mortgage")
        assertThat(extraResults).containsKey("mortgage")
    }

    @Test
    fun loadsBundledOtfFonts() {
        assertThat(ResourcesCompat.getFont(context, R.font.fa_solid_900)).isNotNull()
        assertThat(ResourcesCompat.getFont(context, R.font.fa_brands_400)).isNotNull()
    }
}
