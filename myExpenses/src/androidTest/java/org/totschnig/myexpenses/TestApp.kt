package org.totschnig.myexpenses

import androidx.core.os.ConfigurationCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAmount
import java.util.Currency
import kotlinx.coroutines.CoroutineDispatcher
import org.totschnig.myexpenses.di.AppComponent
import org.totschnig.myexpenses.di.AppModule
import org.totschnig.myexpenses.di.CrashHandlerModule
import org.totschnig.myexpenses.di.DaggerAppComponent
import org.totschnig.myexpenses.di.UiModule
import org.totschnig.myexpenses.model.DatabaseCurrencyContext
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.testutils.Fixture
import org.totschnig.myexpenses.testutils.MockLicenceModule
import org.totschnig.myexpenses.testutils.TestCoroutineModule
import org.totschnig.myexpenses.testutils.TestDataModule
import org.totschnig.myexpenses.testutils.TestFeatureModule
import org.totschnig.myexpenses.testutils.TestViewModelModule
import org.totschnig.myexpenses.testutils.withEncryption
import org.totschnig.myexpenses.ui.IDiscoveryHelper
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.crashreporting.CrashHandler

class TestApp : MyApplication() {
    lateinit var fixture: Fixture

    var currentTime: Instant = Instant.EPOCH
    private val clock: Clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneId.systemDefault()

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = currentTime
    }

    fun advanceClock(byAmount: TemporalAmount) {
        currentTime += byAmount
    }

    override fun onCreate() {
        super.onCreate()
        fixture = Fixture(InstrumentationRegistry.getInstrumentation())
    }

    override fun buildAppComponent(): AppComponent = DaggerAppComponent.builder()
        .coroutineModule(TestCoroutineModule)
        .viewModelModule(TestViewModelModule)
        .dataModule(TestDataModule { withEncryption })
        .featureModule(TestFeatureModule)
        .crashHandlerModule(object : CrashHandlerModule() {
            override fun providesCrashHandler(prefHandler: PrefHandler) = CrashHandler.NO_OP
        })
        .uiModule(object : UiModule() {
            override fun provideDiscoveryHelper(prefHandler: PrefHandler) =
                IDiscoveryHelper.NO_OP
        })
        .licenceModule(MockLicenceModule(clock))
        .applicationContext(this)
        .appmodule(object : AppModule() {
            override fun provideCurrencyContext(
                application: MyApplication,
                prefHandler: PrefHandler,
                dispatcher: CoroutineDispatcher
            ) = object : DatabaseCurrencyContext(prefHandler, application, dispatcher) {
                override val localCurrency: Currency
                    get() {
                        val locale =
                            ConfigurationCompat.getLocales(application.resources.configuration)
                                .get(0)!!
                        return when (locale.country) {
                            "VI" -> Currency.getInstance("VND")

                            "BG" -> Currency.getInstance("EUR")

                            else -> try {
                                Currency.getInstance(locale)
                            } catch (_: IllegalArgumentException) {
                                Utils.getSaveDefault()
                            }
                        }
                    }
            }
        })
        .build()

    override fun enableStrictMode() {}
}
