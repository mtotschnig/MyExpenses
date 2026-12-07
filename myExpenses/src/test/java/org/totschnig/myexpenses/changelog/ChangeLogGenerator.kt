package org.totschnig.myexpenses.changelog

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDate
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.exists
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.ui.ContextHelper.wrap
import org.totschnig.myexpenses.viewmodel.data.VersionInfo
import org.w3c.dom.Node
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml

@RunWith(RobolectricTestRunner::class)
@Ignore("This is only run on demand in order to generate ChangeLog!")
class ChangeLogGenerator {

    val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private val versionInfo: VersionInfo
        get() = VersionInfo(context.resources.getStringArray(R.array.versions).first())

    private val rootDir: Path
        get() = Paths.get(System.getProperty("user.dir")).let {
            if (it.endsWith("myExpenses")) it.parent else it
        }

    private fun parsePublishXml(publishXmlPath: Path): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(publishXmlPath.toFile())
        doc.documentElement.normalize()
        val publishMap = mutableMapOf<String, String>()
        val nodeList = doc.documentElement.childNodes
        for (i in 0 until nodeList.length) {
            val node = nodeList.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) {
                publishMap[node.nodeName] = node.textContent.trim()
            }
        }
        return publishMap
    }

    private fun getChangelogForLanguage(map: Map<String, String>, language: String): String? {
        map[language]?.let { return it }

        val aliases = when (language) {
            "he" -> listOf("iw-IL", "iw", "he-IL")
            "zh-Hans" -> listOf("zh-CN", "zh-SG")
            "zh-Hant" -> listOf("zh-TW", "zh-HK")
            else -> emptyList()
        }
        for (alias in aliases) {
            map[alias]?.let { return it }
        }

        val primaryLang = language.split("-", "_")[0]
        map[primaryLang]?.let { return it }

        return map.entries.firstOrNull { it.key.startsWith("$primaryLang-") }?.value
    }

    @Test
    fun generateChangeLogPlay() {
        val allLanguages = arrayOf(
            "en-US",
            "ar",
            "be",
            "bn-BD",
            "bg",
            "ca",
            "cs-CZ",
            "da-DK",
            "de-DE",
            "el-GR",
            "es-ES",
            "eu-ES",
            "fr-FR",
            "hr",
            "hu-HU",
            "it-IT",
            "iw-IL",
            "ja-JP",
            "km-KH",
            "kn-IN",
            "ko-KR",
            "ms",
            "nl-NL",
            "pl-PL",
            "pt-BR",
            "pt-PT",
            "ro",
            "ru-RU",
            "si-LK",
            "sv-SE",
            "ta-IN",
            "te-IN",
            "tr-TR",
            "vi",
            "zh-CN",
            "zh-TW"
        )
        print(
            buildString {
                allLanguages.forEach { language ->
                    appendLine("<$language>")
                    versionInfo.getChanges(
                        wrap(context, Locale.forLanguageTag(language)),
                        withContributors = false
                    )!!
                        .forEach {
                            appendLine("• $it")
                        }
                    appendLine("</$language>")
                }
            }
        )
    }

    @Test
    fun generateChangeLogFdroid() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val publishXmlPath = rootDir.resolve(
            Path.of("doc", "publish", "${versionInfo.nameCondensed}.xml")
        )
        assertWithMessage("Publish XML file $publishXmlPath exists")
            .that(publishXmlPath.exists()).isTrue()

        val publishMap = parsePublishXml(publishXmlPath)

        val allLanguages = arrayOf(
            "ar",
            "bg-BG",
            "ca",
            "cs-CZ",
            "de-DE",
            "es-ES",
            "eu-ES",
            "fr-FR",
            "he",
            "hr",
            "hu",
            "id-ID",
            "it-IT",
            "ja-JP",
            "ko",
            "ms",
            "pl-PL",
            "pt-BR",
            "pt-PT",
            "ro",
            "ru-RU",
            "tr-TR",
            "uk-UA",
            "zh-Hans",
            "zh-Hant",
            "en-US"
        )
        allLanguages.forEach { language ->
            val changelogText = getChangelogForLanguage(publishMap, language)
                ?: throw IllegalStateException(
                    "No changelog entry found in $publishXmlPath for language $language"
                )

            val path = rootDir.resolve(
                Path.of("metadata", language, "changelogs", "${versionInfo.code}.txt")
            )
            assertWithMessage("Changelog language $language, version ${versionInfo.code} exists")
                .that(path.exists()).isFalse()
            Files.newOutputStream(path).bufferedWriter().use { writer ->
                writer.write(
                    buildString {
                        appendLine(changelogText)
                        appendLine()
                        versionInfo.githubUrl(context)?.let {
                            appendLine(it)
                        }
                        versionInfo.mastodonUrl(context)?.let {
                            appendLine(it)
                        }
                    }
                )
            }
        }
    }

    @Test
    fun generateChangeLogYaml() {
        val versionDate = LocalDate.now().toString()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val allLanguages = arrayOf(
            "ar",
            "bg",
            "ca",
            "cs",
            "da",
            "de",
            "el",
            "es",
            "eu",
            "fr",
            "hr",
            "hu",
            "it",
            "iw",
            "ja",
            "km",
            "kn",
            "ko",
            "ms",
            "nl",
            "pl",
            "pt",
            "ro",
            "ru",
            "si",
            "ta",
            "te",
            "tr",
            "uk",
            "vi",
            "zh-CN",
            "zh-TW",
            "en"
        )
        val yaml = Yaml(
            DumperOptions().apply {
                setIndent(2)
                setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK)
                setIndicatorIndent(2)
                indentWithIndicator = true
            }
        )

        val data = listOf(
            listOf(
                versionInfo.name,
                versionDate,
                buildMap {
                    allLanguages.forEach { language ->
                        put(
                            language,
                            versionInfo.getChanges(wrap(context, Locale.forLanguageTag(language)))!!
                                .joinToString(" ")
                        )
                    }
                },
                buildMap {
                    put("github2", versionInfo.githubLink(context)!!)
                    put("mastodon", versionInfo.mastodonLink(context)!!)
                }
            )
        )
        print(yaml.dump(data))
    }
}
