package org.totschnig.myexpenses.compose.onboarding

import androidx.appcompat.R as RA
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType.Companion.PrimaryNotEditable
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.viewmodel.data.Currency

@Composable
fun AccountSetupStep(
    labelState: TextFieldState,
    amountState: TextFieldState,
    selectedCurrencyCode: String,
    onCurrencyCodeChange: (String) -> Unit,
    currencies: List<Currency>,
    selectedAccountType: AccountType,
    onAccountTypeChange: (AccountType) -> Unit,
    accountTypes: List<AccountType>,
    descriptionState: TextFieldState,
    accountColor: Int,
    onAccountColorChange: (Int) -> Unit,
    onGetStartedClick: () -> Unit,
    modifier: Modifier = Modifier,
    isBusy: Boolean = false
) {
    val context = LocalContext.current
    var moreOptionsExpanded by rememberSaveable { mutableStateOf(false) }

    var currencyDropdownExpanded by rememberSaveable { mutableStateOf(false) }
    var typeDropdownExpanded by rememberSaveable { mutableStateOf(false) }

    val presetColors = remember {
        listOf(
            0xFFF44336.toInt(), 0xFFE91E63.toInt(), 0xFF9C27B0.toInt(),
            0xFF673AB7.toInt(), 0xFF3F51B5.toInt(), 0xFF2196F3.toInt(),
            0xFF009688.toInt(), 0xFF4CAF50.toInt(), 0xFFFF9800.toInt()
        )
    }

    val groupedAccountTypes = remember(accountTypes, context) {
        accountTypes.groupBy { it.isAsset }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.onboarding_account_setup_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Account Name
            OutlinedTextField(
                value = labelState.text.toString(),
                onValueChange = { text -> labelState.edit { replace(0, length, text) } },
                label = { Text(stringResource(R.string.label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Opening Balance Amount
            OutlinedTextField(
                value = amountState.text.toString(),
                onValueChange = { text -> amountState.edit { replace(0, length, text) } },
                label = { Text(stringResource(R.string.opening_balance)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Currency Selector (ExposedDropdownMenuBox)
            ExposedDropdownMenuBox(
                expanded = currencyDropdownExpanded,
                onExpandedChange = { currencyDropdownExpanded = !currencyDropdownExpanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = selectedCurrencyCode,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.currency)) },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(
                            expanded = currencyDropdownExpanded
                        )
                    },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(PrimaryNotEditable)
                )

                ExposedDropdownMenu(
                    expanded = currencyDropdownExpanded,
                    onDismissRequest = { currencyDropdownExpanded = false }
                ) {
                    currencies.forEach { currency ->
                        DropdownMenuItem(
                            text = { Text("${currency.code} - ${currency.displayName}") },
                            onClick = {
                                onCurrencyCodeChange(currency.code)
                                currencyDropdownExpanded = false
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // More Options Toggle
            if (!moreOptionsExpanded) {
                TextButton(
                    onClick = { moreOptionsExpanded = true },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(RA.string.abc_action_menu_overflow_description))
                }
            }

            // Expandable Options
            AnimatedVisibility(visible = moreOptionsExpanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = descriptionState.text.toString(),
                        onValueChange = { text ->
                            descriptionState.edit {
                                replace(
                                    0,
                                    length,
                                    text
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.description)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Account Type Selector (ExposedDropdownMenuBox)
                    ExposedDropdownMenuBox(
                        expanded = typeDropdownExpanded,
                        onExpandedChange = { typeDropdownExpanded = !typeDropdownExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = selectedAccountType.title(context),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.type)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(
                                    expanded = typeDropdownExpanded
                                )
                            },
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(PrimaryNotEditable)
                        )

                        ExposedDropdownMenu(
                            expanded = typeDropdownExpanded,
                            onDismissRequest = { typeDropdownExpanded = false }
                        ) {
                            // Assets Section
                            groupedAccountTypes[true]?.let { assets ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                R.string.balance_sheet_section_assets
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    onClick = {},
                                    enabled = false
                                )
                                assets.sortedBy { it.title(context) }.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.title(context)) },
                                        onClick = {
                                            onAccountTypeChange(type)
                                            typeDropdownExpanded = false
                                        }
                                    )
                                }
                            }

                            // Liabilities Section
                            groupedAccountTypes[false]?.let { liabilities ->
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                R.string.balance_sheet_section_liabilities
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    },
                                    onClick = {},
                                    enabled = false
                                )
                                liabilities.sortedBy { it.title(context) }.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.title(context)) },
                                        onClick = {
                                            onAccountTypeChange(type)
                                            typeDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Color Selection
                    Text(
                        text = stringResource(R.string.color),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        presetColors.forEach { colorInt ->
                            val isSelected = accountColor == colorInt
                            var isFocused by remember { mutableStateOf(false) }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .border(
                                        width = if (isFocused) 3.dp else 0.dp,
                                        color = if (isFocused) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.Transparent
                                        },
                                        shape = CircleShape
                                    )
                                    .padding(3.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .clickable { onAccountColorChange(colorInt) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    val isDarkColor = Color(colorInt).luminance() < 0.5f
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (isDarkColor) Color.White else Color.Black,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            enabled = !isBusy,
            onClick = onGetStartedClick,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.Onboarding.GET_STARTED)
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = stringResource(R.string.onboarding_get_started),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
