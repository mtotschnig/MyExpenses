package org.totschnig.myexpenses.viewmodel.data

import android.app.Application
import android.content.res.Configuration
import android.content.res.XmlResourceParser
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.viewmodel.getNaturalComparator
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

        // Multi-word English queries match hyphenated keys even in non-English locales
        assertThat(IIconInfo.searchIcons(resources, "piggy bank")).containsKey("piggy-bank")
        assertThat(IIconInfo.searchIcons(resources, "shopping cart")).containsKey("cart-shopping")

        val extraResults = IIconInfo.searchIcons(resources, "mortgage")
        assertThat(extraResults).containsKey("mortgage")
        assertThat(IIconInfo.searchIcons(resources, "card travel")).containsKey("card-travel")
    }

    @Test
    fun localizedLabelFilesMatchDefaultKeys() {
        val resDir = java.io.File("src/main/res")
        val defaultFile = java.io.File(resDir, "raw/fa_labels.tsv")
        assertThat(defaultFile.exists()).isTrue()

        fun readKeys(file: java.io.File): List<String> =
            file.readLines(Charsets.UTF_8)
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { line ->
                    val parts = line.split('\t')
                    assertWithMessage("${file.path} has malformed line: $line")
                        .that(parts)
                        .hasSize(2)
                    assertWithMessage("${file.path} has blank label for ${parts[0]}")
                        .that(parts[1].trim())
                        .isNotEmpty()
                    parts[0]
                }

        val defaultKeys = readKeys(defaultFile)
        val localizedDirs = resDir.listFiles { file ->
            file.isDirectory && file.name.startsWith("raw-")
        } ?: emptyArray()

        localizedDirs.forEach { dir ->
            val localizedFile = java.io.File(dir, "fa_labels.tsv")
            if (localizedFile.exists()) {
                assertWithMessage("${localizedFile.path} keys should match default fa_labels.tsv")
                    .that(readKeys(localizedFile))
                    .containsExactlyElementsIn(defaultKeys)
                    .inOrder()
            }
        }
    }

    @Test
    fun sortsCategoriesByLocalizedLabel() {
        val germanConfig = Configuration(resources.configuration).apply {
            setLocale(Locale.GERMAN)
        }
        val germanResources = context.createConfigurationContext(germanConfig).resources
        val categories = IconCategory.load(germanResources)
        val labels = categories.map { it.label }

        assertThat(labels).isInOrder(getNaturalComparator(Locale.GERMAN))
        // In English "Animals" comes before "Alphabet" / "Buildings",
        // whereas in German "Alphabet" < "Auto & Kfz" < "Barrierefreiheit" < "Tiere"
        assertThat(labels.indexOf("Alphabet")).isLessThan(labels.indexOf("Barrierefreiheit"))
        assertThat(labels.indexOf("Barrierefreiheit")).isLessThan(labels.indexOf("Tiere"))
    }

    @Test
    fun loadsBundledOtfFonts() {
        assertThat(ResourcesCompat.getFont(context, R.font.fa_solid_900)).isNotNull()
        assertThat(ResourcesCompat.getFont(context, R.font.fa_brands_400)).isNotNull()
    }
}
