package org.totschnig.myexpenses.testutils

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import tools.fastlane.screengrab.Screengrab
import tools.fastlane.screengrab.locale.LocaleUtil

fun parseBcp47Locale(locale: String): Locale =
    Locale.forLanguageTag(locale.replace('_', '-'))

fun updateContextLocale(context: Context, locale: Locale) {
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    @Suppress("DEPRECATION")
    context.resources.updateConfiguration(config, context.resources.displayMetrics)
}

/**
 * Replacement for [tools.fastlane.screengrab.locale.LocaleTestRule] that parses BCP-47 locale tags
 * via [Locale.forLanguageTag], preserving script subtags such as `sr-Latn-RS`.
 */
class Bcp47LocaleTestRule(
    locale: String? = null
) : TestRule {

    private val testLocaleString: String? = locale ?: LocaleUtil.getTestLocale()
    private val testLocale: Locale? =
        testLocaleString?.takeIf { it.isNotEmpty() }?.let(::parseBcp47Locale)

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                var originalLocale: Locale? = null
                var originalAppLocales: LocaleList? = null
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val localeManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    instrumentation.targetContext.getSystemService(LocaleManager::class.java)
                } else {
                    null
                }
                try {
                    if (testLocale != null && testLocaleString != null) {
                        originalLocale = Resources.getSystem().configuration.locales[0]
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            localeManager != null
                        ) {
                            val currentAppLocales = localeManager.applicationLocales
                            if (!currentAppLocales.isEmpty) {
                                originalAppLocales = currentAppLocales
                                localeManager.applicationLocales = LocaleList.getEmptyLocaleList()
                            }
                        }
                        @Suppress("DEPRECATION")
                        LocaleUtil.changeDeviceLocaleTo(testLocale)
                        updateContextLocale(instrumentation.targetContext, testLocale)
                        updateContextLocale(instrumentation.context, testLocale)
                        Screengrab.setLocale(testLocaleString)
                    }
                    base.evaluate()
                } finally {
                    originalLocale?.let {
                        @Suppress("DEPRECATION")
                        LocaleUtil.changeDeviceLocaleTo(it)
                        updateContextLocale(instrumentation.targetContext, it)
                        updateContextLocale(instrumentation.context, it)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        localeManager != null &&
                        originalAppLocales != null
                    ) {
                        localeManager.applicationLocales = originalAppLocales
                    }
                }
            }
        }
}
