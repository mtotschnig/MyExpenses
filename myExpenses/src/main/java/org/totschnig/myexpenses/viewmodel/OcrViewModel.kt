package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.liveData
import androidx.lifecycle.viewModelScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.feature.OcrFeature
import org.totschnig.myexpenses.preference.PrefKey

@Suppress("TooManyFunctions")
class OcrViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    var pendingCaptureUri: Uri?
        get() = savedStateHandle[KEY_PENDING_CAPTURE_URI]
        set(value) {
            savedStateHandle[KEY_PENDING_CAPTURE_URI] = value
        }

    private val ocrFeature: OcrFeature
        get() = getApplication<MyApplication>().appComponent.ocrFeature() ?: object : OcrFeature {}

    private var savedOnResult: ((Uri) -> Unit)? = null
    private var savedOnException: ((Exception) -> Unit)? = null
    private var savedOnCancel: (() -> Unit)? = null
    private val _preparedCaptureResult: MutableStateFlow<Result<Uri>?> = MutableStateFlow(null)
    val preparedCaptureResult: StateFlow<Result<Uri>?> = _preparedCaptureResult

    fun tessDataExists() = liveData(context = viewModelScope.coroutineContext + Dispatchers.IO) {
        emit(ocrFeature.isAvailable(getApplication<MyApplication>()))
    }

    fun downloadTessData() = liveData(context = viewModelScope.coroutineContext + Dispatchers.IO) {
        emit(ocrFeature.downloadTessData(getApplication()))
    }

    fun showPreview(uri: Uri, fragmentManager: FragmentManager) {
        ocrFeature.showPreview(uri, fragmentManager)
    }

    fun registerCaptureLaunchers(
        baseActivity: BaseActivity,
        onResult: (Uri) -> Unit = {
            showPreview(it, baseActivity.supportFragmentManager)
        },
        onException: (Exception) -> Unit = { baseActivity.processImageCaptureError(it) },
        onCancel: (() -> Unit)? = null
    ) {
        savedOnResult = onResult
        savedOnException = onException
        savedOnCancel = onCancel
        ocrFeature.registerCaptureLaunchers(baseActivity, onResult, onException, onCancel)
    }

    fun startCapture(
        baseActivity: BaseActivity,
        fileName: String = "SCAN",
        withCrop: Boolean = baseActivity.prefHandler.getBoolean(PrefKey.OCR_CROP, true)
    ) {
        val onResult = savedOnResult ?: {
            showPreview(it, baseActivity.supportFragmentManager)
        }
        val onException = savedOnException ?: { baseActivity.processImageCaptureError(it) }
        val onCancel = savedOnCancel
        ocrFeature.registerCaptureLaunchers(baseActivity, onResult, onException, onCancel)
        ocrFeature.startCapture(baseActivity, fileName, withCrop)
    }

    fun runCapturePreparation(block: suspend () -> Uri) {
        viewModelScope.launch {
            _preparedCaptureResult.value = try {
                Result.success(withContext(Dispatchers.IO) { block() })
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun clearPreparedCaptureResult() {
        _preparedCaptureResult.value = null
    }

    fun handleOcrData(intent: Intent?, fragmentManager: FragmentManager) {
        ocrFeature.handleData(intent, fragmentManager)
    }

    fun offerTessDataDownload(baseActivity: BaseActivity) {
        ocrFeature.offerInstall(baseActivity)
    }

    fun configureOcrEnginePrefs(
        tesseract: ListPreference,
        mlkit: ListPreference,
        ocrCrop: Preference?
    ) {
        ocrFeature.configureOcrEnginePrefs(tesseract, mlkit, ocrCrop)
    }

    fun configureAttachPicturePrefs(
        gmsDocumentScanner: Preference?,
        cameraCategory: PreferenceGroup?
    ) {
        ocrFeature.configureAttachPicturePrefs(gmsDocumentScanner, cameraCategory)
    }

    fun shouldShowEngineSelection() = ocrFeature.shouldShowEngineSelection()

    companion object {
        private const val KEY_PENDING_CAPTURE_URI = "pendingCaptureUri"
    }
}
