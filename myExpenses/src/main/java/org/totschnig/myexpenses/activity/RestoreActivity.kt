package org.totschnig.myexpenses.activity

import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.dialog.ProgressDialogFragment
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.util.PermissionHelper
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.viewmodel.RestoreViewModel

abstract class RestoreActivity : ProtectedFragmentActivity() {
    protected val restoreViewModel: RestoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        injector.inject(restoreViewModel)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                restoreViewModel.publishProgress.collect { progress ->
                    progress?.let {
                        progressDialogFragment?.appendToMessage(progress)
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                restoreViewModel.result.collect { result ->
                    result?.let {
                        result.onFailure { throwable ->
                            progressDialogFragment?.appendToMessage(throwable.safeMessage)
                        }
                        progressDialogFragment?.onTaskCompleted()
                        onPostRestoreTask(it)
                        restoreViewModel.resultProcessed()
                    }
                }
            }
        }

        restoreViewModel.permissionRequested.observe(this) {
            if (it != null) {
                checkPermissionsForPlaner()
            }
        }
    }

    override fun onPermissionsGranted(requestCode: Int, perms: List<String>) {
        if (requestCode == PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR &&
            restoreViewModel.isWaitingForPermissionResult
        ) {
            if (PermissionHelper.hasCalendarPermission(this) ||
                perms.containsAll(PermissionHelper.PermissionGroup.CALENDAR.androidPermissions)
            ) {
                restoreViewModel.submitPermissionRequestResult(true)
            }
            return
        }
        super.onPermissionsGranted(requestCode, perms)
    }

    protected fun requireSqlCrypt() {
        if (!isSqlCryptLoaded) {
            featureManager.requestFeature(Feature.SQLCRYPT, this)
        }
    }

    protected val isSqlCryptLoaded
        get() = featureManager.isFeatureInstalled(Feature.SQLCRYPT, this)

    protected fun doRestore(args: Bundle) {
        val requiresEncryption = args.getBoolean(
            RestoreViewModel.KEY_ENCRYPT,
            prefHandler.encryptDatabase
        )
        args.putBoolean(RestoreViewModel.KEY_ENCRYPT, requiresEncryption)
        if (requiresEncryption && !isSqlCryptLoaded) {
            restoreViewModel.pendingRestoreArgs = args
            requireSqlCrypt()
        } else {
            startRestore(args)
        }
    }

    private fun startRestore(args: Bundle) {
        onBeforeStartRestore(args)
        supportFragmentManager
            .beginTransaction()
            .add(
                ProgressDialogFragment.newInstance(
                    getString(R.string.pref_restore_title),
                    true
                ),
                PROGRESS_TAG
            ).commitNow()
        restoreViewModel.startRestore(args)
    }

    protected open fun onBeforeStartRestore(args: Bundle) {}

    override fun onResume() {
        super.onResume()
        dispatchSqlCryptReadyIfLoaded()
    }

    override fun onFeatureAvailable(feature: Feature) {
        super.onFeatureAvailable(feature)
        if (feature == Feature.SQLCRYPT &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            dispatchSqlCryptReadyIfLoaded()
        }
    }

    override fun onFeatureError(throwable: Throwable, feature: Feature?) {
        super.onFeatureError(throwable, feature)
        if (feature == null || feature == Feature.SQLCRYPT) {
            restoreViewModel.pendingRestoreArgs = null
        }
    }

    override fun showWindow() {
        super.showWindow()
        dispatchSqlCryptReadyIfLoaded()
    }

    private fun dispatchSqlCryptReadyIfLoaded() {
        if (isSqlCryptLoaded && !requireApplication().isLocked) {
            val pendingArgs = restoreViewModel.pendingRestoreArgs
            if (pendingArgs != null) {
                restoreViewModel.pendingRestoreArgs = null
                featureManager.initActivity(this)
                startRestore(pendingArgs)
            } else {
                onSqlCryptReady()
            }
        }
    }

    protected open fun onSqlCryptReady() {}

    protected open fun onPostRestoreTask(result: Result<Unit>) {
        if (result.isSuccess) {
            licenceHandler.reset()
            // if the backup is password protected, we want to force the password
            // check
            // is it not enough to set mLastPause to zero, since it would be
            // overwritten by the callings activity onPause
            // hence we need to set isLocked if necessary
            val myApplication = requireApplication()
            myApplication.resetLastPause()
            if (myApplication.shouldLock(this)) {
                myApplication.lock()
            }
        }
    }

    override fun onPermissionsDenied(requestCode: Int, perms: List<String>) {
        if (requestCode == PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR &&
            restoreViewModel.isWaitingForPermissionResult
        ) {
            restoreViewModel.submitPermissionRequestResult(false)
        }
        super.onPermissionsDenied(requestCode, perms)
    }

    companion object {
        const val FRAGMENT_TAG_RESTORE = "RESTORE"
    }
}
