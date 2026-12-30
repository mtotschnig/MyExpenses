package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import javax.inject.Inject
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.feature.Callback
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.viewmodel.data.Event

class FeatureViewModel(application: Application) : AndroidViewModel(application) {
    @Inject
    lateinit var featureManager: FeatureManager

    private fun postAsEvent(state: FeatureState) {
        featureState.postValue(Event(state))
    }

    fun registerCallback() {
        featureManager.registerCallback(object : Callback {
            override fun onFeatureAvailable(feature: Feature) {
                postAsEvent(FeatureState.FeatureAvailable(feature))
            }

            override fun onAsyncStartedFeature(feature: Feature) {
                postAsEvent(FeatureState.FeatureLoading(feature))
            }

            override fun onAsyncStartedLanguage(displayLanguage: String) {
                postAsEvent(FeatureState.LanguageLoading(displayLanguage))
            }

            override fun onConfirmationRequired(sessionId: Int, feature: Feature?) {
                postAsEvent(FeatureState.ConfirmationRequired(sessionId, feature))
            }

            override fun onError(throwable: Throwable, feature: Feature?) {
                postAsEvent(FeatureState.Error(throwable, feature))
            }

            override fun onLanguageAvailable(language: String) {
                postAsEvent(FeatureState.LanguageAvailable(language))
            }
        })
    }

    fun unregisterCallback() {
        featureManager.unregister()
    }

    fun startConfirmationDialog(
        sessionId: Int,
        launcher: ActivityResultLauncher<IntentSenderRequest>
    ): Boolean = featureManager.startConfirmationDialog(sessionId, launcher)

    fun onConfirmationResult(confirmed: Boolean) {
        featureManager.onConfirmationResult(confirmed)
    }

    sealed class FeatureState {
        class Error(val throwable: Throwable, val feature: Feature? = null) : FeatureState()

        class ConfirmationRequired(val sessionId: Int, val feature: Feature? = null) :
            FeatureState()

        class FeatureLoading(val feature: Feature) : FeatureState()

        class LanguageLoading(val language: String) : FeatureState()

        class FeatureAvailable(val feature: Feature) : FeatureState()

        class LanguageAvailable(val language: String) : FeatureState()
    }

    private val featureState = MutableLiveData<Event<FeatureState>>()

    fun getFeatureState(): LiveData<Event<FeatureState>> = featureState

    fun isFeatureAvailable(context: Context, feature: Feature) =
        featureManager.isFeatureInstalled(feature, context)

    fun requestFeature(activity: BaseActivity, feature: Feature) =
        featureManager.requestFeature(feature, activity)

    fun requireFeature(activity: BaseActivity, feature: Feature) {
        if (!isFeatureAvailable(activity, feature)) requestFeature(activity, feature)
    }

    fun requireFeature(activity: BaseActivity, feature: Feature, onAvailable: () -> Unit) {
        if (isFeatureAvailable(activity, feature)) {
            onAvailable()
        } else {
            requestFeature(activity, feature)
        }
    }
}
