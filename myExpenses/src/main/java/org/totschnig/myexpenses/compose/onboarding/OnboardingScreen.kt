package org.totschnig.myexpenses.compose.onboarding

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.data.Currency

@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    currencies: List<Currency>,
    defaultCurrencyCode: String,
    accountTypes: List<AccountType>,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onRestoreLocalClick: () -> Unit,
    onRestoreCloudClick: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onStartBankingClick: () -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        WelcomeStep(
            sqlEncrypt = uiState.sqlEncrypt,
            onSqlEncryptChanged = { viewModel.setSqlEncrypt(it) },
            trackingEnabled = uiState.trackingEnabled,
            onTrackingChanged = { viewModel.setTrackingEnabled(it) },
            crashReportsEnabled = uiState.crashReportsEnabled,
            onCrashReportsChanged = { viewModel.setCrashReportsEnabled(it) },
            autoBackupEnabled = uiState.autoBackupEnabled,
            onAutoBackupChanged = { viewModel.setAutoBackupEnabled(it) },
            backupPassphrase = viewModel.backupPassphraseState,
            onLearnMoreEncrypt = onLearnMoreEncrypt,
            onApplyPrivacySettings = { viewModel.applyPrivacySettings() },
            initialLabel = stringResource(R.string.default_account_name),
            currencies = currencies,
            defaultCurrencyCode = defaultCurrencyCode,
            accountTypes = accountTypes,
            onFinishAccountSetup = { account ->
                viewModel.saveAccountAndComplete(account)
            },
            onRestoreLocalClick = {
                viewModel.applyPrivacySettings()
                onRestoreLocalClick()
            },
            onRestoreCloudClick = { account ->
                viewModel.applyPrivacySettings()
                onRestoreCloudClick(account)
            },
            onStartSyncBackendClick = { backendId ->
                viewModel.applyPrivacySettings()
                onStartSyncBackendClick(backendId)
            },
            onStartBankingClick = {
                viewModel.applyPrivacySettings()
                onStartBankingClick()
            },
            syncAccounts = syncAccounts,
            availableSyncBackends = availableSyncBackends,
            modifier = Modifier.padding(innerPadding)
        )
    }
}
