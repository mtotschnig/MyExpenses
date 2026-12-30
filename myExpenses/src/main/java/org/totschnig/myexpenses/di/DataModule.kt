package org.totschnig.myexpenses.di

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.preference.PreferenceManager
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import dagger.Module
import dagger.Provides
import java.io.File
import javax.inject.Named
import javax.inject.Singleton
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefHandlerImpl
import org.totschnig.myexpenses.preference.SecurePreferenceDataStore
import org.totschnig.myexpenses.provider.DATABASE_VERSION
import org.totschnig.myexpenses.provider.DatabaseVersionPeekHelper
import org.totschnig.myexpenses.provider.TransactionDatabase
import org.totschnig.myexpenses.retrofit.ExchangeRateService
import org.totschnig.myexpenses.util.ExchangeRateHandler
import timber.log.Timber

interface SqlCryptProvider {
    fun provideEncryptedDatabase(context: Context): SupportSQLiteOpenHelper.Factory

    fun decrypt(context: Context, encrypted: SupportSQLiteDatabase, backupDb: File)

    fun encrypt(context: Context, backupFile: File, currentDb: File)
}

@Module
open class DataModule {
    companion object {
        private const val SQLCRYPT_FACTORY_CLASS =
            "org.totschnig.sqlcrypt.SQLiteOpenHelperFactory"

        val isSqlCryptClassAvailable: Boolean
            get() = try {
                Class.forName(SQLCRYPT_FACTORY_CLASS, false, DataModule::class.java.classLoader)
                true
            } catch (_: ClassNotFoundException) {
                false
            }

        val cryptProvider: SqlCryptProvider by lazy {
            Class.forName(SQLCRYPT_FACTORY_CLASS)
                .getDeclaredConstructor().newInstance() as SqlCryptProvider
        }
    }

    open val databaseName = "data"

    open val uiSettingsName = "UI-Settings"

    @Provides
    @Named(AppComponent.UI_SETTINGS_DATASTORE_NAME)
    @Singleton
    open fun provideUiSettingsDataStoreName(): String = uiSettingsName

    @Provides
    @Named(AppComponent.DATABASE_NAME)
    @Singleton
    @JvmSuppressWildcards
    fun provideDatabaseName(): (Boolean) -> String =
        { if (it) "$databaseName.enc" else databaseName }

    @Provides
    @Singleton
    open fun providePrefHandler(
        context: MyApplication,
        sharedPreferences: SharedPreferences
    ): PrefHandler = PrefHandlerImpl(context, sharedPreferences)

    @Singleton
    @Provides
    open fun provideSharedPreferences(
        application: MyApplication
    ): SharedPreferences = PreferenceManager.getDefaultSharedPreferences(application)

    @Singleton
    @Provides
    fun providePreferencesDataStore(
        appContext: MyApplication,
        @Named(AppComponent.UI_SETTINGS_DATASTORE_NAME) uiSettingsDataStoreName: String
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { appContext.preferencesDataStoreFile(uiSettingsDataStoreName) }
    )

    @Provides
    @Singleton
    fun provideSecurePreferenceDataStore(
        context: Context
    ): SecurePreferenceDataStore = SecurePreferenceDataStore(context)

    // deliberately not a singleton, because a new instance should be provided after a restore:
    // https://github.com/mtotschnig/MyExpenses/pull/2147#discussion_r4843179771
    @Provides
    open fun provideSQLiteOpenHelper(
        appContext: MyApplication,
        prefHandler: PrefHandler,
        @Named(AppComponent.DATABASE_NAME) provideDatabaseName: (
            @JvmSuppressWildcards Boolean
        ) -> String
    ): SupportSQLiteOpenHelper {
        val encryptDatabase = prefHandler.encryptDatabase
        Timber.w("building SupportSQLiteOpenHelper (encryptDatabase %b)", encryptDatabase)
        return when {
            encryptDatabase -> cryptProvider.provideEncryptedDatabase(appContext)
            else -> FrameworkSQLiteOpenHelperFactory()
        }.create(
            SupportSQLiteOpenHelper.Configuration.builder(appContext)
                .name(provideDatabaseName(encryptDatabase)).callback(
                    TransactionDatabase(
                        appContext,
                        prefHandler
                    )
                ).build()
        ).also {
            it.setWriteAheadLoggingEnabled(false)
        }
    }

    @Singleton
    @Provides
    open fun providePeekHelper(prefHandler: PrefHandler): DatabaseVersionPeekHelper =
        DatabaseVersionPeekHelper { context, path ->
            runCatching {
                val version = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
                    .use { database ->
                        database.version.also {
                            if (it > DATABASE_VERSION) {
                                throw Throwable(
                                    context.getString(
                                        R.string.restore_cannot_downgrade,
                                        it,
                                        DATABASE_VERSION
                                    )
                                )
                            }
                        }
                    }
                if ((version == 132 || version == 133) && Build.VERSION.SDK_INT == 30) {
                    throw Throwable(
                        "Updating from database schema version 132 or 133 is no longer supported. Please contact support@myexpenses.mobi for assistance."
                    )
                }
                SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use {
                    if (!try {
                            it.isDatabaseIntegrityOk
                        } catch (_: SQLiteDatabaseCorruptException) {
                            false
                        }
                    ) {
                        throw Throwable("Database integrity check failed")
                    }
                }
            }
        }

    @Singleton
    @Provides
    fun provideExchangeRateHandler(
        exchangeRateService: ExchangeRateService,
        repository: Repository,
        prefHandler: PrefHandler,
        currencyContext: CurrencyContext
    ): ExchangeRateHandler = ExchangeRateHandler(
        exchangeRateService,
        repository,
        prefHandler,
        currencyContext
    )
}
