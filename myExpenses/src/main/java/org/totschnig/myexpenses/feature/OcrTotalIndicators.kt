package org.totschnig.myexpenses.feature

import java.util.Locale

/**
 * Default keywords commonly printed on receipts to identify the total amount line,
 * keyed by BCP-47 language/script/region tag.
 */
object OcrTotalIndicators {
    private val DEFAULT = listOf(
        "Total",
        "Grand Total",
        "Amount Due",
        "Balance Due",
        "To Pay"
    )

    private val BY_TAG: Map<String, List<String>> = mapOf(
        "en" to DEFAULT,
        "ar" to listOf(
            "الإجمالي",
            "الاجمالي",
            "إجمالي",
            "اجمالي",
            "المجموع",
            "المبلغ الإجمالي",
            "المطلوب",
            "الصافي",
            "Total"
        ),
        "be" to listOf(
            "Усяго",
            "Разам",
            "Да аплаты",
            "Вынік",
            "Сума",
            "Итого",
            "Итог"
        ),
        "bg" to listOf(
            "Общо",
            "Обща сума",
            "Всичко",
            "За плащане",
            "Сума за плащане",
            "Тотал"
        ),
        "bn" to listOf(
            "মোট",
            "সর্বমোট",
            "মোট টাকা",
            "প্রদেয়",
            "Total",
            "Grand Total",
            "Net Payable"
        ),
        "bs" to listOf(
            "Ukupno",
            "Za uplatu",
            "Za platiti",
            "Ukupan iznos",
            "Sveukupno",
            "Total"
        ),
        "ca" to listOf(
            "Total",
            "Import total",
            "Total a pagar",
            "Suma"
        ),
        "cs" to listOf(
            "Celkem",
            "K úhradě",
            "Celková částka",
            "Celková cena",
            "Suma",
            "Total"
        ),
        "da" to listOf(
            "I alt",
            "Total",
            "At betale",
            "Beløb",
            "Sum"
        ),
        "de" to listOf(
            "Total",
            "Summe",
            "Zu zahlen",
            "Zahlbetrag",
            "Endsumme",
            "Endbetrag",
            "Gesamtbetrag",
            "Gesamtsumme",
            "Gesamt",
            "Rechnungsbetrag"
        ),
        "el" to listOf(
            "Σύνολο",
            "Συνολικό ποσό",
            "Πληρωτέο",
            "Γενικό σύνολο",
            "Total"
        ),
        "es" to listOf(
            "Total",
            "Total a pagar",
            "Importe total",
            "Importe",
            "A pagar",
            "Suma"
        ),
        "eu" to listOf(
            "Guztira",
            "Ordaintzekoa",
            "Zenbatekoa",
            "Total"
        ),
        "fa" to listOf(
            "جمع کل",
            "مبلغ قابل پرداخت",
            "قابل پرداخت",
            "جمع",
            "مجموع",
            "کل"
        ),
        "fr" to listOf(
            "Total",
            "Net à payer",
            "TOT TTC",
            "Montant TTC",
            "À payer",
            "Montant à payer",
            "Montant dû"
        ),
        "he" to listOf(
            "סה\"כ",
            "סהכ",
            "סך הכל",
            "לתשלום",
            "סכום לתשלום",
            "Total"
        ),
        "hr" to listOf(
            "Ukupno",
            "Sveukupno",
            "Za platiti",
            "Ukupan iznos",
            "Total"
        ),
        "hu" to listOf(
            "Összesen",
            "Végösszeg",
            "Fizetendő",
            "Összeg",
            "Total"
        ),
        "id" to listOf(
            "Total",
            "Total Bayar",
            "Grand Total",
            "Jumlah",
            "Total Belanja",
            "Tagihan"
        ),
        "it" to listOf(
            "Totale",
            "Totale complessivo",
            "Tot",
            "Da pagare",
            "Importo pagato",
            "Importo dovuto"
        ),
        "ja" to listOf(
            "合計",
            "お買上計",
            "税込合計",
            "お会計",
            "ご請求額",
            "支払金額",
            "総計",
            "Total"
        ),
        "km" to listOf(
            "សរុប",
            "សរុបរួម",
            "ទឹកប្រាក់សរុប",
            "Total"
        ),
        "kn" to listOf(
            "ಒಟ್ಟು",
            "ಒಟ್ಟು ಮೊತ್ತ",
            "Total",
            "Grand Total",
            "Net Amount"
        ),
        "ko" to listOf(
            "합계",
            "결제금액",
            "총액",
            "합계금액",
            "받을금액",
            "청구금액",
            "총계",
            "Total"
        ),
        "mk" to listOf(
            "Вкупно",
            "Вкупен промет",
            "Вкупен износ",
            "За плаќање",
            "Тотал"
        ),
        "ms" to listOf(
            "Jumlah",
            "Jumlah besar",
            "Jumlah perlu dibayar",
            "Total",
            "Grand Total"
        ),
        "nb" to listOf(
            "Totalt",
            "Sum",
            "Å betale",
            "Totalbeløp",
            "Beløp",
            "Total"
        ),
        "nl" to listOf(
            "Totaal",
            "Te betalen",
            "Eindtotaal",
            "Bedrag",
            "Som",
            "Betaald"
        ),
        "pl" to listOf(
            "Suma",
            "Do zapłaty",
            "Razem",
            "Łącznie",
            "Total"
        ),
        "pt" to listOf(
            "Total",
            "Total a pagar",
            "Valor total",
            "A pagar",
            "Montante"
        ),
        "pt-BR" to listOf(
            "Total",
            "Valor total",
            "Valor a pagar",
            "Total a pagar",
            "A pagar"
        ),
        "ro" to listOf(
            "Total",
            "Total de plată",
            "De plată",
            "Total general",
            "Sumă"
        ),
        "ru" to listOf(
            "Итого",
            "Итог",
            "Всего",
            "К оплате",
            "Сумма"
        ),
        "si" to listOf(
            "මුළු එකතුව",
            "එකතුව",
            "මුළු මුදල",
            "Total",
            "Grand Total"
        ),
        "sk" to listOf(
            "Spolu",
            "Celkom",
            "K úhrade",
            "Na úhradu",
            "Celková suma",
            "Suma",
            "Total"
        ),
        "sr" to listOf(
            "Укупно",
            "Укупан износ",
            "За уплату",
            "Свеукупно",
            "Тотал"
        ),
        "sr-Latn" to listOf(
            "Ukupno",
            "Ukupan iznos",
            "Za uplatu",
            "Sveukupno",
            "Total"
        ),
        "sv" to listOf(
            "Totalt",
            "Att betala",
            "Summa",
            "Totalsumma",
            "Total",
            "Belopp"
        ),
        "ta" to listOf(
            "மொத்தம்",
            "மொத்த தொகை",
            "நிகர தொகை",
            "Total",
            "Grand Total"
        ),
        "te" to listOf(
            "మొత్తం",
            "మొత్తం చెల్లించవలసినది",
            "Total",
            "Grand Total",
            "Net Amount"
        ),
        "th" to listOf(
            "รวมทั้งสิ้น",
            "ยอดสุทธิ",
            "รวมสุทธิ",
            "ยอดรวม",
            "รวม",
            "สุทธิ",
            "Total",
            "Grand Total"
        ),
        "tr" to listOf(
            "Toplam",
            "Genel toplam",
            "Ödenecek tutar",
            "Ödenecek"
        ),
        "uk" to listOf(
            "Всього",
            "Усього",
            "До сплати",
            "Сума",
            "Разом",
            "Підсумок"
        ),
        "ur" to listOf(
            "کل",
            "کل رقم",
            "مجموعی رقم",
            "قابل ادائیگی",
            "Total",
            "Grand Total",
            "Net Amount"
        ),
        "vi" to listOf(
            "Tổng",
            "Tổng cộng",
            "Thành tiền",
            "Tổng tiền",
            "Thanh toán",
            "Total"
        ),
        "zh" to listOf(
            "合计",
            "总计",
            "总金额",
            "实付",
            "应付",
            "实收",
            "Total"
        ),
        "zh-HK" to listOf(
            "合計",
            "總計",
            "總金額",
            "總數",
            "實付",
            "應付",
            "Total"
        ),
        "zh-TW" to listOf(
            "合計",
            "總計",
            "總金額",
            "總額",
            "應付金額",
            "實付金額",
            "應付",
            "實付",
            "Total"
        ),
        "zh-Hant" to listOf(
            "合計",
            "總計",
            "總金額",
            "總額",
            "應付金額",
            "實付金額",
            "應付",
            "實付",
            "Total"
        )
    )

    fun forLocale(locale: Locale): List<String> {
        val lang = when (val raw = locale.language.lowercase(Locale.ROOT)) {
            "iw" -> "he"
            "in" -> "id"
            "no" -> "nb"
            else -> raw
        }
        val script = locale.script
        val country = locale.country.uppercase(Locale.ROOT)
        return listOfNotNull(
            "$lang-$script-$country".takeIf { script.isNotEmpty() && country.isNotEmpty() },
            "$lang-$country".takeIf { country.isNotEmpty() },
            "$lang-$script".takeIf { script.isNotEmpty() },
            lang
        ).firstNotNullOfOrNull(BY_TAG::get) ?: DEFAULT
    }

    /**
     * Exact historical values previously stored in strings_ocr.xml that PreferencesOcrFragment
     * auto-persisted into SharedPreferences when users opened the OCR settings screen.
     */
    @Suppress("StringShouldBeRawString")
    val LEGACY_DEFAULTS: Set<String> = setOf(
        "Total",
        "الإجمالي",
        "общо\nобща сума",
        "Celkem",
        "I alt",
        "Total\nSumme\nZu zahlen\nZahlbetrag\nEndsumme\nGesamtbetrag",
        "Σύνολο\nΣΥΝΟΛΟ",
        "Guztira",
        "Total\nNet a payer\nTOT TTC",
        "Ukupno",
        "Összesen",
        "Totale\nTot",
        "סה\"כ",
        "合計",
        "សរុប",
        "ಒಟ್ಟು",
        "총계",
        "Jumlah",
        "Totaal\nBedrag\nEindtotaal\nSom\nBetaald",
        "Suma",
        "Итого",
        "මුළු එකතුව",
        "மொத்தம்",
        "மொத்தம்",
        "Toplam",
        "Всього",
        "Tổng",
        "总金额",
        "總金額"
    )
}
