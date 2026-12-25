package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

open class PrintViewModel(application: Application) :
    ContentResolvingAndroidViewModel(application) {
    private val _pdfResult: MutableStateFlow<Result<Pair<Uri, String>>?> = MutableStateFlow(null)
    val pdfResult: StateFlow<Result<Pair<Uri, String>>?> = _pdfResult

    fun publishPdfResult(result: Result<Pair<Uri, String>>?) {
        _pdfResult.update { result }
    }

    fun pdfResultProcessed() {
        publishPdfResult(null)
    }
}
