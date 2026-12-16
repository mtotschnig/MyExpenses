package org.totschnig.myexpenses.test.screenshots

import androidx.test.filters.LargeTest
import org.junit.Test
import org.totschnig.myexpenses.testutils.TestMain
import org.totschnig.myexpenses.testutils.getBooleanInstrumentationArgument
import org.totschnig.myexpenses.testutils.getInstrumentationArgument

/**
 * When not run from ScreenGrab, it runs with device locale
 */
@LargeTest
class ScreenGrabTest : TestMain(null) {

    override val shouldTakeScreenShot = getBooleanInstrumentationArgument("screenshots")

    @Test
    fun mkScreenshots() {
        val scenario = getInstrumentationArgument("scenario", "1")
        runScenario(scenario)
    }
}
