package org.totschnig.ocr

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Test
import org.totschnig.myexpenses.feature.OcrTotalIndicators

class TotalIndicatorMatchingTest {

    private fun matches(locale: Locale, lineText: String): Boolean {
        val indicators = AbstractOcrHandlerImpl.parseTotalIndicators(
            OcrTotalIndicators.forLocale(locale)
        )
        return AbstractOcrHandlerImpl.matchesTotalIndicator(lineText, indicators)
    }

    @Test
    fun localeResolutionCoversScriptsRegionsAndLegacyCodes() {
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("bs"))).contains("Ukupno")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("bs"))).contains("Za uplatu")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("sr"))).contains("Укупно")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("sr-Latn"))
        ).contains("Ukupno")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("sr-Latn-RS"))
        ).contains("Ukupno")
        assertThat(OcrTotalIndicators.forLocale(Locale("iw", "IL"))).contains("סה\"כ")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("he-IL"))).contains("סה\"כ")
        assertThat(OcrTotalIndicators.forLocale(Locale("in", "ID"))).contains("Total Bayar")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("id-ID"))
        ).contains("Total Bayar")
        assertThat(OcrTotalIndicators.forLocale(Locale.SIMPLIFIED_CHINESE)).contains("合计")
        assertThat(OcrTotalIndicators.forLocale(Locale.TRADITIONAL_CHINESE)).contains("合計")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("zh-HK"))).contains("總數")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("zh-Hant"))).contains("應付金額")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("pt-BR"))
        ).contains("Valor a pagar")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("pt-PT"))
        ).contains("Montante")
        assertThat(OcrTotalIndicators.forLocale(Locale.UK)).contains("To Pay")
        assertThat(OcrTotalIndicators.forLocale(Locale.GERMANY)).contains("Zu zahlen")
        assertThat(OcrTotalIndicators.forLocale(Locale.CANADA_FRENCH)).contains("Montant dû")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("nb"))).contains("Å betale")
        assertThat(OcrTotalIndicators.forLocale(Locale.forLanguageTag("nb-NO"))).contains("Totalt")
        assertThat(OcrTotalIndicators.forLocale(Locale("no", "NO"))).contains("Totalbeløp")
        assertThat(
            OcrTotalIndicators.forLocale(Locale.forLanguageTag("xx"))
        ).contains("Grand Total")
    }

    @Test
    fun matchesMultiWordIndicatorsAtStartMidLineAndMerged() {
        assertThat(matches(Locale.GERMAN, "Zu zahlen 15,00")).isTrue()
        assertThat(matches(Locale.GERMAN, "EUR Zu zahlen: 15,00")).isTrue()
        assertThat(matches(Locale.GERMAN, "Zuzahlen 15,00")).isTrue()

        assertThat(matches(Locale.FRENCH, "MONTANT NET À PAYER: 15,00 €")).isTrue()
        assertThat(matches(Locale.FRENCH, "NET A PAYER 15,00")).isTrue()
        assertThat(matches(Locale.FRENCH, "Netapayer 15,00")).isTrue()

        assertThat(matches(Locale.forLanguageTag("bs"), "ZA UPLATU: 25,40 KM")).isTrue()
        assertThat(matches(Locale.forLanguageTag("pl"), "DO ZAPŁATY: 42,99")).isTrue()
        assertThat(matches(Locale.forLanguageTag("id"), "Total Bayar Rp 120.000")).isTrue()
    }

    @Test
    fun matchesAccentsGreekTurkishHebrewAndIndicScripts() {
        // Greek tonos-stripped all-caps vs accented mixed-case
        assertThat(matches(Locale.forLanguageTag("el"), "ΣΥΝΟΛΟ 10,00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("el"), "Σύνολο: 10,00")).isTrue()

        // Turkish accents
        assertThat(matches(Locale.forLanguageTag("tr"), "ÖDENECEK TUTAR 100,00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("tr"), "ODENECEK TUTAR 100,00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("tr"), "TOPKDV 18,00")).isFalse()

        // Hebrew gershayim optional
        assertThat(matches(Locale.forLanguageTag("he"), "סה\"כ 45.00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("he"), "סהכ 45.00")).isTrue()

        // Tamil decomposed vs NFC vowel sign preserved
        assertThat(matches(Locale.forLanguageTag("ta"), "மொத்தம் 250.00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("ta"), "மொத்தம் 250.00")).isTrue()
        assertThat(matches(Locale.forLanguageTag("ta"), "மத்தம் 250.00")).isFalse()

        // Sinhala multi-word with combining marks
        assertThat(matches(Locale.forLanguageTag("si"), "මුළු එකතුව 1250.00")).isTrue()
    }

    @Test
    fun matchesNonSpacedScriptsAndAvoidsSubtotal() {
        assertThat(matches(Locale.JAPANESE, "合 計 ¥1,200")).isTrue()
        assertThat(matches(Locale.JAPANESE, "税込合計 ¥1,200")).isTrue()
        assertThat(matches(Locale.JAPANESE, "小計 ¥1,000")).isFalse()

        assertThat(matches(Locale.KOREAN, "합계금액: 15,000원")).isTrue()
        assertThat(matches(Locale.KOREAN, "소계 10,000원")).isFalse()

        assertThat(matches(Locale.forLanguageTag("th"), "รวมทั้งสิ้น250.00")).isTrue()
    }

    @Test
    fun preventsFalsePositivesAndHandlesPunctuation() {
        assertThat(matches(Locale.US, "TOTAL:12.50")).isTrue()
        assertThat(matches(Locale.US, "TOTAL25.00")).isTrue()
        assertThat(matches(Locale.US, "Grand Total: $42.00")).isTrue()
        assertThat(matches(Locale.US, "Sub Total 10.00")).isFalse()
        assertThat(matches(Locale.US, "Sub-Total: 10.00")).isFalse()
        assertThat(matches(Locale.US, "Subtotal 10.00")).isFalse()

        assertThat(matches(Locale.FRENCH, "Sous-total 10,00")).isFalse()
        assertThat(matches(Locale.GERMAN, "Zwischensumme 10,00")).isFalse()

        assertThat(matches(Locale.ITALIAN, "TOT. 12,50")).isTrue()
        assertThat(matches(Locale.ITALIAN, "Totem Caffè 5,00")).isFalse()

        assertThat(matches(Locale.forLanguageTag("nl"), "SOM 12,50")).isTrue()
        assertThat(matches(Locale.forLanguageTag("nl"), "Somersby Apple 2,50")).isFalse()
    }
}
