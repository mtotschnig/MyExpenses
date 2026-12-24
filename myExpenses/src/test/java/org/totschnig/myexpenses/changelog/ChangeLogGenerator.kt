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
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension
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

    private val allVersions: List<VersionInfo>
        get() = context.resources.getStringArray(R.array.versions).map(::VersionInfo)

    private val versionInfo: VersionInfo
        get() = allVersions.first()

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
                publishMap[node.nodeName] = node.textContent.trimIndent().trim()
            }
        }
        return publishMap
    }

    private fun getChangelogForLanguage(map: Map<String, String>, language: String): String? {
        val primaryLang = language.substringBefore('-').substringBefore('_')
        val aliases = when (language) {
            "he" -> listOf("iw-IL", "iw", "he-IL")
            "zh-Hans" -> listOf("zh-CN", "zh-SG")
            "zh-Hant" -> listOf("zh-TW", "zh-HK")
            else -> emptyList()
        }
        val candidates = sequenceOf(language) + aliases + primaryLang
        return candidates.firstNotNullOfOrNull { map[it] }
            ?: map.entries.firstOrNull { it.key.startsWith("$primaryLang-") }?.value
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

    private data class VersionChangelog(
        val version: VersionInfo,
        val publishXmlPath: Path,
        val publishMap: Map<String, String>
    )

    private fun lastFdroidChangelogCode(): Int? {
        val enChangelogsDir = rootDir.resolve(Path.of("metadata", "en-US", "changelogs"))
        if (!enChangelogsDir.exists()) return null
        return enChangelogsDir.listDirectoryEntries("*.txt")
            .asSequence()
            .mapNotNull { it.nameWithoutExtension.toIntOrNull() }
            .maxOrNull()
    }

    private fun resolvePublishXmlPath(version: VersionInfo): Path {
        val fdroidXmlPath = rootDir.resolve(
            Path.of("doc", "publish", "${version.nameCondensed}_fdroid.xml")
        )
        return if (fdroidXmlPath.exists()) {
            fdroidXmlPath
        } else {
            rootDir.resolve(
                Path.of("doc", "publish", "${version.nameCondensed}.xml")
            )
        }
    }

    @Test
    fun generateChangeLogFdroid() {
        val lastChangelogCode = lastFdroidChangelogCode()
        val versions = if (lastChangelogCode != null) {
            allVersions.takeWhile { it.code > lastChangelogCode }
        } else {
            listOf(versionInfo)
        }
        assertWithMessage("No versions newer than existing changelog $lastChangelogCode")
            .that(versions).isNotEmpty()
        generateChangeLogFdroid(versions)
    }

    private fun generateChangeLogFdroid(versions: List<VersionInfo>) {
        val versionChangelogs = versions.map { version ->
            val publishXmlPath = resolvePublishXmlPath(version)
            assertWithMessage("Publish XML file $publishXmlPath exists")
                .that(publishXmlPath.exists()).isTrue()
            VersionChangelog(version, publishXmlPath, parsePublishXml(publishXmlPath))
        }

        val fdroidLanguages = arrayOf(
            "ar", "bg-BG", "ca", "cs-CZ", "de-DE", "es-ES", "eu-ES", "fr-FR",
            "he", "hr", "hu", "id-ID", "it-IT", "ja-JP", "ko", "ms",
            "pl-PL", "pt-BR", "pt-PT", "ro", "ru-RU", "tr-TR", "uk-UA",
            "zh-Hans", "zh-Hant", "en-US"
        )
        fdroidLanguages.forEach { language ->
            writeChangelogForLanguage(language, versionChangelogs)
        }
    }

    private fun writeChangelogForLanguage(
        language: String,
        versionChangelogs: List<VersionChangelog>
    ) {
        val targetVersion = versionChangelogs.first().version
        val path = rootDir.resolve(
            Path.of("metadata", language, "changelogs", "${targetVersion.code}.txt")
        )
        assertWithMessage("Changelog language $language, version ${targetVersion.code} exists")
            .that(path.exists()).isFalse()
        Files.newOutputStream(path).bufferedWriter().use { writer ->
            writer.write(formatChangelogForLanguage(language, versionChangelogs))
        }
    }

    private fun formatChangelogForLanguage(
        language: String,
        versionChangelogs: List<VersionChangelog>
    ): String = buildString {
        versionChangelogs.forEachIndexed { index, (version, publishXmlPath, publishMap) ->
            val changelogText = getChangelogForLanguage(publishMap, language)
                ?: throw IllegalStateException(
                    "No changelog entry found in $publishXmlPath for language $language"
                )
            if (index > 0) {
                appendLine()
            }
            if (versionChangelogs.size > 1) {
                appendLine("${version.name}:")
            }
            appendLine(changelogText)
            val urls = listOfNotNull(version.githubUrl(context), version.mastodonUrl(context))
            if (urls.isNotEmpty()) {
                appendLine()
                urls.forEach { appendLine(it) }
            }
        }
    }

    @Test
    fun generateChangeLogYaml() {
        val versionDate = LocalDate.now().toString()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val yamlLanguages = arrayOf(
            "ar", "bg", "ca", "cs", "da", "de", "el", "es", "eu", "fr",
            "hr", "hu", "it", "iw", "ja", "km", "kn", "ko", "ms", "nl",
            "pl", "pt", "ro", "ru", "si", "ta", "te", "tr", "uk", "vi",
            "zh-CN", "zh-TW", "en"
        )
        val yaml = Yaml(
            DumperOptions().apply {
                setIndent(2)
                setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK)
                setIndicatorIndent(2)
                indentWithIndicator = true
            }
        )

        val changesMap = yamlLanguages.associateWith { language ->
            val locale = Locale.forLanguageTag(language)
            versionInfo.getChanges(wrap(context, locale))!!.joinToString(" ")
        }
        val data = listOf(
            listOf(
                versionInfo.name,
                versionDate,
                changesMap,
                mapOf(
                    "github2" to versionInfo.githubLink(context)!!,
                    "mastodon" to versionInfo.mastodonLink(context)!!
                )
            )
        )
        print(yaml.dump(data))
    }
}
