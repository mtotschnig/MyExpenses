package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.totschnig.myexpenses.BuildConfig
import org.totschnig.myexpenses.feature.IWebInputService
import org.totschnig.myexpenses.feature.ServerStateObserver
import org.totschnig.myexpenses.feature.WebUiBinder

class WebUiViewModel(application: Application) : AndroidViewModel(application) {
    private var webInputService: IWebInputService? = null
    private var webInputServiceBound: Boolean = false
    private val _serviceState: MutableSharedFlow<Result<String?>> =
        MutableSharedFlow(extraBufferCapacity = 1)
    val serviceState: SharedFlow<Result<String?>> = _serviceState
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, service: IBinder) {
            webInputService = (service as WebUiBinder).getService()?.apply {
                registerObserver(object : ServerStateObserver {
                    override fun postAddress(address: String) {
                        _serviceState.tryEmit(Result.success(address))
                    }

                    override fun postException(throwable: Throwable) {
                        _serviceState.tryEmit(Result.failure(throwable))
                    }

                    override fun onStopped() {
                        _serviceState.tryEmit(Result.success(null))
                    }
                })
            }
            webInputServiceBound = true
        }

        override fun onServiceDisconnected(className: ComponentName) {
            webInputServiceBound = false
        }
    }

    fun bind(context: Context) = getServiceIntent().mapCatching {
        if (!context.bindService(it, serviceConnection, Context.BIND_AUTO_CREATE)) {
            throw Exception("Unable to bind to service $it")
        }
    }

    fun unbind(context: Context) {
        if (webInputServiceBound) {
            context.unbindService(serviceConnection)
            webInputService?.unregisterObserver()
            webInputService = null
            webInputServiceBound = false
        }
    }

    companion object {
        private const val WEB_INPUT_SERVICE_CLASS = "org.totschnig.webui.WebInputService"

        val isWebUiClassAvailable: Boolean
            get() = try {
                Class.forName(
                    WEB_INPUT_SERVICE_CLASS,
                    false,
                    WebUiViewModel::class.java.classLoader
                )
                true
            } catch (_: ClassNotFoundException) {
                false
            }

        fun getServiceIntent(require: Boolean = true): Result<Intent> = runCatching {
            Intent().apply {
                setClassName(
                    BuildConfig.APPLICATION_ID,
                    Class.forName(WEB_INPUT_SERVICE_CLASS).name
                )
            }
        }.onFailure {
            if (require) {
                IWebInputService.report(it)
            }
        }
    }
}
