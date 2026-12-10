package org.totschnig.myexpenses.preference

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecurePreferenceDataStoreTest {

    @Test
    fun getString_whenKeyNotPresent_returnsDefaultValue() {
        val mockPrefs = mock<SharedPreferences>()
        whenever(mockPrefs.getString(eq("testKey"), anyOrNull())).thenReturn(null)

        val mockContext = mock<Context>()
        whenever(mockContext.getSharedPreferences(eq("secure_user_prefs"), any())).thenReturn(
            mockPrefs
        )

        val store = SecurePreferenceDataStore(mockContext)

        assertThat(store.getString("testKey", "defaultValue")).isEqualTo("defaultValue")
        assertThat(store.getString("testKey", null)).isNull()
    }

    @Test
    fun getString_whenDecryptionFails_throwsDecryptionException() {
        val mockPrefs = mock<SharedPreferences>()
        val shortEncryptedData = Base64.encodeToString(ByteArray(5), Base64.NO_WRAP)
        whenever(mockPrefs.getString(eq("testKey"), anyOrNull())).thenReturn(shortEncryptedData)

        val mockContext = mock<Context>()
        whenever(mockContext.getSharedPreferences(eq("secure_user_prefs"), any())).thenReturn(
            mockPrefs
        )

        val store = SecurePreferenceDataStore(mockContext)

        assertThrows(DecryptionException::class.java) {
            store.getString("testKey", null)
        }
    }
}
