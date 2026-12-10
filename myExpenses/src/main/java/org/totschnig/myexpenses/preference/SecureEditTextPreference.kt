package org.totschnig.myexpenses.preference

import android.content.Context
import android.text.InputType.TYPE_CLASS_NUMBER
import android.text.InputType.TYPE_CLASS_TEXT
import android.text.InputType.TYPE_MASK_CLASS
import android.text.InputType.TYPE_MASK_VARIATION
import android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
import android.util.AttributeSet
import androidx.preference.EditTextPreference
import com.google.android.material.textfield.TextInputLayout
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.injector

class SecureEditTextPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : EditTextPreference(context, attrs) {

    init {
        preferenceDataStore = context.injector.securePreferenceDataStore()
        dialogLayoutResource = R.layout.secure_edit_text_dialog

        attrs?.let {
            val a = context.obtainStyledAttributes(it, intArrayOf(android.R.attr.inputType))
            val inputType = a.getInt(0, TYPE_CLASS_TEXT)
            a.recycle()

            setOnBindEditTextListener { editText ->
                editText.inputType = inputType

                val typeClass = inputType and TYPE_MASK_CLASS
                val typeVariation = inputType and TYPE_MASK_VARIATION
                val isPassword = when (typeClass) {
                    TYPE_CLASS_TEXT ->
                        typeVariation == TYPE_TEXT_VARIATION_PASSWORD ||
                            typeVariation == TYPE_TEXT_VARIATION_WEB_PASSWORD

                    TYPE_CLASS_NUMBER -> typeVariation == TYPE_NUMBER_VARIATION_PASSWORD

                    else -> false
                }

                val textInputLayout = (editText.parent?.parent as? TextInputLayout)
                    ?: (editText.parent as? TextInputLayout)

                textInputLayout?.endIconMode = if (isPassword) {
                    TextInputLayout.END_ICON_PASSWORD_TOGGLE
                } else {
                    TextInputLayout.END_ICON_NONE
                }
            }
        }
    }

    override fun getPersistedString(defaultReturnValue: String?): String? = try {
        super.getPersistedString(defaultReturnValue)
    } catch (_: DecryptionException) {
        defaultReturnValue
    }
}
