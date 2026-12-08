package org.totschnig.myexpenses.compose.onboarding

import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import java.math.BigDecimal
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.distrib.DistributionHelper.distribution
import org.totschnig.myexpenses.viewmodel.data.Currency

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WelcomeStep(
    sqlEncrypt: Boolean,
    onSqlEncryptChanged: (Boolean) -> Unit,
    trackingEnabled: Boolean,
    onTrackingChanged: (Boolean) -> Unit,
    crashReportsEnabled: Boolean,
    onCrashReportsChanged: (Boolean) -> Unit,
    autoBackupEnabled: Boolean,
    onAutoBackupChanged: (Boolean) -> Unit,
    backupPassphrase: TextFieldState,
    onLearnMoreEncrypt: () -> Unit,
    onApplyPrivacySettings: () -> Unit,
    initialLabel: String,
    currencies: List<Currency>,
    defaultCurrencyCode: String,
    accountTypes: List<AccountType>,
    onFinishAccountSetup: (Account) -> Unit,
    onRestoreLocalClick: () -> Unit,
    onRestoreCloudClick: (String) -> Unit,
    onStartSyncBackendClick: (Int) -> Unit,
    onStartBankingClick: () -> Unit,
    syncAccounts: List<String>,
    availableSyncBackends: List<Pair<Int, String>>,
    modifier: Modifier = Modifier,
    supportsTrackingAndCrashReporting: Boolean = distribution.supportsTrackingAndCrashReporting,
    isBankingAvailable: Boolean = LocalResources.current.getBoolean(R.bool.fints)
) {
    var activeChapter by remember {
        mutableIntStateOf(1)
    } // 1: Principles, 2: Safeguards & Options, 3: Account Setup
    var maxChapterReached by remember { mutableIntStateOf(1) }
    var showRestoreBottomSheet by remember { mutableStateOf(false) }
    var showBackupPassphrase by remember { mutableStateOf(false) }
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val context = LocalContext.current

    // Hoisted Account Setup Form State
    var label by remember { mutableStateOf(initialLabel) }
    var amountText by remember { mutableStateOf("0") }
    var selectedCurrencyCode by remember { mutableStateOf(defaultCurrencyCode) }
    var selectedAccountType by remember {
        mutableStateOf(
            accountTypes.find { it.isCashAccount } ?: accountTypes.firstOrNull()
                ?: AccountType.CASH
        )
    }
    var description by remember { mutableStateOf("") }
    var accountColor by remember { mutableIntStateOf(Account.DEFAULT_COLOR) }

    fun navigateToChapter(chapter: Int) {
        activeChapter = chapter
        if (chapter > maxChapterReached) {
            maxChapterReached = chapter
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Scrollable content area
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // App Header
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

            // ==========================================
            // CHAPTER 1: Welcome & Trust Assurances
            // ==========================================
            Card(
                modifier = Modifier
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (activeChapter == 1) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = maxChapterReached >= 1) {
                                navigateToChapter(if (activeChapter == 1) 2 else 1)
                            }.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier,
                            text = "1. How it works",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = if (activeChapter == 1) {
                                Icons.Default.ExpandLess
                            } else {
                                Icons.Default.ExpandMore
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = activeChapter == 1
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(12.dp))

                            PrivacyFeatureRow(
                                icon = Icons.Default.Lock,
                                text = stringResource(R.string.onboarding_privacy_bullet_no_account)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            PrivacyFeatureRow(
                                icon = Icons.Default.PhoneAndroid,
                                text = stringResource(R.string.onboarding_privacy_bullet_local_only)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            PrivacyFeatureRow(
                                icon = Icons.Default.CloudDownload,
                                text = stringResource(R.string.onboarding_privacy_bullet_byoc)
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            Button(
                                onClick = { navigateToChapter(2) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(
                                        com.android.setupwizardlib.R.string.suw_next_button_label
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // CHAPTER 2: Safeguards & Setup Options
            // ==========================================
            Card(
                modifier = Modifier
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (activeChapter ==
                        2
                    ) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = maxChapterReached >= 2) {
                                navigateToChapter(if (activeChapter == 2) 3 else 2)
                            }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "2. Security & Privacy",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        if (maxChapterReached >= 2) {
                            Icon(
                                imageVector = if (activeChapter ==
                                    2
                                ) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = activeChapter == 2
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = stringResource(R.string.onboarding_privacy_intro),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            // SQL Database Encryption Switch
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.encrypt_database),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = stringResource(R.string.experimental),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Switch(
                                    checked = sqlEncrypt,
                                    onCheckedChange = onSqlEncryptChanged
                                )
                            }

                            TextButton(
                                onClick = onLearnMoreEncrypt,
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text(
                                    text = stringResource(R.string.learn_more),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            // Auto Backup Switch Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.pref_auto_backup_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Switch(
                                    checked = autoBackupEnabled,
                                    onCheckedChange = onAutoBackupChanged
                                )
                            }

                            // Unencrypted Backup Warning Card if both Database Encryption & Auto Backup are enabled
                            if (sqlEncrypt && autoBackupEnabled) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer
                                    )
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        val passphraseTitle =
                                            stringResource(
                                                R.string.pref_security_export_passphrase_title
                                            )
                                        Text(
                                            text = stringResource(
                                                R.string.warning_unencrypted_backup,
                                                passphraseTitle
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )

                                        Spacer(modifier = Modifier.height(8.dp))

                                        OutlinedSecureTextField(
                                            state = backupPassphrase,
                                            label = { Text(passphraseTitle) },
                                            textObfuscationMode = if (showBackupPassphrase) {
                                                TextObfuscationMode.Visible
                                            } else {
                                                TextObfuscationMode.RevealLastTyped
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            if (supportsTrackingAndCrashReporting) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                // Analytics/Tracking Switch Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(
                                                R.string.pref_tracking_title
                                            ),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = stringResource(R.string.pref_tracking_summary),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Switch(
                                        checked = trackingEnabled,
                                        onCheckedChange = onTrackingChanged
                                    )
                                }

                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                // Crash Reports Switch Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val crashReportsUserInfo = remember(context) {
                                        Utils.getTextWithAppName(
                                            context,
                                            R.string.crash_reports_user_info
                                        ).toString()
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(
                                                R.string.pref_category_title_crash_reports
                                            ),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = crashReportsUserInfo,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Switch(
                                        checked = crashReportsEnabled,
                                        onCheckedChange = onCrashReportsChanged
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Button(
                                onClick = {
                                    onApplyPrivacySettings()
                                    navigateToChapter(3)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        com.android.setupwizardlib.R.string.suw_next_button_label
                                    ),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // CHAPTER 3: Create First Account
            // ==========================================
            Card(
                modifier = Modifier
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (activeChapter ==
                        3
                    ) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                )
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = maxChapterReached >= 3) {
                                navigateToChapter(if (activeChapter == 3) 0 else 3)
                            }.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "3. Initial Setup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (activeChapter ==
                                3
                            ) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        if (maxChapterReached >= 3) {
                            Icon(
                                imageVector = if (activeChapter ==
                                    3
                                ) {
                                    Icons.Default.ExpandLess
                                } else {
                                    Icons.Default.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        visible = activeChapter == 3
                    ) {
                        Column {
                            Spacer(modifier = Modifier.height(12.dp))

                            AccountSetupStep(
                                label = label,
                                onLabelChange = { label = it },
                                amountText = amountText,
                                onAmountTextChange = { amountText = it },
                                selectedCurrencyCode = selectedCurrencyCode,
                                onCurrencyCodeChange = { selectedCurrencyCode = it },
                                currencies = currencies,
                                selectedAccountType = selectedAccountType,
                                onAccountTypeChange = { selectedAccountType = it },
                                accountTypes = accountTypes,
                                description = description,
                                onDescriptionChange = { description = it },
                                accountColor = accountColor,
                                onAccountColorChange = { accountColor = it }
                            )
                        }
                    }
                }
            }
        }

        // ==========================================
        // FIXED BOTTOM BAR (Lifted Restore Icon CTA & Get Started)
        // ==========================================
        Surface(
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        onApplyPrivacySettings()
                        showRestoreBottomSheet = true
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = stringResource(R.string.onboarding_btn_restore),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Button(
                    enabled = maxChapterReached >= 3,
                    onClick = {
                        val parsedAmount = amountText.toBigDecimalOrNull() ?: BigDecimal.ZERO
                        val finalLabel = label.ifBlank { "Cash" }
                        val account = Account(
                            label = finalLabel,
                            currency = selectedCurrencyCode,
                            openingBalance = parsedAmount.movePointRight(2).longValueExact(),
                            description = description,
                            type = selectedAccountType,
                            color = accountColor
                        )
                        onFinishAccountSetup(account)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_get_started),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    if (showRestoreBottomSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRestoreBottomSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_restore_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.onboarding_restore_from_local))
                    },
                    leadingContent = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showRestoreBottomSheet = false
                            onRestoreLocalClick()
                        }
                )

                if (syncAccounts.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    syncAccounts.forEach { accountName ->
                        ListItem(
                            headlineContent = { Text(accountName) },
                            leadingContent = {
                                Icon(
                                    Icons.Default.CloudDownload,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showRestoreBottomSheet = false
                                    onRestoreCloudClick(accountName)
                                }
                        )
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
                            headlineContent = { Text(backendLabel) },
                            leadingContent = {
                                Icon(
                                    Icons.Default.Cloud,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showRestoreBottomSheet = false
                                    onStartSyncBackendClick(backendId)
                                }
                        )
                    }
                }

                if (isBankingAvailable) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    ListItem(
                        headlineContent = { Text("Banking") },
                        leadingContent = {
                            Icon(
                                Icons.Default.AccountBalance,
                                contentDescription = null
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showRestoreBottomSheet = false
                                onStartBankingClick()
                            }
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun PrivacyFeatureRow(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Preview(showBackground = true)
@Composable
fun WelcomeStepPreview() {
    MaterialTheme {
        Surface {
            WelcomeStep(
                sqlEncrypt = false,
                onSqlEncryptChanged = {},
                trackingEnabled = true,
                onTrackingChanged = {},
                crashReportsEnabled = true,
                onCrashReportsChanged = {},
                autoBackupEnabled = false,
                onAutoBackupChanged = {},
                backupPassphrase = rememberTextFieldState(),
                onLearnMoreEncrypt = {},
                onApplyPrivacySettings = {},
                initialLabel = "Cash",
                currencies = emptyList(),
                defaultCurrencyCode = "EUR",
                accountTypes = emptyList(),
                onFinishAccountSetup = {},
                onRestoreLocalClick = {},
                onRestoreCloudClick = {},
                onStartSyncBackendClick = {},
                onStartBankingClick = {},
                syncAccounts = listOf("myname@nextcloud.org"),
                availableSyncBackends = listOf(
                    1 to "WebDAV / Nextcloud",
                    2 to "Dropbox",
                    3 to "Google Drive"
                ),
                isBankingAvailable = true
            )
        }
    }
}
