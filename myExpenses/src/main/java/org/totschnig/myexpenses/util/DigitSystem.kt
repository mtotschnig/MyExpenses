package org.totschnig.myexpenses.util

import java.util.Locale
import org.totschnig.myexpenses.MyApplication

/**
 * Key of the Unicode locale extension that selects the numbering system, e.g. ar-u-nu-latn.
 * It is respected both by the formatters in java.text and by localized resources.
 */
private const val NUMBERING_SYSTEM_KEY = "nu"

/**
 * The numbering system requested by this locale, or [MyApplication.DEFAULT_LANGUAGE] if the locale
 * does not request one.
 */
val Locale.digitSystem: String
    get() = getUnicodeLocaleType(NUMBERING_SYSTEM_KEY) ?: MyApplication.DEFAULT_LANGUAGE

/**
 * @param digitSystem a CLDR numbering system (latn, arab), or [MyApplication.DEFAULT_LANGUAGE] for
 * the digits that are the default of the locale
 */
fun Locale.withDigitSystem(digitSystem: String): Locale = Locale.Builder()
    .setLocale(this)
    .setUnicodeLocaleKeyword(
        NUMBERING_SYSTEM_KEY,
        digitSystem.takeIf { it != MyApplication.DEFAULT_LANGUAGE }
    )
    .build()
