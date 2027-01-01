package org.totschnig.myexpenses.dialog

import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.activityViewModels
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.ManageSyncBackends
import org.totschnig.myexpenses.compose.ButtonRow
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.provider.KEY_SYNC_ACCOUNT_NAME
import org.totschnig.myexpenses.provider.SharingSettings
import org.totschnig.myexpenses.provider.SharingStatus
import org.totschnig.myexpenses.viewmodel.SharingBackend
import org.totschnig.myexpenses.viewmodel.SyncViewModel
import org.totschnig.myexpenses.viewmodel.saveSharing
import org.totschnig.myexpenses.viewmodel.sharingBackend

class PartyDebtSyncDialog : ComposeBaseDialogFragment3() {
    private val model: SyncViewModel by activityViewModels()

    override val title get() = getString(R.string.party_debt_sync)

    @Composable
    override fun ColumnScope.MainContent() {
        val name = requireNotNull(requireArguments().getString(KEY_SYNC_ACCOUNT_NAME))
        val result by produceState<Result<SharingBackend>?>(null, name) {
            value = model.sharingBackend(name)
        }
        val backend = result?.getOrNull()
        when {
            result == null -> CircularProgressIndicator()
            backend == null -> Text(stringResource(R.string.sharing_settings_error))
            else -> Options(backend)
        }
    }

    @Composable
    private fun ColumnScope.Options(backend: SharingBackend) {
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val canSync = model.licenceHandler.hasTrialAccessTo(ContribFeature.SYNCHRONIZATION)

        fun save(ids: Set<String>?) {
            saving = true
            scope.launch {
                val saved = model.saveSharing(backend, ids)
                saving = false
                failed = saved.isFailure
                if (saved.isSuccess && isAdded) {
                    if (ids != null) {
                        (requireActivity() as ManageSyncBackends).requestSync(backend.name)
                    }
                    dismiss()
                }
            }
        }
        SharingOptions(backend, canSync, saving, failed, { dismiss() }, ::save)
    }

    companion object {
        fun newInstance(name: String) = PartyDebtSyncDialog().apply {
            arguments = Bundle().apply { putString(KEY_SYNC_ACCOUNT_NAME, name) }
        }
    }
}

@Composable
internal fun ColumnScope.SharingOptions(
    backend: SharingBackend,
    canSync: Boolean,
    saving: Boolean,
    failed: Boolean,
    cancel: () -> Unit,
    save: (Set<String>?) -> Unit
) {
    val options = backend.settings
    var choices by remember(backend) { mutableStateOf(options.selected) }
    val selected = remember(choices, options) {
        options.withDependencies(choices + options.acknowledged)
    }
    var confirmed by remember(backend) { mutableStateOf(false) }
    Records(backend, choices, selected, !saving && canSync) { choices = it }
    if (options.matches.isNotEmpty()) {
        Row(
            Modifier.toggleable(confirmed, enabled = !saving, role = Role.Checkbox) {
                confirmed = it
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(confirmed, onCheckedChange = null)
            Text(stringResource(R.string.sharing_confirm_matches), Modifier.padding(8.dp))
        }
    }
    val ready = canSync && (confirmed || options.matches.isEmpty())
    Actions(options, failed, saving, ready, cancel) { save(if (it) selected else null) }
}

@Composable
private fun ColumnScope.Records(
    backend: SharingBackend,
    choices: Set<String>,
    selected: Set<String>,
    enabled: Boolean,
    select: (Set<String>) -> Unit
) {
    val options = backend.settings
    val byId = remember(options) { options.records.associateBy { it.uuid } }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        item {
            Text(
                stringResource(R.string.sharing_backend, backend.name, options.linkedAccounts),
                style = MaterialTheme.typography.titleMedium
            )
            Text(stringResource(options.message()), Modifier.padding(vertical = 8.dp))
            byId[options.conflict]?.let {
                Text(stringResource(R.string.sharing_problem_record, it.label))
            }
        }
        items(options.matches.toList()) {
            Text(stringResource(R.string.sharing_match, it.localName, it.remoteName))
        }
        items(options.incompleteDebts) {
            Text(stringResource(R.string.sharing_incomplete_debt, it))
        }
        item { Explanation(backend) }
        items(options.records, key = { it.uuid }) { row ->
            val id = row.uuid
            val checked = id in selected
            val editable = id !in options.acknowledged && (!checked || id in choices)
            Row(
                Modifier.fillMaxWidth().toggleable(
                    value = checked,
                    enabled = editable && enabled,
                    role = Role.Checkbox,
                    onValueChange = { select(if (it) choices + id else choices - id) }
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked, onCheckedChange = null, enabled = editable)
                Text(
                    if (row.debt) {
                        val owner = byId[row.dependency]?.label.orEmpty()
                        stringResource(R.string.sharing_debt, row.label, owner)
                    } else {
                        stringResource(R.string.sharing_party, row.label)
                    },
                    Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun Actions(
    options: SharingSettings,
    failed: Boolean,
    saving: Boolean,
    canSync: Boolean,
    cancel: () -> Unit,
    save: (Boolean) -> Unit
) {
    if (failed) Text(stringResource(R.string.sharing_settings_error))
    if (options.enabled) {
        TextButton(onClick = { save(false) }, enabled = !saving) {
            Text(stringResource(R.string.sharing_disable))
        }
    }
    ButtonRow {
        TextButton(onClick = cancel, enabled = !saving) {
            Text(stringResource(android.R.string.cancel))
        }
        TextButton(
            enabled = !saving && canSync && options.linkedAccounts > 0,
            onClick = { save(true) }
        ) {
            Text(
                stringResource(
                    if (options.enabled) R.string.sharing_retry else R.string.sharing_enable
                )
            )
        }
    }
}

@Composable
private fun Explanation(backend: SharingBackend) {
    val storage = if (backend.encrypted) R.string.sharing_encrypted else R.string.sharing_readable
    Text(stringResource(storage), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.sharing_details), Modifier.padding(vertical = 8.dp))
    Text(stringResource(R.string.sharing_scope))
    if (!backend.settings.enabled && backend.settings.acknowledged.isNotEmpty()) {
        Text(stringResource(R.string.sharing_resume), Modifier.padding(top = 8.dp))
    }
}

@StringRes
private fun SharingSettings.message() = when (status) {
    SharingStatus.OFF -> if (linkedAccounts == 0) R.string.link_first else R.string.sharing_disabled
    SharingStatus.PENDING -> R.string.sharing_pending
    SharingStatus.COMPLETE -> R.string.sharing_complete
    SharingStatus.INCOMPLETE -> R.string.sharing_incomplete
    SharingStatus.CONFLICT -> R.string.sharing_conflict
    SharingStatus.IDENTITY -> R.string.sharing_identity
    SharingStatus.HISTORY -> R.string.sharing_history
    SharingStatus.UNSUPPORTED -> R.string.sharing_unsupported
    SharingStatus.FAILED -> R.string.sharing_failed
}
