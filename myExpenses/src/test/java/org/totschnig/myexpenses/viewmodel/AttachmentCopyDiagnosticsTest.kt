package org.totschnig.myexpenses.viewmodel

import android.content.ContentResolver
import androidx.core.net.toUri
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.exception.AttachmentCopyStreamException
import org.totschnig.myexpenses.exception.AttachmentDestinationWriteException
import org.totschnig.myexpenses.exception.AttachmentSourceReadException

@RunWith(RobolectricTestRunner::class)
class AttachmentCopyDiagnosticsTest {

    private val driveUri =
        """content://com.google.android.apps.docs.storage/document/secret-invoice-2026.pdf"""
            .toUri()
    private val destUri =
        """content://org.totschnig.myexpenses.fileprovider/external-files/Pictures/secret-invoice-2026.pdf"""
            .toUri()

    @Test
    fun copyAttachment_succeedsAndClosesStreams() {
        val resolver = mock(ContentResolver::class.java)
        var inputClosed = false
        var outputClosed = false
        val payload = "pdf-bytes".toByteArray()
        val input = object : ByteArrayInputStream(payload) {
            override fun close() {
                inputClosed = true
                super.close()
            }
        }
        val output = object : ByteArrayOutputStream() {
            override fun close() {
                outputClosed = true
                super.close()
            }
        }
        `when`(resolver.openInputStream(driveUri)).thenReturn(input)
        `when`(resolver.openOutputStream(destUri)).thenReturn(output)

        TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")

        assertThat(output.toByteArray()).isEqualTo(payload)
        assertThat(inputClosed).isTrue()
        assertThat(outputClosed).isTrue()
    }

    @Test
    fun copyAttachment_wrapsSourceFileNotFoundWithProviderAuthority() {
        val resolver = mock(ContentResolver::class.java)
        val rootCause = FileNotFoundException("open failed: ENOENT (No such file or directory)")
        `when`(resolver.openInputStream(driveUri)).thenThrow(rootCause)

        val exception = assertThrows(AttachmentSourceReadException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.stage).isEqualTo("open_input")
        assertThat(exception.sourceScheme).isEqualTo("content")
        assertThat(exception.sourceAuthority).isEqualTo("com.google.android.apps.docs.storage")
        assertThat(exception.destAuthority).isEqualTo("org.totschnig.myexpenses.fileprovider")
        assertThat(exception.mimeType).isEqualTo("application/pdf")
        assertThat(exception.message).contains("com.google.android.apps.docs.storage")
        assertThat(exception.message).doesNotContain("secret-invoice-2026.pdf")
        assertThat(exception.toCustomData()).containsExactly(
            "attachmentStage", "open_input",
            "attachmentSourceScheme", "content",
            "attachmentSourceAuthority", "com.google.android.apps.docs.storage",
            "attachmentMimeType", "application/pdf",
            "attachmentDestAuthority", "org.totschnig.myexpenses.fileprovider"
        )
    }

    @Test
    fun copyAttachment_wrapsSourceSecurityException() {
        val resolver = mock(ContentResolver::class.java)
        val rootCause = SecurityException("Permission Denial")
        `when`(resolver.openInputStream(driveUri)).thenThrow(rootCause)

        val exception = assertThrows(AttachmentSourceReadException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.sourceAuthority).isEqualTo("com.google.android.apps.docs.storage")
    }

    @Test
    fun copyAttachment_wrapsNullSourceStream() {
        val resolver = mock(ContentResolver::class.java)
        `when`(resolver.openInputStream(driveUri)).thenReturn(null)

        val exception = assertThrows(AttachmentSourceReadException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(exception.cause).isNull()
        assertThat(exception.message).contains("null stream")
    }

    @Test
    fun copyAttachment_wrapsDestinationFailureAndClosesInput() {
        val resolver = mock(ContentResolver::class.java)
        var inputClosed = false
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            override fun close() {
                inputClosed = true
                super.close()
            }
        }
        val rootCause = FileNotFoundException("open failed: ENOENT (No such file or directory)")
        `when`(resolver.openInputStream(driveUri)).thenReturn(input)
        `when`(resolver.openOutputStream(destUri)).thenThrow(rootCause)

        val exception = assertThrows(AttachmentDestinationWriteException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(inputClosed).isTrue()
        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.stage).isEqualTo("open_output")
        assertThat(exception.destAuthority).isEqualTo("org.totschnig.myexpenses.fileprovider")
        assertThat(exception.message).doesNotContain("secret-invoice-2026.pdf")
        verify(resolver, never()).delete(destUri, null, null)
    }

    @Test
    fun copyAttachment_wrapsCopyStreamFailureAndClosesBothStreams() {
        val resolver = mock(ContentResolver::class.java)
        var inputClosed = false
        var outputClosed = false
        val rootCause = IOException("Connection reset")
        val input = object : InputStream() {
            override fun read(): Int = throw rootCause

            override fun read(b: ByteArray, off: Int, len: Int): Int = throw rootCause

            override fun close() {
                inputClosed = true
            }
        }
        val output = object : ByteArrayOutputStream() {
            override fun close() {
                outputClosed = true
                super.close()
            }
        }
        `when`(resolver.openInputStream(driveUri)).thenReturn(input)
        `when`(resolver.openOutputStream(destUri)).thenReturn(output)

        val exception = assertThrows(AttachmentCopyStreamException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(inputClosed).isTrue()
        assertThat(outputClosed).isTrue()
        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.stage).isEqualTo("copy_stream")
        verify(resolver).delete(destUri, null, null)
    }

    @Test
    fun copyAttachment_wrapsOutputCloseFailure() {
        val resolver = mock(ContentResolver::class.java)
        val rootCause = IOException("ENOSPC on close")
        val input = ByteArrayInputStream("pdf-bytes".toByteArray())
        val output = object : ByteArrayOutputStream() {
            override fun close(): Unit = throw rootCause
        }
        `when`(resolver.openInputStream(driveUri)).thenReturn(input)
        `when`(resolver.openOutputStream(destUri)).thenReturn(output)

        val exception = assertThrows(AttachmentCopyStreamException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.stage).isEqualTo("copy_stream")
        verify(resolver).delete(destUri, null, null)
    }

    @Test
    fun copyAttachment_wrapsInputCloseFailure() {
        val resolver = mock(ContentResolver::class.java)
        val rootCause = IOException("Provider close failed")
        val input = object : ByteArrayInputStream("pdf-bytes".toByteArray()) {
            override fun close(): Unit = throw rootCause
        }
        val output = ByteArrayOutputStream()
        `when`(resolver.openInputStream(driveUri)).thenReturn(input)
        `when`(resolver.openOutputStream(destUri)).thenReturn(output)

        val exception = assertThrows(AttachmentCopyStreamException::class.java) {
            TransactionEditViewModel.copyAttachment(resolver, driveUri, destUri, "application/pdf")
        }

        assertThat(exception.cause).isSameInstanceAs(rootCause)
        assertThat(exception.stage).isEqualTo("copy_stream")
        verify(resolver).delete(destUri, null, null)
    }
}
