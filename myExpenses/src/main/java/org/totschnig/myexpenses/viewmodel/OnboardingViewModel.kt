package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.ContentProviderOperation
import android.content.ContentResolver
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.addDeleteAccountOperations
import org.totschnig.myexpenses.db2.findAccountByUuidWithExtraColumn
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.toContentValues
import org.totschnig.myexpenses.di.AppComponent
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.DbUtils
import org.totschnig.myexpenses.provider.KEY_KEY
import org.totschnig.myexpenses.provider.KEY_SYNC_ACCOUNT_NAME
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.KEY_VALUE
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.tracking.Tracker

enum class OnboardingChapter(@StringRes val titleResId: Int) {
    HOW_IT_WORKS(R.string.onboarding_step_1_title),
    SECURITY_PRIVACY(R.string.onboarding_step_2_title),
    INITIAL_SETUP(R.string.onboarding_step_3_title);

    val stepNumber: Int get() = ordinal + 1

    fun previous(): OnboardingChapter? = when (this) {
        HOW_IT_WORKS -> null
        SECURITY_PRIVACY -> HOW_IT_WORKS
        INITIAL_SETUP -> SECURITY_PRIVACY
    }

    fun next(): OnboardingChapter? = when (this) {
        HOW_IT_WORKS -> SECURITY_PRIVACY
        SECURITY_PRIVACY -> INITIAL_SETUP
        INITIAL_SETUP -> null
    }
}

data class OnboardingUiState(
    val activeChapter: OnboardingChapter? = OnboardingChapter.HOW_IT_WORKS,
    val maxChapterReached: OnboardingChapter = OnboardingChapter.HOW_IT_WORKS,
    val showRestoreBottomSheet: Boolean = false,
    val sqlEncrypt: Boolean = false,
    val trackingEnabled: Boolean = true,
    val crashReportsEnabled: Boolean = true,
    val autoBackupEnabled: Boolean = false,
    val selectedCurrencyCode: String = "EUR",
    val selectedAccountType: AccountType = AccountType.CASH,
    val accountColor: Int = Account.DEFAULT_COLOR,
    val isExecuting: Boolean = false,
    val isEncryptionModeLocked: Boolean = false
)

sealed interface PendingOnboardingAction {
    data class GetStarted(val account: Account) : PendingOnboardingAction

    data object Banking : PendingOnboardingAction

    data class SyncAccounts(
        val uuids: List<String>,
        val accountName: String
    ) : PendingOnboardingAction

    data class BackupRestore(
        val accountName: String?,
        val backup: String?,
        val password: String?
    ) : PendingOnboardingAction
}

class OnboardingViewModel(
    application: Application
) : ContentResolvingAndroidViewModel(application) {

    @Inject
    lateinit var tracker: Tracker

    @Inject
    lateinit var crashHandler: CrashHandler

    @Inject
    @Named(AppComponent.DATABASE_NAME)
    @JvmSuppressWildcards
    lateinit var provideDatabaseName: (Boolean) -> String

    // Form Text Fields (retained by ViewModel across rotation)
    val labelState = TextFieldState()
    val amountState = TextFieldState("0")
    val descriptionState = TextFieldState("")
    val backupPassphraseState = TextFieldState()

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _accountSave = MutableStateFlow<Result<Unit>?>(null)
    val accountSave: StateFlow<Result<Unit>?> = _accountSave.asStateFlow()

    fun accountSaveProcessed() {
        _accountSave.value = null
    }

    private val _pendingAction = MutableStateFlow<PendingOnboardingAction?>(null)
    val pendingAction: StateFlow<PendingOnboardingAction?> = _pendingAction.asStateFlow()

    var isExecuting: Boolean
        get() = _uiState.value.isExecuting
        set(value) {
            _uiState.update { it.copy(isExecuting = value) }
        }

    val isBusy: Boolean
        get() = _pendingAction.value != null || _uiState.value.isExecuting

    val isDatabaseOpened: StateFlow<Boolean>
        get() = currencyContext.isDatabaseOpened

    val isEncryptionModeLocked: Boolean
        get() = isDatabaseOpened.value || hasExistingDatabaseFile

    private val hasExistingDatabaseFile: Boolean
        get() = repository.context.let { context ->
            context.getDatabasePath(provideDatabaseName(false)).exists() ||
                context.getDatabasePath(provideDatabaseName(true)).exists()
        }

    fun setPendingAction(action: PendingOnboardingAction?) {
        _pendingAction.value = action
    }

    private val securePrefs by lazy {
        getApplication<MyApplication>().appComponent.securePreferenceDataStore()
    }

    fun initDefaultLabel(defaultLabel: String) {
        if (labelState.text.isEmpty()) {
            labelState.edit { replace(0, length, defaultLabel) }
        }
    }

    fun initDefaultCurrency(defaultCurrencyCode: String) {
        if (_uiState.value.selectedCurrencyCode == "EUR" && defaultCurrencyCode.isNotEmpty()) {
            _uiState.update { it.copy(selectedCurrencyCode = defaultCurrencyCode) }
        }
    }

    fun initDefaultAccountType(accountTypes: List<AccountType>) {
        if (accountTypes.isNotEmpty() && _uiState.value.selectedAccountType == AccountType.CASH) {
            val defaultType = accountTypes.find { it.isCashAccount } ?: accountTypes.firstOrNull()
                ?: AccountType.CASH
            _uiState.update { it.copy(selectedAccountType = defaultType) }
        }
    }

    fun navigateToChapter(onboardingChapter: OnboardingChapter?) {
        _uiState.update {
            it.copy(
                activeChapter = onboardingChapter,
                maxChapterReached = maxOf(
                    it.maxChapterReached,
                    onboardingChapter ?: OnboardingChapter.HOW_IT_WORKS
                )
            )
        }
    }

    fun setShowRestoreBottomSheet(show: Boolean) {
        _uiState.update { it.copy(showRestoreBottomSheet = show) }
    }

    fun setSelectedCurrencyCode(code: String) {
        _uiState.update { it.copy(selectedCurrencyCode = code) }
    }

    fun setSelectedAccountType(type: AccountType) {
        _uiState.update { it.copy(selectedAccountType = type) }
    }

    fun setAccountColor(color: Int) {
        _uiState.update { it.copy(accountColor = color) }
    }

    fun refreshEncryptionState() {
        _uiState.update {
            it.copy(
                sqlEncrypt = prefHandler.encryptDatabase,
                isEncryptionModeLocked = isEncryptionModeLocked
            )
        }
    }

    fun setSqlEncrypt(enabled: Boolean) {
        if (isExecuting || isEncryptionModeLocked) return
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, enabled)
        if (!enabled) {
            setPendingAction(null)
        }
        _uiState.update { it.copy(sqlEncrypt = enabled) }
    }

    fun setTrackingEnabled(enabled: Boolean) {
        _uiState.update { it.copy(trackingEnabled = enabled) }
    }

    fun setCrashReportsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(crashReportsEnabled = enabled) }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        _uiState.update { it.copy(autoBackupEnabled = enabled) }
    }

    fun applyPrivacySettings() {
        val currentState = _uiState.value
        val passphrase = backupPassphraseState.text.toString()
        if (!isEncryptionModeLocked) {
            prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, currentState.sqlEncrypt)
        }
        prefHandler.putBoolean(PrefKey.TRACKING, currentState.trackingEnabled)
        tracker.setEnabled(currentState.trackingEnabled)
        prefHandler.putBoolean(PrefKey.CRASHREPORT_ENABLED, currentState.crashReportsEnabled)
        crashHandler.setEnabled(currentState.crashReportsEnabled)
        prefHandler.putBoolean(PrefKey.AUTO_BACKUP, currentState.autoBackupEnabled)
        if (passphrase.isNotEmpty()) {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), passphrase)
        } else {
            securePrefs.putString(prefHandler.getKey(PrefKey.EXPORT_PASSWORD), null)
        }
    }

    val currentAccount: Account
        get() {
            val currentState = _uiState.value
            val parsedAmount = amountState.text.toString().toBigDecimalOrNull() ?: BigDecimal.ZERO
            val rawLabel = labelState.text.toString()
            val finalLabel = rawLabel.ifBlank { "Cash" }
            return Account(
                label = finalLabel,
                currency = currentState.selectedCurrencyCode,
                openingBalance = parsedAmount.movePointRight(2).longValueExact(),
                description = descriptionState.text.toString(),
                type = currentState.selectedAccountType,
                color = currentState.accountColor
            )
        }

    fun saveAccountAndComplete(account: Account) {
        if (isExecuting) return

        isExecuting = true
        viewModelScope.launch(context = coroutineContext()) {
            val result = runCatching {
                prefHandler.putString(PrefKey.HOME_CURRENCY, account.currency)
                val accountType =
                    account.type?.name?.let { repository.findAccountType(it) } ?: account.type
                val manualUuid = account.uuid
                    ?: loadPendingManualAccountUuid(contentResolver)
                    ?: generateUuid()
                val existingManualId = repository.findAccountByUuidWithExtraColumn(
                    manualUuid,
                    KEY_SYNC_ACCOUNT_NAME
                )
                    ?.takeIf { it.second == null }
                    ?.first
                val abandonedSyncAccounts = SyncViewModel.loadPendingSyncAccounts(contentResolver)
                val ops = ArrayList<ContentProviderOperation>()
                if (existingManualId != null) {
                    addDeleteAccountOperations(ops, existingManualId)
                }
                abandonedSyncAccounts.forEach { (backend, uuid) ->
                    val staleId = repository.findAccountByUuidWithExtraColumn(
                        uuid,
                        KEY_SYNC_ACCOUNT_NAME
                    )
                        ?.takeIf { it.second == backend }
                        ?.first
                    if (staleId != null) {
                        addDeleteAccountOperations(ops, staleId)
                    }
                }
                ops.add(
                    ContentProviderOperation.newInsert(TransactionProvider.ACCOUNTS_URI)
                        .withValues(
                            account.copy(type = accountType).toContentValues().apply {
                                put(KEY_UUID, manualUuid)
                            }
                        )
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(TransactionProvider.SETTINGS_URI)
                        .withValue(KEY_KEY, KEY_PENDING_MANUAL_ACCOUNT_UUID)
                        .withValue(KEY_VALUE, manualUuid)
                        .build()
                )
                if (abandonedSyncAccounts.isNotEmpty()) {
                    ops.add(SyncViewModel.deletePendingSyncAccountsOperation())
                }
                contentResolver.applyBatch(TransactionProvider.AUTHORITY, ops)
                if (!prefHandler.commitBoolean(PrefKey.ONBOARDING_COMPLETED, true)) {
                    throw IOException("Failed to persist onboarding completion")
                }
                clearPendingManualAccountUuid(contentResolver)
            }.onFailure {
                isExecuting = false
            }

            _accountSave.value = result
        }
    }

    companion object {
        internal const val KEY_PENDING_MANUAL_ACCOUNT_UUID = "pending_manual_account_uuid"

        fun loadPendingManualAccountUuid(contentResolver: ContentResolver): String? =
            DbUtils.loadSetting(contentResolver, KEY_PENDING_MANUAL_ACCOUNT_UUID)

        fun deletePendingManualAccountUuidOperation(): ContentProviderOperation =
            ContentProviderOperation.newDelete(TransactionProvider.SETTINGS_URI)
                .withSelection("$KEY_KEY = ?", arrayOf(KEY_PENDING_MANUAL_ACCOUNT_UUID))
                .build()

        fun clearPendingManualAccountUuid(contentResolver: ContentResolver) {
            contentResolver.delete(
                TransactionProvider.SETTINGS_URI,
                "$KEY_KEY = ?",
                arrayOf(KEY_PENDING_MANUAL_ACCOUNT_UUID)
            )
        }
    }
}
