package org.totschnig.myexpenses.compose.onboarding

import android.content.Context
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.viewmodel.OnboardingPath
import org.totschnig.myexpenses.viewmodel.OnboardingStep
import org.totschnig.myexpenses.viewmodel.OnboardingUiState
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel
import org.totschnig.myexpenses.viewmodel.data.Currency

const val NAV_PANE_WEIGHT = 1f
const val CONTENT_PANE_WEIGHT = 1.3f

@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    currencies: List<Currency>,
    defaultCurrencyCode: String,
    accountTypes: List<AccountType>,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onSafeguardsNext: (OnboardingPath) -> Unit,
    onRestoreLocalClick: () -> Unit,
    onSelectCloudAccount: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    onGetStartedClick: () -> Unit,
    onConfirmSqlCryptDownload: () -> Unit,
    onDismissSqlCryptConfirmation: () -> Unit,
    modifier: Modifier = Modifier,
    bankingTrialInfo: String? = null,
    bankingStepContent: (@Composable () -> Unit)? = null,
    isBankingAvailable: Boolean = LocalResources.current.getBoolean(R.bool.fints)
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val defaultLabel = stringResource(R.string.default_account_name)

    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val widthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val isExpandedWindow = widthDp >= 840.dp

    val pathSteps = uiState.currentStep.stepsForCurrentPath()
    val currentStepIndex = pathSteps.indexOf(uiState.currentStep).coerceAtLeast(0)
    val activePath = uiState.currentStep.activePath()

    LaunchedEffect(defaultLabel, defaultCurrencyCode, accountTypes) {
        viewModel.initDefaultLabel(defaultLabel)
        viewModel.initDefaultCurrency(defaultCurrencyCode)
        viewModel.initDefaultAccountType(accountTypes)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            if (!isExpandedWindow && activePath != null) {
                TopAppBar(
                    title = { Text(uiState.currentStep.stepTitle()) },
                    subtitle = { Text(activePath.title()) },
                    navigationIcon = {
                        IconButton(
                            enabled = !uiState.isBusy,
                            onClick = { viewModel.navigateBack() }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(
                                    androidx.appcompat.R.string.abc_action_bar_up_description
                                )
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (isExpandedWindow) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1100.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(NAV_PANE_WEIGHT),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        OnboardingHeader(context = context)

                        Spacer(modifier = Modifier.height(24.dp))

                        OnboardingNavRail(
                            activePath = activePath,
                            pathSteps = pathSteps,
                            currentStep = uiState.currentStep,
                            currentStepIndex = currentStepIndex,
                            isBusy = uiState.isBusy,
                            onNavigateToStep = viewModel::navigateToStep
                        )
                    }

                    Column(
                        modifier = Modifier.weight(CONTENT_PANE_WEIGHT),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (activePath == OnboardingPath.BANKING && bankingTrialInfo != null) {
                            PathTrialBanner(text = bankingTrialInfo)
                        }

                        OnboardingStepContentCard(
                            uiState = uiState,
                            viewModel = viewModel,
                            isExpandedWindow = true,
                            currencies = currencies,
                            accountTypes = accountTypes,
                            syncAccounts = syncAccounts,
                            availableSyncBackends = availableSyncBackends,
                            isBankingAvailable = isBankingAvailable,
                            onSafeguardsNext = onSafeguardsNext,
                            onRestoreLocalClick = onRestoreLocalClick,
                            onSelectCloudAccount = onSelectCloudAccount,
                            onStartSyncBackendClick = onStartSyncBackendClick,
                            onLearnMoreEncrypt = onLearnMoreEncrypt,
                            onGetStartedClick = onGetStartedClick,
                            bankingStepContent = bankingStepContent
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (uiState.currentStep == OnboardingStep.Welcome) {
                        OnboardingHeader(context = context)
                    }

                    if (activePath == OnboardingPath.BANKING && bankingTrialInfo != null) {
                        PathTrialBanner(text = bankingTrialInfo)
                    }

                    OnboardingStepContentCard(
                        uiState = uiState,
                        viewModel = viewModel,
                        isExpandedWindow = false,
                        currencies = currencies,
                        accountTypes = accountTypes,
                        syncAccounts = syncAccounts,
                        availableSyncBackends = availableSyncBackends,
                        isBankingAvailable = isBankingAvailable,
                        onSafeguardsNext = onSafeguardsNext,
                        onRestoreLocalClick = onRestoreLocalClick,
                        onSelectCloudAccount = onSelectCloudAccount,
                        onStartSyncBackendClick = onStartSyncBackendClick,
                        onLearnMoreEncrypt = onLearnMoreEncrypt,
                        onGetStartedClick = onGetStartedClick,
                        bankingStepContent = bankingStepContent
                    )
                }
            }
        }
    }

    if (uiState.pendingSqlCryptConfirm != null) {
        AlertDialog(
            onDismissRequest = onDismissSqlCryptConfirmation,
            title = { Text(stringResource(R.string.onboarding_sqlcrypt_download_title)) },
            text = { Text(stringResource(R.string.onboarding_sqlcrypt_download_message)) },
            confirmButton = {
                TextButton(onClick = onConfirmSqlCryptDownload) {
                    Text(stringResource(R.string.action_download))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissSqlCryptConfirmation) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun PathTrialBanner(
    text: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun OnboardingStepContentCard(
    uiState: OnboardingUiState,
    viewModel: OnboardingViewModel,
    isExpandedWindow: Boolean,
    currencies: List<Currency>,
    accountTypes: List<AccountType>,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    isBankingAvailable: Boolean,
    onSafeguardsNext: (OnboardingPath) -> Unit,
    onRestoreLocalClick: () -> Unit,
    onSelectCloudAccount: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    onGetStartedClick: () -> Unit,
    bankingStepContent: (@Composable () -> Unit)?
) {
    AnimatedContent(
        targetState = uiState.currentStep,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "onboarding_step_crossfade"
    ) { step ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                if (isExpandedWindow || step == OnboardingStep.Welcome) {
                    Text(
                        text = step.stepTitle(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                when (step) {
                    OnboardingStep.Welcome -> {
                        PrivacyPrinciplesStep(
                            isBusy = uiState.isBusy,
                            isBankingAvailable = isBankingAvailable,
                            onSelectPath = viewModel::selectPath
                        )
                    }

                    is OnboardingStep.Safeguards -> {
                        SafeguardsStep(
                            sqlEncrypt = uiState.safeguards.sqlEncrypt,
                            onSqlEncryptChanged = viewModel::setSqlEncrypt,
                            trackingEnabled = uiState.safeguards.trackingEnabled,
                            onTrackingChanged = viewModel::setTrackingEnabled,
                            crashReportsEnabled = uiState.safeguards.crashReportsEnabled,
                            onCrashReportsChanged = viewModel::setCrashReportsEnabled,
                            autoBackupEnabled = uiState.safeguards.autoBackupEnabled,
                            onAutoBackupChanged = viewModel::setAutoBackupEnabled,
                            backupPassphrase = viewModel.backupPassphraseState,
                            onLearnMoreEncrypt = onLearnMoreEncrypt,
                            onNextClick = { onSafeguardsNext(step.path) },
                            isBusy = uiState.isBusy
                        )
                    }

                    OnboardingStep.ManualAccountSetup -> {
                        AccountSetupStep(
                            labelState = viewModel.labelState,
                            amountState = viewModel.amountState,
                            selectedCurrencyCode = uiState.manualAccount.selectedCurrencyCode,
                            onCurrencyCodeChange = viewModel::setSelectedCurrencyCode,
                            currencies = currencies,
                            selectedAccountType = uiState.manualAccount.selectedAccountType,
                            onAccountTypeChange = viewModel::setSelectedAccountType,
                            accountTypes = accountTypes,
                            descriptionState = viewModel.descriptionState,
                            accountColor = uiState.manualAccount.accountColor,
                            onAccountColorChange = viewModel::setAccountColor,
                            onGetStartedClick = onGetStartedClick,
                            isBusy = uiState.isBusy
                        )
                    }

                    OnboardingStep.RestoreBackup -> {
                        RestoreBackupStep(
                            encryptDatabase = uiState.restore.encryptDatabase,
                            isBusy = uiState.isBusy,
                            syncAccounts = syncAccounts,
                            availableSyncBackends = availableSyncBackends,
                            onEncryptChanged = viewModel::setRestoreEncryptDatabase,
                            onLearnMoreEncrypt = onLearnMoreEncrypt,
                            onRestoreLocalClick = onRestoreLocalClick,
                            onSelectCloudAccount = onSelectCloudAccount,
                            onStartSyncBackendClick = onStartSyncBackendClick
                        )
                    }

                    OnboardingStep.SyncBackendSelect -> {
                        SyncBackendStep(
                            isBusy = uiState.isBusy,
                            syncAccounts = syncAccounts,
                            availableSyncBackends = availableSyncBackends,
                            onSelectCloudAccount = onSelectCloudAccount,
                            onStartSyncBackendClick = onStartSyncBackendClick
                        )
                    }

                    OnboardingStep.BankingSetup -> {
                        bankingStepContent?.invoke()
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreBackupStep(
    encryptDatabase: Boolean,
    isBusy: Boolean,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onEncryptChanged: (Boolean) -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    onRestoreLocalClick: () -> Unit,
    onSelectCloudAccount: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(12.dp))
        }

        DatabaseEncryptionToggleRow(
            sqlEncrypt = encryptDatabase,
            enabled = !isBusy,
            onSqlEncryptChanged = onEncryptChanged,
            onLearnMoreEncrypt = onLearnMoreEncrypt
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        ListItem(
            leadingContent = { Icon(Icons.Default.FolderZip, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isBusy, onClick = onRestoreLocalClick)
        ) {
            Text(stringResource(R.string.onboarding_restore_from_local))
        }

        CloudBackendList(
            isBusy = isBusy,
            syncAccounts = syncAccounts,
            availableSyncBackends = availableSyncBackends,
            onSelectCloudAccount = onSelectCloudAccount,
            onStartSyncBackendClick = onStartSyncBackendClick
        )
    }
}

@Composable
private fun SyncBackendStep(
    isBusy: Boolean,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onSelectCloudAccount: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(12.dp))
        }

        CloudBackendList(
            isBusy = isBusy,
            syncAccounts = syncAccounts,
            availableSyncBackends = availableSyncBackends,
            onSelectCloudAccount = onSelectCloudAccount,
            onStartSyncBackendClick = onStartSyncBackendClick
        )
    }
}

@Composable
private fun CloudBackendList(
    isBusy: Boolean,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    onSelectCloudAccount: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit
) {
    if (syncAccounts.isNotEmpty()) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        syncAccounts.forEach { accountName ->
            ListItem(
                leadingContent = {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isBusy) { onSelectCloudAccount(accountName) }
            ) {
                Text(accountName)
            }
        }
    }

    if (availableSyncBackends.isNotEmpty()) {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            text = stringResource(R.string.onboarding_restore_from_cloud),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        availableSyncBackends.forEach { (backendId, backendLabel) ->
            ListItem(
                leadingContent = {
                    Icon(Icons.Default.Cloud, contentDescription = null)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isBusy) { onStartSyncBackendClick(backendId) }
            ) {
                Text(backendLabel)
            }
        }
    }
}

@Composable
private fun OnboardingNavRail(
    activePath: OnboardingPath?,
    pathSteps: List<OnboardingStep>,
    currentStep: OnboardingStep,
    currentStepIndex: Int,
    isBusy: Boolean,
    onNavigateToStep: (OnboardingStep) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activePath != null) {
                Text(
                    text = activePath.title(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            pathSteps.forEachIndexed { index, step ->
                OnboardingNavItem(
                    title = stringResource(
                        R.string.onboarding_step_title_format,
                        index + 1,
                        step.stepTitle()
                    ),
                    isSelected = step == currentStep,
                    isEnabled = !isBusy && index <= currentStepIndex,
                    icon = step.icon(),
                    onSelect = { onNavigateToStep(step) }
                )
            }
        }
    }
}

@Composable
private fun OnboardingNavItem(
    title: String,
    isSelected: Boolean,
    isEnabled: Boolean,
    icon: ImageVector,
    onSelect: () -> Unit
) {
    Surface(
        onClick = { if (isEnabled) onSelect() },
        enabled = isEnabled,
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isEnabled) {
                    if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                }
            )
        }
    }
}

@Composable
private fun OnboardingHeader(context: Context) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Image(
            painter = rememberDrawablePainter(
                remember(context) {
                    AppCompatResources.getDrawable(context, R.mipmap.ic_myexpenses)
                }
            ),
            contentDescription = stringResource(id = R.string.app_name),
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(
                R.string.onboarding_welcome_title,
                stringResource(R.string.app_name)
            ),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

private fun OnboardingStep.activePath(): OnboardingPath? = when (this) {
    OnboardingStep.Welcome -> null
    is OnboardingStep.Safeguards -> path
    OnboardingStep.ManualAccountSetup -> OnboardingPath.MANUAL
    OnboardingStep.RestoreBackup -> OnboardingPath.RESTORE
    OnboardingStep.SyncBackendSelect -> OnboardingPath.SYNC
    OnboardingStep.BankingSetup -> OnboardingPath.BANKING
}

private fun OnboardingStep.stepsForCurrentPath(): List<OnboardingStep> = when (this) {
    OnboardingStep.Welcome -> listOf(OnboardingStep.Welcome)

    is OnboardingStep.Safeguards -> when (path) {
        OnboardingPath.MANUAL -> listOf(
            OnboardingStep.Welcome,
            OnboardingStep.Safeguards(OnboardingPath.MANUAL),
            OnboardingStep.ManualAccountSetup
        )

        OnboardingPath.SYNC -> listOf(
            OnboardingStep.Welcome,
            OnboardingStep.Safeguards(OnboardingPath.SYNC),
            OnboardingStep.SyncBackendSelect
        )

        OnboardingPath.BANKING -> listOf(
            OnboardingStep.Welcome,
            OnboardingStep.Safeguards(OnboardingPath.BANKING),
            OnboardingStep.BankingSetup
        )

        OnboardingPath.RESTORE -> listOf(
            OnboardingStep.Welcome,
            OnboardingStep.RestoreBackup
        )
    }

    OnboardingStep.ManualAccountSetup -> listOf(
        OnboardingStep.Welcome,
        OnboardingStep.Safeguards(OnboardingPath.MANUAL),
        OnboardingStep.ManualAccountSetup
    )

    OnboardingStep.RestoreBackup -> listOf(
        OnboardingStep.Welcome,
        OnboardingStep.RestoreBackup
    )

    OnboardingStep.SyncBackendSelect -> listOf(
        OnboardingStep.Welcome,
        OnboardingStep.Safeguards(OnboardingPath.SYNC),
        OnboardingStep.SyncBackendSelect
    )

    OnboardingStep.BankingSetup -> listOf(
        OnboardingStep.Welcome,
        OnboardingStep.Safeguards(OnboardingPath.BANKING),
        OnboardingStep.BankingSetup
    )
}

@Composable
private fun OnboardingPath.title(): String = when (this) {
    OnboardingPath.MANUAL -> stringResource(R.string.onboarding_get_started)
    OnboardingPath.RESTORE -> stringResource(R.string.onboarding_path_restore_backup)
    OnboardingPath.SYNC -> stringResource(R.string.onboarding_path_sync_cloud)
    OnboardingPath.BANKING -> "Banking" // not translated because only relevant in Germany
}

@Composable
private fun OnboardingStep.stepTitle(): String = when (this) {
    OnboardingStep.Welcome -> stringResource(R.string.onboarding_step_1_title)
    is OnboardingStep.Safeguards -> stringResource(R.string.onboarding_step_2_title)
    OnboardingStep.ManualAccountSetup -> stringResource(R.string.onboarding_step_3_title)
    OnboardingStep.RestoreBackup -> stringResource(R.string.onboarding_step_restore_title)
    OnboardingStep.SyncBackendSelect -> stringResource(R.string.onboarding_step_sync_title)
    OnboardingStep.BankingSetup -> stringResource(R.string.add_new_bank)
}

private fun OnboardingStep.icon(): ImageVector = when (this) {
    OnboardingStep.Welcome -> Icons.AutoMirrored.Filled.HelpOutline
    is OnboardingStep.Safeguards -> Icons.Default.Security
    OnboardingStep.ManualAccountSetup -> Icons.Default.AccountBalanceWallet
    OnboardingStep.RestoreBackup -> Icons.Default.FolderZip
    OnboardingStep.SyncBackendSelect -> Icons.Default.Cloud
    OnboardingStep.BankingSetup -> Icons.Default.AccountBalance
}
