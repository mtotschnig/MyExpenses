package org.totschnig.myexpenses.fragment.preferences

import android.content.SharedPreferences
import android.os.Bundle
import android.text.TextUtils
import androidx.annotation.Keep
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.Preference.OnPreferenceChangeListener
import java.time.LocalDate
import java.time.LocalTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.feature.OcrTotalIndicators
import org.totschnig.myexpenses.myApplication
import org.totschnig.myexpenses.preference.PrefKey

@Keep
class PreferencesOcrFragment : BasePreferenceFragment() {

    override val preferencesResId = R.xml.preferences_ocr

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)

        val locale = Locale.getDefault()
        val defaultTotalIndicators =
            OcrTotalIndicators.forLocale(requireContext().myApplication.userPreferredLocale)
                .joinToString("\n")
        val ocrTotalIndicatorsPref =
            requirePreference<EditTextPreference>(PrefKey.OCR_TOTAL_INDICATORS)
        ocrTotalIndicatorsPref.setOnBindEditTextListener { editText ->
            if (editText.text.isNullOrBlank()) {
                editText.setText(defaultTotalIndicators)
                editText.setSelection(editText.text.length)
            }
        }
        ocrTotalIndicatorsPref.onPreferenceChangeListener =
            OnPreferenceChangeListener { preference, newValue ->
                val value = (newValue as String).trim()
                if (value.isEmpty() || value == defaultTotalIndicators) {
                    (preference as EditTextPreference).text = null
                    false
                } else {
                    true
                }
            }

        val ocrDatePref = requirePreference<EditTextPreference>(PrefKey.OCR_DATE_FORMATS)
        ocrDatePref.onPreferenceChangeListener = OnPreferenceChangeListener { _, newValue ->
            TextUtils.isEmpty(newValue as String) || try {
                for (line in newValue.lines()) {
                    LocalDate.now().format(DateTimeFormatter.ofPattern(line))
                }
                true
            } catch (_: Exception) {
                preferenceActivity.showSnackBar(R.string.date_format_illegal)
                false
            }
        }
        if ("" == prefHandler.getString(PrefKey.OCR_DATE_FORMATS, "")) {
            val shortFormat = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT,
                null,
                IsoChronology.INSTANCE,
                locale
            )
            val mediumFormat = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.MEDIUM,
                null,
                IsoChronology.INSTANCE,
                locale
            )
            ocrDatePref.text = shortFormat + "\n" + mediumFormat
        }

        val ocrTimePref = requirePreference<EditTextPreference>(PrefKey.OCR_TIME_FORMATS)
        ocrTimePref.onPreferenceChangeListener = OnPreferenceChangeListener { _, newValue ->
            TextUtils.isEmpty(newValue as String) || try {
                for (line in newValue.lines()) {
                    LocalTime.now().format(DateTimeFormatter.ofPattern(line))
                }
                true
            } catch (_: Exception) {
                preferenceActivity.showSnackBar(R.string.date_format_illegal)
                false
            }
        }

        if ("" == prefHandler.getString(PrefKey.OCR_TIME_FORMATS, "")) {
            val shortFormat = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                null,
                FormatStyle.SHORT,
                IsoChronology.INSTANCE,
                locale
            )
            val mediumFormat = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                null,
                FormatStyle.MEDIUM,
                IsoChronology.INSTANCE,
                locale
            )
            ocrTimePref.text = shortFormat + "\n" + mediumFormat
        }

        this.requirePreference<ListPreference>(PrefKey.OCR_ENGINE).isVisible =
            preferenceActivity.ocrViewModel.shouldShowEngineSelection()
        configureOcrEnginePrefs()
    }

    fun configureOcrEnginePrefs() {
        val tesseract = findPreference<ListPreference>(PrefKey.TESSERACT_LANGUAGE)
        val mlkit = findPreference<ListPreference>(PrefKey.MLKIT_SCRIPT)
        val ocrCrop = findPreference<Preference>(PrefKey.OCR_CROP)
        if (tesseract != null && mlkit != null) {
            preferenceActivity.ocrViewModel.configureOcrEnginePrefs(tesseract, mlkit, ocrCrop)
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        when (key) {
            getKey(PrefKey.OCR_ENGINE) -> configureOcrEnginePrefs()
        }
    }
}
