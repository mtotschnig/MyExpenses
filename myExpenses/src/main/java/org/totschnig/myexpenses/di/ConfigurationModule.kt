package org.totschnig.myexpenses.di

import dagger.Module
import dagger.Provides
import javax.inject.Singleton
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.util.config.Configurator

@Module
open class ConfigurationModule {
    @Provides
    @Singleton
    open fun providesConfigurator(prefHandler: PrefHandler): Configurator =
        try {
            Class.forName("org.totschnig.myexpenses.util.config.FirebaseRemoteConfigurator")
                .getConstructor().newInstance() as Configurator
        } catch (_: Exception) {
            Configurator.NO_OP
        }
}
