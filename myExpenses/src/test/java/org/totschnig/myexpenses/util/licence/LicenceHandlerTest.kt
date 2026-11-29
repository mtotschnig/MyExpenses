@file:Suppress("JUnitMalformedDeclaration")

package org.totschnig.myexpenses.util.licence

import com.google.android.vending.licensing.PreferenceObfuscator
import com.google.common.truth.Truth.assertThat
import junitparams.JUnitParamsRunner
import junitparams.Parameters
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.util.CurrencyFormatter
import org.totschnig.myexpenses.util.crashreporting.CrashHandler

@RunWith(JUnitParamsRunner::class)
class LicenceHandlerTest {
    private lateinit var licenceHandler: LicenceHandler

    @Before
    fun setUp() {
        licenceHandler = LicenceHandler(
            Mockito.mock(MyApplication::class.java),
            Mockito.mock(PreferenceObfuscator::class.java),
            Mockito.mock(CrashHandler::class.java),
            Mockito.mock(PrefHandler::class.java),
            Mockito.mock(Repository::class.java),
            Mockito.mock(CurrencyFormatter::class.java)
        )
    }

    @Test
    @Parameters(
        "null, CONTRIB, false",
        "null, EXTENDED, false",
        "null, PROFESSIONAL, false",
        "CONTRIB, CONTRIB, true",
        "CONTRIB, EXTENDED, false",
        "CONTRIB, PROFESSIONAL, false",
        "EXTENDED, CONTRIB, true",
        "EXTENDED, EXTENDED, true",
        "EXTENDED, PROFESSIONAL, false",
        "PROFESSIONAL, CONTRIB, true",
        "PROFESSIONAL, EXTENDED, true",
        "PROFESSIONAL, PROFESSIONAL, true"
    )
    fun isEnabledFor(hasStatus: String, requestedStatus: String, expected: Boolean) {
        licenceHandler.licenceStatus = parse(hasStatus)
        assertThat(licenceHandler.isEnabledFor(LicenceStatus.valueOf(requestedStatus)))
            .isEqualTo(expected)
    }

    @Test
    @Parameters("null, true", "CONTRIB, true", "EXTENDED, true", "PROFESSIONAL, false")
    fun isUpgradeable(hasStatus: String, expected: Boolean) {
        licenceHandler.licenceStatus = parse(hasStatus)
        assertThat(licenceHandler.isUpgradeable).isEqualTo(expected)
    }

    @Test
    @Parameters(
        "de, true",
        "ch, true",
        "gb, true",
        "GB, true",
        "us, false"
    )
    fun getPaymentOptionsForCountry(country: String, includesInvoice: Boolean) {
        val options = licenceHandler.getPaymentOptions(Package.Contrib, country)
        if (includesInvoice) {
            assertThat(options).containsExactly(
                org.totschnig.myexpenses.R.string.donate_button_paypal,
                org.totschnig.myexpenses.R.string.donate_button_invoice
            ).inOrder()
        } else {
            assertThat(options).containsExactly(
                org.totschnig.myexpenses.R.string.donate_button_paypal
            )
        }
    }

    private fun parse(licenceStatus: String?) = licenceStatus
        .takeIf { it != "null" }
        ?.let { LicenceStatus.valueOf(it) }
}
