package org.totschnig.myexpenses.preference

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType.Companion.PrimaryNotEditable
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceDialogFragmentCompat
import java.text.DateFormatSymbols
import java.time.Month
import java.util.Locale
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.compose.AppTheme
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.getLocale

class YearStartDialogFragmentCompat : PreferenceDialogFragmentCompat() {

    private var selectedMonth = 1
    private var selectedDay = 1

    override fun onPrepareDialogBuilder(builder: AlertDialog.Builder) {
        super.onPrepareDialogBuilder(builder)
        val prefHandler = (requireActivity() as BaseActivity).prefHandler
        val initialYearStart = prefHandler.yearStart
        selectedMonth = initialYearStart.monthValue
        selectedDay = initialYearStart.dayOfMonth

        val composeView = ComposeView(requireContext()).apply {
            setContent {
                AppTheme {
                    YearStartPickerContent(
                        initialMonth = selectedMonth,
                        initialDay = selectedDay,
                        onSelectionChanged = { month, day ->
                            selectedMonth = month
                            selectedDay = day
                        }
                    )
                }
            }
        }
        builder.setView(composeView)
    }

    override fun onDialogClosed(positiveResult: Boolean) {
        if (positiveResult) {
            val preference = preference
            val monthDayString = String.format(Locale.ROOT, "%02d-%02d", selectedMonth, selectedDay)
            if (preference.callChangeListener(monthDayString)) {
                (requireActivity() as BaseActivity).prefHandler.putString(
                    PrefKey.GROUP_YEAR_STARTS,
                    monthDayString
                )
            }
        }
    }

    companion object {
        fun newInstance(key: String): YearStartDialogFragmentCompat =
            YearStartDialogFragmentCompat().apply {
                arguments = Bundle(1).apply {
                    putString(ARG_KEY, key)
                }
            }
    }
}

@Composable
private fun YearStartPickerContent(
    initialMonth: Int,
    initialDay: Int,
    onSelectionChanged: (month: Int, day: Int) -> Unit
) {
    var month by rememberSaveable { mutableIntStateOf(initialMonth) }
    var day by rememberSaveable { mutableIntStateOf(initialDay) }

    val context = LocalContext.current
    val locale = remember(context) { context.getLocale() }
    val months = remember(locale) { DateFormatSymbols.getInstance(locale).months.take(12) }
    val maxDays = remember(month) { Month.of(month).length(false) }

    if (day > maxDays) {
        day = maxDays
    }

    LaunchedEffect(month, day) {
        onSelectionChanged(month, day)
    }

    var monthExpanded by remember { mutableStateOf(false) }
    var dayExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Month selection (2f weight for more horizontal space)
        ExposedDropdownMenuBox(
            expanded = monthExpanded,
            onExpandedChange = { monthExpanded = !monthExpanded },
            modifier = Modifier.weight(2f)
        ) {
            OutlinedTextField(
                value = months.getOrNull(month - 1) ?: "",
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = monthExpanded)
                },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                modifier = Modifier.menuAnchor(PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = monthExpanded,
                onDismissRequest = { monthExpanded = false }
            ) {
                months.forEachIndexed { index, monthName ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = monthName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        onClick = {
                            month = index + 1
                            monthExpanded = false
                        }
                    )
                }
            }
        }

        // Day selection (1f weight)
        ExposedDropdownMenuBox(
            expanded = dayExpanded,
            onExpandedChange = { dayExpanded = !dayExpanded },
            modifier = Modifier.weight(1f)
        ) {
            OutlinedTextField(
                value = Utils.toLocalizedString(day),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dayExpanded) },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                modifier = Modifier.menuAnchor(PrimaryNotEditable)
            )
            ExposedDropdownMenu(
                expanded = dayExpanded,
                onDismissRequest = { dayExpanded = false }
            ) {
                for (dayNum in 1..maxDays) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = Utils.toLocalizedString(dayNum),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        onClick = {
                            day = dayNum
                            dayExpanded = false
                        }
                    )
                }
            }
        }
    }
}
