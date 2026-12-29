/*   This file is part of My Expenses.
 *   My Expenses is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   My Expenses is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *   GNU General Public License for more details.
 *
 *   You should have received a copy of the GNU General Public License
 *   along with My Expenses.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.totschnig.myexpenses.activity

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import androidx.activity.viewModels
import androidx.core.os.BundleCompat
import com.evernote.android.state.State
import com.google.android.material.snackbar.Snackbar
import eltos.simpledialogfragment.SimpleDialog.OnDialogResultListener
import eltos.simpledialogfragment.form.Input
import eltos.simpledialogfragment.form.SimpleFormDialog
import javax.inject.Inject
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.dialog.BackupSourcesDialogFragment
import org.totschnig.myexpenses.dialog.ConfirmBackupDialogFragment
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment.Companion.KEY_COMMAND_POSITIVE
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment.Companion.KEY_POSITIVE_BUTTON_LABEL
import org.totschnig.myexpenses.dialog.ConfirmationDialogFragment.ConfirmationDialogListener
import org.totschnig.myexpenses.dialog.getDisplayName
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.preference.DecryptionException
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.SecurePreferenceDataStore
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.io.displayName
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.viewmodel.BackupViewModel
import org.totschnig.myexpenses.viewmodel.BackupViewModel.BackupState
import org.totschnig.myexpenses.viewmodel.BackupViewModel.BackupState.Running
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_ENCRYPT
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_FILE_PATH
import org.totschnig.myexpenses.viewmodel.RestoreViewModel.Companion.KEY_PASSWORD

class BackupRestoreActivity :
    RestoreActivity(),
    ConfirmationDialogListener,
    ConfirmBackupDialogFragment.ConfirmBackupDialogListener,
    OnDialogResultListener {

    @Inject
    lateinit var securePreferenceDataStore: SecurePreferenceDataStore

    private val backupViewModel: BackupViewModel by viewModels()

    override fun injectDependencies() {
        injector.inject(this)
    }

    @State
    var taskResult = RESULT_OK

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireApplication().appComponent.inject(backupViewModel)
        backupViewModel.getBackupState().observe(this) { backupState: BackupState ->
            val onDismissed: Snackbar.Callback = object : Snackbar.Callback() {
                override fun onDismissed(transientBottomBar: Snackbar, event: Int) {
                    if (event == DISMISS_EVENT_SWIPE || event == DISMISS_EVENT_ACTION) {
                        setResult(taskResult)
                        finish()
                    }
                }
            }
            when (backupState) {
                is BackupState.Prepared -> backupState.appDir.onSuccess { file ->
                    if (supportFragmentManager.findFragmentByTag(FRAGMENT_TAG_CONFIRM_BACKUP) ==
                        null
                    ) {
                        val isProtected = try {
                            !TextUtils.isEmpty(
                                securePreferenceDataStore.getString(
                                    prefHandler.getKey(PrefKey.EXPORT_PASSWORD),
                                    null
                                )
                            )
                        } catch (_: DecryptionException) {
                            abort(getString(R.string.backup_error_passphrase_decryption))
                            return@onSuccess
                        }
                        val message = StringBuilder().append(
                            getString(
                                R.string.warning_backup,
                                file.displayName
                            )
                        )
                            .append(" ")
                        if (isProtected) {
                            message.append(getString(R.string.warning_backup_protected)).append(" ")
                        } else if (prefHandler.getBoolean(PrefKey.PROTECTION_LEGACY, false) ||
                            prefHandler.getBoolean(PrefKey.PROTECTION_DEVICE_LOCK_SCREEN, false) ||
                            prefHandler.encryptDatabase
                        ) {
                            message.append(unencryptedBackupWarning).append(" ")
                        }
                        message.append(getString(R.string.continue_confirmation))
                        val accounts =
                            GenericAccountService.getAccountNames(this@BackupRestoreActivity)
                        ConfirmBackupDialogFragment.newInstance(
                            message.toString(),
                            isProtected,
                            accounts
                        ).show(supportFragmentManager, FRAGMENT_TAG_CONFIRM_BACKUP)
                    }
                }.onFailure {
                    abort(it.safeMessage)
                }

                is Running -> showSnackBarIndefinite(R.string.menu_backup)

                is BackupState.Completed -> {
                    backupState.result.onSuccess { (file, path, extraData) ->
                        if (supportFragmentManager.findFragmentByTag(FRAGMENT_TAG_CONFIRM_PURGE) ==
                            null
                        ) {
                            var message = getString(R.string.backup_success, path)
                            if (prefHandler.getBoolean(PrefKey.PERFORM_SHARE, false)) {
                                val uris = ArrayList<Uri>()
                                uris.add(file.uri)
                                baseViewModel.share(
                                    this,
                                    uris,
                                    prefHandler.requireString(PrefKey.SHARE_TARGET, "").trim(),
                                    "application/zip"
                                )
                            }
                            extraData.fold(
                                ifLeft = { purgeList ->
                                    if (purgeList.isEmpty()) {
                                        showDismissibleSnackBar(message, onDismissed)
                                    } else {
                                        dismissSnackBar()
                                        ConfirmationDialogFragment.newInstance(
                                            Bundle().apply {
                                                putInt(
                                                    ConfirmationDialogFragment.KEY_TITLE,
                                                    R.string.dialog_title_purge_backups
                                                )
                                                putString(
                                                    ConfirmationDialogFragment.KEY_MESSAGE,
                                                    buildString {
                                                        append(message)
                                                        append("\n")
                                                        append(getString(R.string.purge_backups))
                                                        append("\n")
                                                        append(
                                                            purgeList.joinToString("\n") {
                                                                " • " +
                                                                    (
                                                                        it.name
                                                                            ?: it.uri.toString()
                                                                        )
                                                            }
                                                        )
                                                    }
                                                )
                                                putInt(
                                                    KEY_COMMAND_POSITIVE,
                                                    R.id.PURGE_BACKUPS_COMMAND
                                                )
                                                putInt(
                                                    KEY_POSITIVE_BUTTON_LABEL,
                                                    R.string.menu_delete
                                                )
                                            }
                                        )
                                            .show(
                                                supportFragmentManager,
                                                FRAGMENT_TAG_CONFIRM_PURGE
                                            )
                                    }
                                },
                                ifRight = { list ->
                                    message += BackupViewModel.purgeResult2Message(this, list)
                                    showDismissibleSnackBar(message, onDismissed)
                                }
                            )
                        }
                    }.onFailure {
                        CrashHandler.report(it)
                        showDismissibleSnackBar(it.safeMessage, onDismissed)
                    }
                }

                is BackupState.Purged -> backupState.result.onSuccess {
                    showDismissibleSnackBar(
                        resources.getQuantityString(
                            R.plurals.purge_backup_success,
                            it,
                            it
                        ),
                        onDismissed
                    )
                }.onFailure {
                    CrashHandler.report(it)
                    showDismissibleSnackBar(it.safeMessage, onDismissed)
                }
            }
        }
        if (savedInstanceState != null) {
            val isRestoreAction =
                intent.action == ACTION_RESTORE || intent.action == Intent.ACTION_VIEW
            if (isRestoreAction &&
                supportFragmentManager.fragments.isEmpty() &&
                restoreViewModel.pendingRestoreArgs == null
            ) {
                abort()
            }
            return
        }
        when (intent.action ?: "") {
            ACTION_BACKUP -> {
                backupViewModel.prepare()
            }

            ACTION_RESTORE, Intent.ACTION_VIEW -> {
                BackupSourcesDialogFragment.newInstance(intent.data).show(
                    supportFragmentManager,
                    FRAGMENT_TAG_RESTORE
                )
            }
        }
    }

    private fun abort(message: String) {
        showMessage(message)
    }

    private fun showRestoreDialog(bundle: Bundle) {
        bundle.putInt(ConfirmationDialogFragment.KEY_TITLE, R.string.pref_restore_title)
        val message = (
            getString(
                R.string.warning_restore,
                contentResolver.getDisplayName(
                    BundleCompat.getParcelable(bundle, KEY_FILE_PATH, Uri::class.java)!!
                )
            ) +
                " " + getString(R.string.continue_confirmation)
            )
        bundle.putString(
            ConfirmationDialogFragment.KEY_MESSAGE,
            message
        )
        bundle.putInt(
            KEY_COMMAND_POSITIVE,
            R.id.RESTORE_COMMAND
        )
        ConfirmationDialogFragment.newInstance(bundle).show(
            supportFragmentManager,
            "RESTORE"
        )
    }

    private fun buildRestoreArgs(fileUri: Uri, encrypt: Boolean) =
        Bundle().apply {
            putParcelable(KEY_FILE_PATH, fileUri)
            putBoolean(KEY_ENCRYPT, encrypt)
        }

    override fun shouldKeepProgress(taskId: Int) = true

    override fun onPostRestoreTask(result: Result<Unit>) {
        super.onPostRestoreTask(result)
        result.onSuccess {
            taskResult = RESULT_RESTORE_OK
        }
    }

    val calledExternally: Boolean
        get() = Intent.ACTION_VIEW == intent.action

    val explicitEncryptChoice: Boolean?
        get() = intent.getBooleanExtra(KEY_ENCRYPT, false).takeIf {
            callingActivity == ComponentName(this, OnboardingActivity::class.java) &&
                intent.hasExtra(KEY_ENCRYPT)
        }

    fun onSourceSelected(
        mUri: Uri,
        encrypt: Boolean
    ) {
        val args = buildRestoreArgs(mUri, encrypt)
        backupViewModel.isEncrypted(mUri).observe(this) { result ->
            result.onFailure {
                showDismissibleSnackBar(
                    it.safeMessage,
                    object : Snackbar.Callback() {
                        override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                            finish()
                        }
                    }
                )
            }.onSuccess {
                if (it) {
                    SimpleFormDialog.build().msg(R.string.backup_is_encrypted)
                        .fields(
                            Input.password(KEY_PASSWORD)
                                .text(
                                    try {
                                        securePreferenceDataStore.getString(
                                            prefHandler.getKey(PrefKey.EXPORT_PASSWORD),
                                            ""
                                        )
                                    } catch (_: DecryptionException) {
                                        ""
                                    }
                                ).required()
                        )
                        .extra(args)
                        .show(this, DIALOG_TAG_PASSWORD)
                } else {
                    if (calledFromOnboarding) {
                        doRestore(args)
                    } else {
                        showRestoreDialog(args)
                    }
                }
            }
        }
    }

    override fun onResult(dialogTag: String, which: Int, extras: Bundle): Boolean {
        if (DIALOG_TAG_PASSWORD == dialogTag) {
            if (which == BUTTON_POSITIVE) {
                if (calledFromOnboarding) {
                    doRestore(extras)
                } else {
                    showRestoreDialog(extras)
                }
            } else {
                abort()
            }
            return true
        }
        return false
    }

    override fun onConfirmBackup(syncBackend: String?) {
        backupViewModel.doBackup(syncBackend, intent.getBooleanExtra(EXTRA_LENIENT_MODE, false))
    }

    override fun onCancelBackup() {
        abort()
    }

    override fun onPositive(args: Bundle, checked: Boolean) {
        super.onPositive(args, checked)
        when (args.getInt(KEY_COMMAND_POSITIVE)) {
            R.id.RESTORE_COMMAND -> {
                doRestore(args)
            }

            R.id.PURGE_BACKUPS_COMMAND -> {
                backupViewModel.purgeBackups()
            }
        }
    }

    override fun onNegative(args: Bundle) {
        abort()
    }

    private fun abort() {
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDismissOrCancel() {
        abort()
    }

    override fun onProgressDialogDismiss() {
        if (calledExternally) {
            restartAfterRestore()
        } else {
            setResult(taskResult)
            finish()
        }
    }

    override fun onMessageDialogDismissOrCancel() {
        abort()
    }

    override fun onFeatureError(throwable: Throwable, feature: Feature?) {
        val hadPendingRestore = restoreViewModel.pendingRestoreArgs != null
        super.onFeatureError(throwable, feature)
        if (hadPendingRestore && (feature == null || feature == Feature.SQLCRYPT)) {
            showDismissibleSnackBar(
                throwable.safeMessage,
                object : Snackbar.Callback() {
                    override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                        abort()
                    }
                }
            )
        }
    }

    companion object {
        const val FRAGMENT_TAG_CONFIRM_BACKUP = "CONFIRM_BACKUP"
        const val FRAGMENT_TAG_CONFIRM_PURGE = "CONFIRM_PURGE"
        private const val DIALOG_TAG_PASSWORD = "PASSWORD"
        const val ACTION_BACKUP = "BACKUP"
        const val ACTION_RESTORE = "RESTORE"

        // if this extra is passed in, backups will be done even if database cannot be opened
        // This should allow to back up data, even if app crashes on start due to a database upgrade failure
        // by starting settings screen from system settings
        const val EXTRA_LENIENT_MODE = "LENIENT_MODE"
    }
}
