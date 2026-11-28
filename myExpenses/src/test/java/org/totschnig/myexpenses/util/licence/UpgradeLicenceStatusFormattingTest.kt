package org.totschnig.myexpenses.util.licence

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.totschnig.myexpenses.R

@RunWith(RobolectricTestRunner::class)
class UpgradeLicenceStatusFormattingTest {

    @Test
    @Config(qualifiers = "en")
    fun upgradeLicenceStatus_inLtrLocale_usesRightArrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val fromText = context.getString(LicenceStatus.CONTRIB.resId)
        val toText = context.getString(LicenceStatus.EXTENDED.resId)
        val result = context.getString(R.string.upgrade_licence_status, fromText, toText)

        assertThat(result).isEqualTo("Contrib Key → Extended Key")
    }

    @Test
    @Config(qualifiers = "ar")
    fun upgradeLicenceStatus_inArabic_formatsFromContribToExtendedWithLeftArrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val fromText = context.getString(LicenceStatus.CONTRIB.resId)
        val toText = context.getString(LicenceStatus.EXTENDED.resId)
        val result = context.getString(R.string.upgrade_licence_status, fromText, toText)

        assertThat(fromText).isEqualTo("مفتاح المساهمة")
        assertThat(toText).isEqualTo("مفتاح موسع")
        assertThat(result).isEqualTo("مفتاح المساهمة ← مفتاح موسع")
    }
}
