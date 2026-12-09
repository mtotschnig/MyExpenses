package org.totschnig.myexpenses.viewmodel

import android.app.Application
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.viewModelScope
import java.math.BigDecimal
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.tracking.Tracker

data class OnboardingUiState(
    val activeChapter: Int = CHAPTER_HOW_IT_WORKS,
    val maxChapterReached: Int = CHAPTER_HOW_IT_WORKS,
    val showRestoreBottomSheet: Boolean = false,
    val sqlEncrypt: Boolean = false,
    val trackingEnabled: Boolean = true,
    val crashReportsEnabled: Boolean = true,
    val autoBackupEnabled: Boolean = false,
    val selectedCurrencyCode: String = "EUR",
    val selectedAccountType: AccountType = AccountType.CASH,
    val accountColor: Int = Account.DEFAULT_COLOR
) {
    companion object {
        const val CHAPTER_NONE = 0
        const val CHAPTER_HOW_IT_WORKS = 1
        const val CHAPTER_SECURITY_PRIVACY = 2
        const val CHAPTER_INITIAL_SETUP = 3
    }
}

class OnboardingViewModel(application: Application) :
    ContentResolvingAndroidViewModel(application) {

    @Inject
    lateinit var tracker: Tracker

    @Inject
    lateinit var crashHandler: CrashHandler

    // Form Text Fields (retained by ViewModel across rotation)
    val labelState = TextFieldState()
    val amountState = TextFieldState("0")
    val descriptionState = TextFieldState("")
    val backupPassphraseState = TextFieldState()

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val accountSaveChannel = Channel<Result<Unit>>(Channel.BUFFERED)
    val accountSave: Flow<Result<Unit>> = accountSaveChannel.receiveAsFlow()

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

    fun navigateToChapter(chapter: Int) {
        _uiState.update {
            it.copy(
                activeChapter = chapter,
                maxChapterReached = maxOf(it.maxChapterReached, chapter)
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

    fun setSqlEncrypt(enabled: Boolean) {
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, enabled)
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
        prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, currentState.sqlEncrypt)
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

    fun saveAccountAndComplete() {
        val currentState = _uiState.value
        val parsedAmount = amountState.text.toString().toBigDecimalOrNull() ?: BigDecimal.ZERO
        val rawLabel = labelState.text.toString()
        val finalLabel = rawLabel.ifBlank { "Cash" }
        val account = Account(
            label = finalLabel,
            currency = currentState.selectedCurrencyCode,
            openingBalance = parsedAmount.movePointRight(2).longValueExact(),
            description = descriptionState.text.toString(),
            type = currentState.selectedAccountType,
            color = currentState.accountColor
        )

        viewModelScope.launch(context = coroutineContext()) {
            applyPrivacySettings()

            val result = runCatching {
                prefHandler.isOnboardingCompleted = true
                prefHandler.putString(PrefKey.HOME_CURRENCY, account.currency)
                val accountType =
                    account.type?.name?.let { repository.findAccountType(it) } ?: account.type
                account.copy(type = accountType).createIn(repository)
                Unit
            }

            accountSaveChannel.send(result)
        }
    }
}
