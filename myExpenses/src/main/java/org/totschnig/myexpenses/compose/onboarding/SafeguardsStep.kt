package org.totschnig.myexpenses.compose.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.distrib.DistributionHelper.distribution

@Composable
fun DatabaseEncryptionToggleRow(
    sqlEncrypt: Boolean,
    enabled: Boolean,
    onSqlEncryptChanged: (Boolean) -> Unit,
    onLearnMoreEncrypt: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = sqlEncrypt,
                    enabled = enabled,
                    onValueChange = onSqlEncryptChanged,
                    role = Role.Switch
                ),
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
                enabled = enabled,
                onCheckedChange = null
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
    }
}

@Composable
fun SafeguardsStep(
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
    onNextClick: () -> Unit,
    modifier: Modifier = Modifier,
    isBusy: Boolean = false,
    supportsTrackingAndCrashReporting: Boolean = distribution.supportsTrackingAndCrashReporting
) {
    val context = LocalContext.current
    var showBackupPassphrase by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.onboarding_privacy_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(12.dp))

        DatabaseEncryptionToggleRow(
            sqlEncrypt = sqlEncrypt,
            enabled = !isBusy,
            onSqlEncryptChanged = onSqlEncryptChanged,
            onLearnMoreEncrypt = onLearnMoreEncrypt
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        // Auto Backup Switch Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = autoBackupEnabled,
                    enabled = !isBusy,
                    onValueChange = onAutoBackupChanged,
                    role = Role.Switch
                ),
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
                enabled = !isBusy,
                onCheckedChange = null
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
                        stringResource(R.string.pref_security_export_passphrase_title)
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
                        enabled = !isBusy,
                        label = { Text(passphraseTitle) },
                        textObfuscationMode = if (showBackupPassphrase) {
                            TextObfuscationMode.Visible
                        } else {
                            TextObfuscationMode.RevealLastTyped
                        },
                        trailingIcon = {
                            IconButton(onClick = {
                                showBackupPassphrase = !showBackupPassphrase
                            }) {
                                Icon(
                                    imageVector = if (showBackupPassphrase) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = null
                                )
                            }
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
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = trackingEnabled,
                        enabled = !isBusy,
                        onValueChange = onTrackingChanged,
                        role = Role.Switch
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.pref_tracking_title),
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
                    enabled = !isBusy,
                    onCheckedChange = null
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Crash Reports Switch Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = crashReportsEnabled,
                        enabled = !isBusy,
                        onValueChange = onCrashReportsChanged,
                        role = Role.Switch
                    ),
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
                        text = stringResource(R.string.pref_category_title_crash_reports),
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
                    enabled = !isBusy,
                    onCheckedChange = null
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            enabled = !isBusy,
            onClick = onNextClick,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.Onboarding.SAFEGUARDS_NEXT)
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = stringResource(R.string.next_button_label),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
