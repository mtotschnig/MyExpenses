package org.totschnig.myexpenses.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteConstraintException
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.TestMyApplication
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.findAccountByUuid
import org.totschnig.myexpenses.db2.requireAccountTypeForSync
import org.totschnig.myexpenses.db2.toContentValues
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.DEFAULT_FRACTION_DIGITS
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.getIntOrNull
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.SyncViewModel

@RunWith(AndroidJUnit4::class)
class OnboardingEncryptionTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testApp: TestMyApplication
        get() = targetContext.applicationContext as TestMyApplication

    @After
    fun tearDown() {
        testApp.featureManagerDelegate = null
    }

    @Test
    @Suppress("LongMethod")
    fun togglingEncryptionDefersSqlCryptRequestUntilGetStartedAndResumesOnce() {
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
            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).isEmpty()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .setSelectedCurrencyCode("USD")
            }
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null)).isNull()
            }

            // Error for an unrelated feature does not clear pending SQLCRYPT action
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Dropbox failed"), Feature.DROPBOX)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            // SQLCRYPT error clears pending action so user can retry or disable encryption
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()

            // Re-clicking queues pending action again; recreating while SQLCRYPT is still missing keeps it queued
            getStartedButton.performClick()
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()
            assertThat(initActivityCalls).isEqualTo(1) // attachBaseContext only
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null)).isNull()
                // Editing form fields while SQLCRYPT is installing must not affect the queued submission
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .setSelectedCurrencyCode("JPY")
            }

            // Once SQLCRYPT is installed, recreating resumes the queued GetStarted action exactly once
            sqlCryptInstalled = true
            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()

            // 1 from attachBaseContext + 1 from onSqlCryptReady().
            // :sqlcrypt is absent from the unit-test classpath, so saveAccountAndComplete() writes
            // HOME_CURRENCY before failing on DB open and leaves the activity open for the
            // non-replay checks below.
            assertThat(initActivityCalls).isEqualTo(2)
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("USD")

                // Reset sentinel and trigger feature callback again; action must not replay
                activity.prefHandler.putString(PrefKey.HOME_CURRENCY, "SENTINEL")
                initActivityCalls = 0
                activity.onFeatureAvailable(Feature.SQLCRYPT)
                assertThat(initActivityCalls).isEqualTo(1) // BaseActivity.onFeatureAvailable only
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("SENTINEL")
            }

            // Recreating again must also not replay the already-consumed action
            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()
            assertThat(initActivityCalls).isEqualTo(1) // attachBaseContext only
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("SENTINEL")
            }
        }
    }

    @Test
    fun setupFromBackupAndSyncAccountsRequestSqlCryptAndDeferExecution() {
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
            scenario.onActivity { activity ->
                activity.accountName = "test-sync-account"
            }

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.assertIsEnabled()

            scenario.onActivity { activity ->
                activity.setupFromBackup("backup.zip", null)
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()

            requestedFeatures.clear()
            scenario.onActivity { activity ->
                activity.setupFromSyncAccounts(emptyList())
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()
        }
    }

    @Test
    fun persistedEncryptionPreferenceInitializesToggleAndDefersGetStarted() {
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        testApp.appComponent.prefHandler().putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.sqlEncrypt).isTrue()
            }

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.encryptDatabase).isTrue()
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
            }
        }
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
    fun retryingSyncAccountSaveResumesExistingAccountForSameBackend() {
        val repository = testApp.appComponent.repository()
        val syncViewModel = object : SyncViewModel(testApp) {
            fun saveForTest(account: Account, resumeExisting: Boolean) {
                doSave(account, resumeExisting)
            }

            fun saveSetupForTest(accounts: List<Account>, accountName: String) {
                saveSyncAccountsForSetup(accounts, accountName)
            }
        }
        testApp.appComponent.inject(syncViewModel)

        val accountType = repository.requireAccountTypeForSync(PREDEFINED_NAME_CASH)
        val account = Account(
            label = "Gold Sync",
            currency = "XAU",
            type = accountType,
            uuid = "sync-uuid-1",
            syncAccountName = "backend-a",
            exchangeRate = 1.5
        )
        val deselectedAccount = Account(
            label = "Deselected Sync",
            currency = "USD",
            type = accountType,
            uuid = "sync-uuid-2",
            syncAccountName = "backend-a"
        )
        val restoredAccount = Account(
            label = "Restored Account",
            currency = "EUR",
            type = accountType,
            uuid = "restored-uuid",
            syncAccountName = "backend-a"
        )

        // Pre-existing account from e.g. a partial cloud restore (not created by sync import)
        testApp.contentResolver.insert(
            TransactionProvider.ACCOUNTS_URI,
            restoredAccount.toContentValues().apply { put(KEY_UUID, restoredAccount.uuid) }
        )

        // First attempt creates deselectedAccount, then fails on a bad account (duplicate UUID for another backend)
        val conflictingAccount = Account(
            label = "Conflict",
            currency = "EUR",
            type = AccountType.CASH,
            uuid = "restored-uuid",
            syncAccountName = "backend-b"
        )
        assertThrows(SQLiteConstraintException::class.java) {
            syncViewModel.saveSetupForTest(
                listOf(deselectedAccount.copy(type = AccountType.CASH), conflictingAccount),
                "backend-a"
            )
        }
        assertThat(repository.findAccountByUuid("sync-uuid-2")).isNotNull()

        // Simulate partial insert for sync-uuid-1 (raw row before fraction digits / exchange rate setup)
        testApp.contentResolver.insert(
            TransactionProvider.ACCOUNTS_URI,
            account.toContentValues().apply { put(KEY_UUID, account.uuid) }
        )
        val existingId = repository.findAccountByUuid("sync-uuid-1")
        assertThat(existingId).isNotNull()

        // Retrying with only sync-uuid-1 resumes it, prunes tracked deselected sync-uuid-2,
        // and preserves the pre-existing restored-uuid account
        syncViewModel.saveSetupForTest(listOf(account.copy(type = AccountType.CASH)), "backend-a")
        assertThat(repository.findAccountByUuid("sync-uuid-1")).isEqualTo(existingId)
        assertThat(repository.findAccountByUuid("sync-uuid-2")).isNull()
        assertThat(repository.findAccountByUuid("restored-uuid")).isNotNull()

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

        // Different backend with the same UUID must still fail instead of silently reusing
        assertThrows(SQLiteConstraintException::class.java) {
            syncViewModel.saveForTest(
                account.copy(type = AccountType.CASH, syncAccountName = "backend-b"),
                resumeExisting = true
            )
        }
    }

    @Test
    fun encryptionToggleLocksAfterDatabaseOpens() {
        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            val encryptNode = composeTestRule.onNodeWithText(
                targetContext.getString(R.string.encrypt_database)
            )
            encryptNode.assertIsEnabled()

            // Simulate canceled banking or partial sync import opening the plaintext database
            scenario.onActivity { activity ->
                testApp.appComponent.repository().requireAccountTypeForSync(PREDEFINED_NAME_CASH)
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.isEncryptionModeLocked).isTrue()
            }
            composeTestRule.waitForIdle()

            encryptNode.assertIsNotEnabled()
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                vm.setSqlEncrypt(true)
                assertThat(vm.uiState.value.sqlEncrypt).isFalse()
                assertThat(activity.prefHandler.encryptDatabase).isFalse()
            }

            // Even if in-memory DB state resets (e.g. after process death), existing DB file keeps it locked
            testApp.appComponent.currencyContext().onDatabaseClosed()
            scenario.recreate()
            composeTestRule.waitForIdle()
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.isEncryptionModeLocked).isTrue()
                assertThat(vm.uiState.value.isEncryptionModeLocked).isTrue()
                vm.setSqlEncrypt(true)
                assertThat(vm.uiState.value.sqlEncrypt).isFalse()
                assertThat(activity.prefHandler.encryptDatabase).isFalse()
            }

            // Simulating returning from a failed local restore (BackupRestoreActivity)
            // that flipped ENCRYPT_DATABASE refreshes switch state in onResume()
            scenario.moveToState(Lifecycle.State.STARTED)
            testApp.appComponent.prefHandler().putBoolean(PrefKey.ENCRYPT_DATABASE, true)
            scenario.moveToState(Lifecycle.State.RESUMED)
            composeTestRule.waitForIdle()
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.sqlEncrypt).isTrue()
                assertThat(vm.uiState.value.isEncryptionModeLocked).isTrue()
            }
        }
    }
}
