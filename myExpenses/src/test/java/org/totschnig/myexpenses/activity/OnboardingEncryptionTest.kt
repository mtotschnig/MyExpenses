package org.totschnig.myexpenses.activity

import android.accounts.AccountManager
import android.app.Activity
import android.content.ComponentName
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteConstraintException
import android.os.Bundle
import android.widget.CheckBox
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.TestMyApplication
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.findAccountByUuid
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.db2.requireAccountTypeForSync
import org.totschnig.myexpenses.db2.toContentValues
import org.totschnig.myexpenses.dialog.RestoreFromCloudDialogFragment
import org.totschnig.myexpenses.feature.BankingFeature
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.model.DEFAULT_FRACTION_DIGITS
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.provider.DbUtils
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.TABLE_CURRENCIES
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.getIntOrNull
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.viewmodel.OnboardingPath
import org.totschnig.myexpenses.viewmodel.OnboardingStep
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.RestoreViewModel
import org.totschnig.myexpenses.viewmodel.SyncViewModel

@RunWith(AndroidJUnit4::class)
@Suppress("LongMethod", "LargeClass")
class OnboardingEncryptionTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testApp: TestMyApplication
        get() = targetContext.applicationContext as TestMyApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(testApp)
    }

    @After
    fun tearDown() {
        testApp.featureManagerDelegate = null
        testApp.bankingFeatureDelegate = null
        // Work around Robolectric + AndroidViewModelFactory retaining the first test's Application
        ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    ViewModelProvider.AndroidViewModelFactory::class.java.isAssignableFrom(
                        it.type
                    )
            }?.apply {
                isAccessible = true
                set(null, null)
            }
    }

    @Test
    fun safeguardsPromptsBeforeDownloadingSqlCryptAndResumesOnce() {
        var sqlCryptInstalled = false
        var initActivityCalls = 0
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun initActivity(activity: Activity) {
                initActivityCalls++
            }

            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT || sqlCryptInstalled

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            composeTestRule.onNodeWithTag(TestTags.Onboarding.START_FRESH)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            // Toggling encryption must not request :sqlcrypt or mutate ENCRYPT_DATABASE eagerly
            assertThat(requestedFeatures).isEmpty()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.encryptDatabase).isFalse()
            }

            val nextButton = composeTestRule.onNodeWithTag(TestTags.Onboarding.SAFEGUARDS_NEXT)
            nextButton.performScrollTo().performClick()
            composeTestRule.waitForIdle()

            // Confirmation dialog appears; dismissing cancels without downloading
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.onboarding_sqlcrypt_download_title)
            ).assertExists()
            composeTestRule.onNodeWithText(targetContext.getString(android.R.string.cancel))
                .performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).isEmpty()
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.currentStep)
                    .isInstanceOf(OnboardingStep.Safeguards::class.java)
            }

            // Clicking Next again and confirming requests :sqlcrypt and disables Next
            nextButton.performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(targetContext.getString(R.string.action_download))
                .performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            nextButton.assertIsNotEnabled()

            // Error for an unrelated feature does not clear pending SQLCRYPT continuation
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Dropbox failed"), Feature.DROPBOX)
            }
            composeTestRule.waitForIdle()
            nextButton.assertIsNotEnabled()

            // SQLCRYPT error clears pending continuation so user can retry or disable encryption
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            nextButton.assertIsEnabled()

            // Confirming again queues continuation and survives activity recreation
            nextButton.performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(targetContext.getString(R.string.action_download))
                .performClick()
            composeTestRule.waitForIdle()
            nextButton.assertIsNotEnabled()

            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()
            assertThat(initActivityCalls).isEqualTo(1) // attachBaseContext only
            nextButton.assertIsNotEnabled()

            // Once SQLCRYPT is installed, recreating advances to ManualAccountSetup exactly once
            sqlCryptInstalled = true
            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()

            assertThat(initActivityCalls).isEqualTo(2) // attachBaseContext + onSqlCryptReady
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.currentStep)
                    .isEqualTo(OnboardingStep.ManualAccountSetup)
                // ENCRYPT_DATABASE is still untouched until Get Started commits
                assertThat(activity.prefHandler.encryptDatabase).isFalse()

                // Extra onFeatureAvailable callback must not replay continuation
                initActivityCalls = 0
                activity.onFeatureAvailable(Feature.SQLCRYPT)
                assertThat(initActivityCalls).isEqualTo(1) // BaseActivity.onFeatureAvailable only
            }
        }
    }

    @Test
    fun restorePathIsIsolatedFromSafeguardsAndPromptsForSqlCrypt() {
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            // Open Welcome split menu and choose Restore a backup
            composeTestRule.onNodeWithTag(TestTags.Onboarding.PATH_MENU).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.onboarding_path_restore_backup)
            ).performClick()
            composeTestRule.waitForIdle()

            // Enable encryption on Restore step; must not touch PrefKey.ENCRYPT_DATABASE or Safeguards
            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.currentStep).isEqualTo(OnboardingStep.RestoreBackup)
                assertThat(vm.uiState.value.restore.encryptDatabase).isTrue()
                assertThat(vm.uiState.value.safeguards.sqlEncrypt).isFalse()
                assertThat(activity.prefHandler.encryptDatabase).isFalse()
                activity.setupFromBackup("test-sync-account", "backup.zip", null)
            }
            composeTestRule.waitForIdle()

            // Confirmation dialog appears before requesting :sqlcrypt
            assertThat(requestedFeatures).isEmpty()
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.onboarding_sqlcrypt_download_title)
            ).assertExists()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.action_download))
                .performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.awaitingSqlCrypt).isTrue()
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(activity.prefHandler.encryptDatabase).isFalse()

                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
                assertThat(vm.uiState.value.awaitingSqlCrypt).isFalse()
            }
        }
    }

    @Test
    fun syncPathPromptsForSqlCryptAtSafeguardsAndResetsUncompletedDbOnSave() {
        var sqlCryptInstalled = false
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT || sqlCryptInstalled

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            composeTestRule.onNodeWithTag(TestTags.Onboarding.PATH_MENU).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.onboarding_path_sync_cloud)
            ).performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.SAFEGUARDS_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.action_download))
                .performClick()
            composeTestRule.waitForIdle()
            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)

            sqlCryptInstalled = true
            scenario.onActivity { activity ->
                activity.onFeatureAvailable(Feature.SQLCRYPT)
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.currentStep)
                    .isEqualTo(OnboardingStep.SyncBackendSelect)
            }
        }

        // Verify saveSyncAccountsForSetup wipes any prior uncompleted DB before inserting
        val repository = testApp.appComponent.repository()
        val accountType = repository.requireAccountTypeForSync(PREDEFINED_NAME_CASH)
        repository.createAccount(
            Account(
                label = "Stale Uncompleted Account",
                currency = "EUR",
                type = accountType,
                uuid = "stale-account-uuid"
            )
        )
        assertThat(repository.findAccountByUuid("stale-account-uuid")).isNotNull()

        val syncViewModel = object : SyncViewModel(testApp) {
            fun saveSetupForTest(accounts: List<Account>) {
                saveSyncAccountsForSetup(accounts)
            }
        }
        testApp.appComponent.inject(syncViewModel)
        syncViewModel.saveSetupForTest(
            listOf(
                Account(
                    label = "Fresh Sync Account",
                    currency = "USD",
                    type = AccountType.CASH,
                    uuid = "fresh-sync-uuid",
                    syncAccountName = "backend-a"
                )
            )
        )

        assertThat(repository.findAccountByUuid("stale-account-uuid")).isNull()
        val savedId = repository.findAccountByUuid("fresh-sync-uuid")
        assertThat(savedId).isNotNull()
        assertThat(repository.loadAccount(savedId!!)!!.label).isEqualTo("Fresh Sync Account")
    }

    @Test
    fun creatingCommodityAccountBeforeOnboardingCompletesPreservesFractionDigits() {
        val prefHandler = testApp.appComponent.prefHandler()
        val currencyContext = testApp.appComponent.currencyContext()
        val repository = testApp.appComponent.repository()

        assertThat(prefHandler.isOnboardingCompleted).isFalse()

        // Lookup before DB is opened returns an uncached fallback
        assertThat(currencyContext["XAU"].databaseId).isEqualTo(-1L)

        // Creating an account opens the DB while onboarding is still incomplete (as in sync import)
        val accountType = repository.requireAccountTypeForSync(PREDEFINED_NAME_CASH)
        repository.createAccount(
            Account(
                label = "Gold",
                currency = "XAU",
                type = accountType
            )
        )

        assertThat(prefHandler.isOnboardingCompleted).isFalse()
        val xau = currencyContext["XAU"]
        assertThat(xau.fractionDigits).isEqualTo(DEFAULT_FRACTION_DIGITS)
        assertThat(xau.commodityType).isEqualTo(CommodityType.COMMODITY)

        testApp.contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            arrayOf(KEY_FRACTION_DIGITS),
            "$KEY_CODE = ?",
            arrayOf("XAU"),
            null
        )!!.use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getIntOrNull(KEY_FRACTION_DIGITS)).isEqualTo(DEFAULT_FRACTION_DIGITS)
        }
    }

    @Test
    fun failedRestorePreservesEncryptionPreferenceAndPropagatesFailure() {
        WorkManagerTestInitHelper.initializeTestWorkManager(testApp)
        val prefHandler = testApp.appComponent.prefHandler()
        val dataDir = File(testApp.filesDir.parentFile!!, "databases").apply { mkdirs() }
        val plaintextDb = File(dataDir, "data")
        val encryptedDb = File(dataDir, "data.enc")
        val tempPlaintextDb = File(dataDir, "data.restore.tmp")

        // Create a real SQLite backup file, then reset to an encrypted-only state
        testApp.appComponent.repository().requireAccountTypeForSync(PREDEFINED_NAME_CASH)
        val validBackup = File(testApp.cacheDir, "valid-backup.db")
        plaintextDb.copyTo(validBackup, overwrite = true)
        testApp.contentResolver.acquireContentProviderClient(
            TransactionProvider.AUTHORITY
        )!!.let { client ->
            try {
                // Close helper via a no-op failed restore before removing plaintextDb
                val unreadableDir = File(testApp.cacheDir, "unreadable-dir").apply { mkdirs() }
                assertThat(
                    (client.localContentProvider as TransactionProvider).restore(
                        unreadableDir,
                        encrypt = false
                    )
                ).isFalse()
            } finally {
                client.release()
            }
        }
        plaintextDb.delete()
        encryptedDb.writeText("encrypted-db")
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        // Pass an existing directory so backupFile.exists() is true while FileCopyUtils.copy() fails
        val unreadableBackup = File(testApp.cacheDir, "unreadable-backup-dir").apply { mkdirs() }

        assertThat(DbUtils.restore(testApp, unreadableBackup, encrypt = false)).isFalse()
        assertThat(prefHandler.encryptDatabase).isTrue()
        assertThat(encryptedDb.exists()).isTrue()
        assertThat(plaintextDb.exists()).isFalse()
        assertThat(tempPlaintextDb.exists()).isFalse()

        // A succeeding plaintext restore replaces the DB, removes stale sidecars, and updates ENCRYPT_DATABASE
        val journalFile = File(plaintextDb.parentFile, "${plaintextDb.name}-journal").apply {
            writeText("stale-journal")
        }
        val walFile = File(plaintextDb.parentFile, "${plaintextDb.name}-wal").apply {
            writeText("stale-wal")
        }
        val shmFile = File(plaintextDb.parentFile, "${plaintextDb.name}-shm").apply {
            writeText("stale-shm")
        }
        assertThat(DbUtils.restore(testApp, validBackup, encrypt = false)).isTrue()
        assertThat(prefHandler.encryptDatabase).isFalse()
        assertThat(plaintextDb.exists()).isTrue()
        assertThat(tempPlaintextDb.exists()).isFalse()
        assertThat(journalFile.exists()).isFalse()
        assertThat(walFile.exists()).isFalse()
        assertThat(shmFile.exists()).isFalse()

        // A failed encrypted restore (:sqlcrypt absent in unit tests) leaves ENCRYPT_DATABASE unchanged
        assertThat(DbUtils.restore(testApp, validBackup, encrypt = true)).isFalse()
        assertThat(prefHandler.encryptDatabase).isFalse()
    }

    @Test
    fun failingFractionDigitsStoreRollsBackAccountCreationAtomically() {
        val repository = testApp.appComponent.repository()
        val accountType = repository.requireAccountTypeForSync(PREDEFINED_NAME_CASH)

        val client = testApp.contentResolver.acquireContentProviderClient(
            TransactionProvider.AUTHORITY
        )!!
        val db = try {
            (client.localContentProvider as TransactionProvider).helper.writableDatabase
        } finally {
            client.release()
        }

        // Force storeFractionDigits() inside TransactionProvider.insert(ACCOUNTS) to fail
        db.execSQL(
            """
            CREATE TEMP TRIGGER fail_currency_fraction_digits_update
            BEFORE UPDATE ON $TABLE_CURRENCIES
            BEGIN
                SELECT RAISE(ABORT, 'simulated fraction digits failure');
            END
            """.trimIndent()
        )

        val account = Account(
            label = "First Account",
            currency = "XAU",
            openingBalance = 5000L,
            type = accountType
        )
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(TransactionProvider.ACCOUNTS_URI)
                .withValues(
                    account.toContentValues().apply {
                        put(KEY_UUID, "atomic-rollback-uuid")
                    }
                )
                .build()
        )

        assertThrows(SQLiteConstraintException::class.java) {
            testApp.contentResolver.applyBatch(TransactionProvider.AUTHORITY, ops)
        }
        testApp.contentResolver.query(
            TransactionProvider.ACCOUNTS_URI,
            arrayOf(KEY_UUID),
            null,
            null,
            null
        )!!.use { cursor ->
            assertThat(cursor.count).isEqualTo(0)
        }

        // Drop the trigger and retry: exactly one account is created with precision stored
        db.execSQL("DROP TRIGGER fail_currency_fraction_digits_update")
        testApp.contentResolver.applyBatch(TransactionProvider.AUTHORITY, ops)

        testApp.contentResolver.query(
            TransactionProvider.ACCOUNTS_URI,
            arrayOf(KEY_UUID),
            null,
            null,
            null
        )!!.use { cursor ->
            assertThat(cursor.count).isEqualTo(1)
        }
        testApp.contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            arrayOf(KEY_FRACTION_DIGITS),
            "$KEY_CODE = ?",
            arrayOf("XAU"),
            null
        )!!.use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getIntOrNull(KEY_FRACTION_DIGITS)).isEqualTo(DEFAULT_FRACTION_DIGITS)
        }
    }

    @Test
    fun resetUncompletedDatabaseClearsInterruptedSetupAndRefusesAfterCompletion() {
        val prefHandler = testApp.appComponent.prefHandler()
        val repository = testApp.appComponent.repository()
        val accountType = repository.requireAccountTypeForSync(PREDEFINED_NAME_CASH)

        // Simulate interrupted earlier setup that created a plaintext DB (and stale encrypted file)
        repository.createAccount(
            Account(
                label = "Interrupted Cash",
                currency = "EUR",
                openingBalance = 1000L,
                type = accountType,
                uuid = "interrupted-manual-uuid"
            )
        )
        val dataDir = File(testApp.filesDir.parentFile!!, "databases")
        val staleEncryptedDb = File(dataDir, "data.enc").apply { writeText("stale-enc") }
        assertThat(prefHandler.isOnboardingCompleted).isFalse()

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .saveAccountAndComplete(
                        Account(
                            label = "Retried Gold",
                            currency = "XAU",
                            openingBalance = 2500L,
                            type = AccountType.CASH
                        )
                    )
            }
            composeTestRule.waitForIdle()
        }

        assertThat(prefHandler.isOnboardingCompleted).isTrue()
        assertThat(staleEncryptedDb.exists()).isFalse()
        assertThat(repository.findAccountByUuid("interrupted-manual-uuid")).isNull()

        testApp.contentResolver.query(
            TransactionProvider.ACCOUNTS_URI,
            arrayOf(KEY_UUID),
            null,
            null,
            null
        )!!.use { cursor ->
            assertThat(cursor.count).isEqualTo(1)
            assertThat(cursor.moveToFirst()).isTrue()
            val savedUuid = cursor.getString(0)
            val savedId = repository.findAccountByUuid(savedUuid)!!
            val savedAccount = repository.loadAccount(savedId)!!
            assertThat(savedAccount.label).isEqualTo("Retried Gold")
            assertThat(savedAccount.currency).isEqualTo("XAU")
            assertThat(savedAccount.openingBalance).isEqualTo(2500L)
        }

        // Once onboarding is completed, resetUncompletedDatabase must refuse to touch the DB
        assertThrows(IllegalStateException::class.java) {
            DbUtils.resetUncompletedDatabase(testApp)
        }
    }

    @Test
    fun bankingPathShowsTrialSubtitleWithoutStartingTrialClock() {
        val prefHandler = testApp.appComponent.prefHandler()

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .selectPath(OnboardingPath.BANKING)
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(
                ContribFeature.BANKING.fullInfo(targetContext)
            ).assertExists()
            assertThat(prefHandler.isSet(ContribFeature.BANKING.prefKey)).isFalse()

            // Switching to Start fresh does not show the Banking trial subtitle
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .selectPath(OnboardingPath.MANUAL)
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(
                ContribFeature.BANKING.fullInfo(targetContext)
            ).assertDoesNotExist()
        }
    }

    @Test
    fun newlyAddedSyncBackendAppearsWhenSwitchingFromRestoreToSync() {
        val newBackendName = "WebDAV - test-newly-added"
        val accountManager = AccountManager.get(targetContext)
        val newAccount = GenericAccountService.getAccount(newBackendName)

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            try {
                // Start in Restore Backup path before the backend exists
                scenario.onActivity { activity ->
                    ViewModelProvider(activity)[OnboardingViewModel::class.java]
                        .selectPath(OnboardingPath.RESTORE)
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithText(newBackendName).assertDoesNotExist()

                // Simulate adding a sync backend during Restore that turns out to have no backups
                accountManager.addAccountExplicitly(newAccount, null, null)
                scenario.onActivity { activity ->
                    activity.onReceiveSyncAccountData(
                        SyncViewModel.SyncAccountData(
                            accountName = newBackendName,
                            remoteAccounts = emptyList(),
                            backups = emptyList(),
                            localAccountsNotSynced = emptyList()
                        )
                    )
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithText(newBackendName).assertExists()

                // Switch to Sync from cloud -> Safeguards -> SyncBackendSelect: account must be listed
                scenario.onActivity { activity ->
                    val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    vm.selectPath(OnboardingPath.SYNC)
                    vm.navigateToStep(OnboardingStep.SyncBackendSelect)
                }
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithText(newBackendName).assertExists()
            } finally {
                accountManager.removeAccountExplicitly(newAccount)
            }
        }
    }

    @Test
    fun bankingPathEmbedsSetupStepInlineAndDefersDbWriteUntilLoad() {
        val prefHandler = testApp.appComponent.prefHandler()
        var capturedOnBeforeDbWrite: ((() -> Unit) -> Unit)? = null
        var capturedOnComplete: (() -> Unit)? = null
        var capturedOnBusyChanged: ((Boolean) -> Unit)? = null
        var loadInvoked = false

        testApp.bankingFeatureDelegate = object : BankingFeature {
            override val onboardingStepRenderer: (
            @androidx.compose.runtime.Composable (
                onBeforeDbWrite: (() -> Unit) -> Unit,
                onComplete: () -> Unit,
                onBusyChanged: (Boolean) -> Unit,
                onShowMessage: (String, () -> Unit) -> Unit
            ) -> Unit
            ) = { onBeforeDbWrite, onComplete, onBusyChanged, _ ->
                capturedOnBeforeDbWrite = onBeforeDbWrite
                capturedOnComplete = onComplete
                capturedOnBusyChanged = onBusyChanged
                Button(onClick = { onBeforeDbWrite { loadInvoked = true } }) {
                    Text("Fake Bank Load")
                }
            }
        }

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .selectPath(OnboardingPath.BANKING)
            }
            composeTestRule.waitForIdle()

            // Toggle auto-backup on in Safeguards and advance to BankingSetup
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.pref_auto_backup_title)
            ).performScrollTo().performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.SAFEGUARDS_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            // Inline step is rendered inside OnboardingScreen, and preferences are not committed yet
            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.add_new_bank)
            ).assertExists()
            composeTestRule.onNodeWithText("Fake Bank Load").assertExists()
            assertThat(prefHandler.getBoolean(PrefKey.AUTO_BACKUP, false)).isFalse()
            assertThat(prefHandler.isOnboardingCompleted).isFalse()

            // While Banking step reports busy, back navigation is blocked
            scenario.onActivity { activity ->
                capturedOnBusyChanged!!.invoke(true)
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.navigateBack()).isTrue()
                assertThat(vm.uiState.value.currentStep).isEqualTo(OnboardingStep.BankingSetup)
                capturedOnBusyChanged.invoke(false)
            }
            composeTestRule.waitForIdle()

            // Submitting bank credentials applies safeguards before running the bank load
            composeTestRule.onNodeWithText("Fake Bank Load").performClick()
            composeTestRule.waitForIdle()
            assertThat(capturedOnBeforeDbWrite).isNotNull()
            assertThat(loadInvoked).isTrue()
            assertThat(prefHandler.getBoolean(PrefKey.AUTO_BACKUP, false)).isTrue()

            // Completing import commits ONBOARDING_COMPLETED
            scenario.onActivity {
                capturedOnComplete!!.invoke()
            }
            composeTestRule.waitForIdle()
            assertThat(prefHandler.isOnboardingCompleted).isTrue()
        }
    }

    @Test
    fun cloudLookupBlocksNavigationAndBindsDialogToAccountName() {
        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .selectPath(OnboardingPath.RESTORE)
            }
            composeTestRule.waitForIdle()

            // While a cloud lookup is in progress, onboarding is busy and Back is blocked
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                activity.onCloudLookupStateChanged(true)
                assertThat(vm.uiState.value.cloudLookupBusy).isTrue()
                assertThat(vm.uiState.value.isBusy).isTrue()
                assertThat(vm.navigateBack()).isTrue()
                assertThat(vm.uiState.value.currentStep).isEqualTo(OnboardingStep.RestoreBackup)

                // Finishing the lookup clears busy and opens a dialog bound to its accountName
                activity.onCloudLookupStateChanged(false)
                activity.onReceiveSyncAccountData(
                    SyncViewModel.SyncAccountData(
                        accountName = "active-backend",
                        remoteAccounts = emptyList(),
                        backups = listOf("active-backup.zip"),
                        localAccountsNotSynced = emptyList()
                    )
                )
            }
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.cloudLookupBusy).isFalse()
                val dialog = activity.supportFragmentManager.findFragmentByTag(
                    RestoreActivity.FRAGMENT_TAG_RESTORE
                )
                assertThat(dialog).isNotNull()
                assertThat(dialog!!.requireArguments().getString("accountName"))
                    .isEqualTo("active-backend")
            }
        }
    }

    @Test
    fun restoredCloudDialogIsDismissedAfterProcessDeathButKeptOnRotation() {
        // 1. Rotation preserves ViewModel state (RestoreBackup + encryptDatabase = true) and dialog
        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                vm.selectPath(OnboardingPath.RESTORE)
                vm.setRestoreEncryptDatabase(true)
                RestoreFromCloudDialogFragment.newInstance(
                    "test-backend",
                    listOf("backup.zip"),
                    emptyList()
                ).show(activity.supportFragmentManager, RestoreActivity.FRAGMENT_TAG_RESTORE)
            }
            composeTestRule.waitForIdle()

            scenario.recreate()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.currentStep).isEqualTo(OnboardingStep.RestoreBackup)
                assertThat(vm.uiState.value.restore.encryptDatabase).isTrue()
                assertThat(
                    activity.supportFragmentManager.findFragmentByTag(
                        RestoreActivity.FRAGMENT_TAG_RESTORE
                    )
                ).isNotNull()
            }
        }

        // 2. Process death resets ViewModel to Welcome, so the restored dialog must be dismissed
        val controller1 = Robolectric.buildActivity(OnboardingActivity::class.java)
            .create()
            .start()
            .resume()
        val firstActivity = controller1.get()
        val firstVm = ViewModelProvider(firstActivity)[OnboardingViewModel::class.java]
        firstVm.selectPath(OnboardingPath.RESTORE)
        firstVm.setRestoreEncryptDatabase(true)
        RestoreFromCloudDialogFragment.newInstance(
            "test-backend",
            listOf("backup.zip"),
            emptyList()
        ).show(firstActivity.supportFragmentManager, RestoreActivity.FRAGMENT_TAG_RESTORE)
        firstActivity.supportFragmentManager.executePendingTransactions()

        val savedState = Bundle()
        controller1.pause().saveInstanceState(savedState).stop().destroy()

        val controller2 = Robolectric.buildActivity(OnboardingActivity::class.java)
            .create(savedState)
            .start()
            .resume()
        val restoredActivity = controller2.get()
        restoredActivity.supportFragmentManager.executePendingTransactions()
        val restoredVm = ViewModelProvider(restoredActivity)[OnboardingViewModel::class.java]
        assertThat(restoredVm.uiState.value.currentStep).isEqualTo(OnboardingStep.Welcome)
        assertThat(restoredVm.uiState.value.restore.encryptDatabase).isFalse()
        assertThat(
            restoredActivity.supportFragmentManager.findFragmentByTag(
                RestoreActivity.FRAGMENT_TAG_RESTORE
            )
        ).isNull()
        controller2.pause().stop().destroy()
    }

    @Test
    fun backupRestoreOnlyTrustsEncryptExtraFromOnboardingActivity() {
        val prefHandler = testApp.appComponent.prefHandler()
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        // 1. Untrusted caller (null or external component) cannot override encryption via KEY_ENCRYPT
        val untrustedIntent = Intent(targetContext, BackupRestoreActivity::class.java).apply {
            action = BackupRestoreActivity.ACTION_RESTORE
            putExtra(RestoreViewModel.KEY_ENCRYPT, false)
        }
        val untrustedController =
            Robolectric.buildActivity(BackupRestoreActivity::class.java, untrustedIntent)
        Shadows.shadowOf(untrustedController.get()).setCallingActivity(
            ComponentName("com.example.external", "com.example.external.MaliciousActivity")
        )
        untrustedController.create().start().resume()
        val untrustedActivity = untrustedController.get()
        untrustedActivity.supportFragmentManager.executePendingTransactions()
        assertThat(untrustedActivity.explicitEncryptChoice).isNull()
        val untrustedDialog = untrustedActivity.supportFragmentManager.findFragmentByTag(
            RestoreActivity.FRAGMENT_TAG_RESTORE
        ) as org.totschnig.myexpenses.dialog.BackupSourcesDialogFragment
        val untrustedCheckbox =
            untrustedDialog.dialog!!.findViewById<CheckBox>(R.id.encrypt_database)
        assertThat(untrustedCheckbox.visibility).isEqualTo(android.view.View.VISIBLE)
        assertThat(untrustedCheckbox.isChecked).isTrue()
        untrustedController.pause().stop().destroy()

        // 2. OnboardingActivity caller's explicit KEY_ENCRYPT is honored and hides the checkbox
        val onboardingIntent = Intent(targetContext, BackupRestoreActivity::class.java).apply {
            action = BackupRestoreActivity.ACTION_RESTORE
            putExtra(RestoreViewModel.KEY_ENCRYPT, false)
        }
        val onboardingController =
            Robolectric.buildActivity(BackupRestoreActivity::class.java, onboardingIntent)
        Shadows.shadowOf(onboardingController.get()).setCallingActivity(
            ComponentName(targetContext, OnboardingActivity::class.java)
        )
        onboardingController.create().start().resume()
        val onboardingActivity = onboardingController.get()
        onboardingActivity.supportFragmentManager.executePendingTransactions()
        assertThat(onboardingActivity.explicitEncryptChoice).isFalse()
        val onboardingDialog = onboardingActivity.supportFragmentManager.findFragmentByTag(
            RestoreActivity.FRAGMENT_TAG_RESTORE
        ) as org.totschnig.myexpenses.dialog.BackupSourcesDialogFragment
        val onboardingCheckbox =
            onboardingDialog.dialog!!.findViewById<CheckBox>(R.id.encrypt_database)
        assertThat(onboardingCheckbox.visibility).isEqualTo(android.view.View.GONE)
        onboardingController.pause().stop().destroy()
    }
}
