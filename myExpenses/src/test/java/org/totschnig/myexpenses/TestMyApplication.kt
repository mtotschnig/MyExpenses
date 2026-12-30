package org.totschnig.myexpenses

import android.app.Activity
import android.content.Context
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import org.totschnig.myexpenses.di.AppComponent
import org.totschnig.myexpenses.di.AppModule
import org.totschnig.myexpenses.di.ConfigurationModule
import org.totschnig.myexpenses.di.CoroutineModule
import org.totschnig.myexpenses.di.CrashHandlerModule
import org.totschnig.myexpenses.di.DaggerAppComponent
import org.totschnig.myexpenses.di.FeatureModule
import org.totschnig.myexpenses.di.NoOpTracker
import org.totschnig.myexpenses.di.UiModule
import org.totschnig.myexpenses.feature.BankingFeature
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.testutils.MockLicenceModule
import org.totschnig.myexpenses.ui.IDiscoveryHelper
import org.totschnig.myexpenses.util.ads.AdHandlerFactory
import org.totschnig.myexpenses.util.config.Configurator
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.licence.LicenceHandler
import org.totschnig.myexpenses.util.tracking.Tracker

// Used by Robolectric
class TestMyApplication : MyApplication() {
    var featureManagerDelegate: FeatureManager? = null
    var bankingFeatureDelegate: BankingFeature? = null

    override fun initWorkManager() {
        // Robolectric tests initialize WorkManager via WorkManagerTestInitHelper
    }

    override fun buildAppComponent(): AppComponent = DaggerAppComponent.builder()
        .licenceModule(MockLicenceModule(Clock.systemUTC()))
        .applicationContext(this)
        .uiModule(object : UiModule() {
            override fun provideDiscoveryHelper(prefHandler: PrefHandler) =
                IDiscoveryHelper.NoOp

            override fun provideAdHandlerFactory(
                application: MyApplication,
                prefHandler: PrefHandler,
                userCountry: String,
                licenceHandler: LicenceHandler,
                tracker: Tracker,
                configurator: Configurator
            ) = object : AdHandlerFactory {}
        })
        .crashHandlerModule(object : CrashHandlerModule() {
            override fun providesCrashHandler(prefHandler: PrefHandler) = CrashHandler.NO_OP
        })
        .appmodule(object : AppModule() {
            override fun provideTracker() = NoOpTracker
        })
        .coroutineModule(object : CoroutineModule() {
            override fun provideCoroutineDispatcher() = Dispatchers.Main.immediate
        })
        .configurationModule(object : ConfigurationModule() {
            override fun providesConfigurator(prefHandler: PrefHandler) = Configurator.NO_OP
        })
        .featureModule(object : FeatureModule() {
            override fun provideBankingFeature(): BankingFeature? =
                bankingFeatureDelegate ?: super.provideBankingFeature()

            override fun provideFeatureManager(prefHandler: PrefHandler) =
                object : FeatureManager() {
                    override fun initActivity(activity: Activity) {
                        featureManagerDelegate?.initActivity(activity)
                            ?: super.initActivity(activity)
                    }

                    override fun isFeatureInstalled(feature: Feature, context: Context) =
                        featureManagerDelegate?.isFeatureInstalled(feature, context)
                            ?: super.isFeatureInstalled(feature, context)

                    override fun requestFeature(feature: Feature, context: Context) {
                        featureManagerDelegate?.requestFeature(feature, context)
                            ?: super.requestFeature(feature, context)
                    }
                }
        })
        .build()
}
