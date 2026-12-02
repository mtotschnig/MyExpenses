package org.totschnig.myexpenses.compose.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.CheckBoxWithLabel
import org.totschnig.myexpenses.model.sort.Sort

@Suppress("UnusedReceiverParameter")
@Composable
fun ColumnScope.SortSelect(
    sortByFlagFirst: MutableState<Boolean>,
    selectedSort: MutableState<Sort>,
    onCustomSort: () -> Unit
) {
    Text(
        stringResource(R.string.display_options_sort_list_by),
        style = MaterialTheme.typography.titleMedium
    )

    Spacer(Modifier.height(4.dp))

    CheckBoxWithLabel(
        label = stringResource(R.string.prioritize_flag_order),
        checked = sortByFlagFirst.value
    ) {
        sortByFlagFirst.value = it
    }
    RadioGroupSection(
        options = Sort.accountSortLabels,
        selectedIndex = Sort.accountSort.indexOf(selectedSort.value),
        onOptionSelected = { selectedSort.value = Sort.accountSort[it] },
        editableIndex = Sort.accountSort.indexOf(Sort.CUSTOM) to onCustomSort
    )
}

@Composable
private fun RadioGroupSection(
    options: List<Int>,
    selectedIndex: Int,
    onOptionSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    editableIndex: Pair<Int, () -> Unit>? = null
) {
    Column(modifier.selectableGroup()) {
        options.forEachIndexed { index, text ->
            val selected = index == selectedIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = selected,
                        onClick = { onOptionSelected(index) },
                        role = Role.RadioButton
                    )
                    .padding(horizontal = 0.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null
                )
                Text(
                    text = stringResource(text),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 8.dp)
                )
                if (editableIndex?.first == index && selected) {
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = editableIndex.second) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.menu_edit)
                        )
                    }
                }
            }
        }
    }
}
