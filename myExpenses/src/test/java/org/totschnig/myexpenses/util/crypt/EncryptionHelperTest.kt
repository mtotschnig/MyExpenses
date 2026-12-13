package org.totschnig.myexpenses.util.crypt

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

class EncryptionHelperTest {

    private val testPassword = "MySecretPassword123!"
    private val testData = "Hello, Secure World of MyExpenses!".toByteArray(StandardCharsets.UTF_8)

    @Test
    fun encryptAndDecryptByteArray_v2_roundTrip() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val decrypted = EncryptionHelper.decrypt(encrypted, testPassword)

        assertArrayEquals(testData, decrypted)
    }

    @Test
    fun encryptByteArray_v2_usesRandomSaltAndIv() {
        val encrypted1 = EncryptionHelper.encrypt(testData, testPassword)
        val encrypted2 = EncryptionHelper.encrypt(testData, testPassword)

        assertNotEquals(encrypted1.toHex(), encrypted2.toHex())
    }

    @Test
    fun encryptAndDecryptWithCachedKey_v2_roundTrip() {
        val salt = EncryptionHelper.generateRandom(EncryptionHelper.SALT_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV2(testPassword, salt)

        val encrypted = EncryptionHelper.encrypt(testData, key, salt)
        val decryptedWithCache = EncryptionHelper.decrypt(encrypted, testPassword, key, salt)
        val decryptedWithoutCache = EncryptionHelper.decrypt(encrypted, testPassword, null, null)

        assertArrayEquals(testData, decryptedWithCache)
        assertArrayEquals(testData, decryptedWithoutCache)
    }

    @Test(expected = GeneralSecurityException::class)
    fun decryptByteArray_v2_withWrongPassword_throwsException() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        EncryptionHelper.decrypt(encrypted, "WrongPassword!")
    }

    @Test
    fun decryptByteArray_v1_legacyCompatibility() {
        val magicNumber = "ME_ENC_01".toByteArray(StandardCharsets.UTF_8)
        val iv = EncryptionHelper.generateRandom(EncryptionHelper.ENCRYPTION_IV_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV1(testPassword)

        val cipher = Cipher.getInstance(EncryptionHelper.ALGORITHM_SYMMETRIC)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            key,
            GCMParameterSpec(EncryptionHelper.GCM_TAG_LENGTH, iv)
        )
        val cipherText = cipher.doFinal(testData)

        val v1Combined = ByteArray(magicNumber.size + iv.size + cipherText.size)
        System.arraycopy(magicNumber, 0, v1Combined, 0, magicNumber.size)
        System.arraycopy(iv, 0, v1Combined, magicNumber.size, iv.size)
        System.arraycopy(cipherText, 0, v1Combined, magicNumber.size + iv.size, cipherText.size)

        val decrypted = EncryptionHelper.decrypt(v1Combined, testPassword)
        assertArrayEquals(testData, decrypted)
    }

    @Test
    fun encryptAndDecryptOutputStream_v2_roundTrip() {
        val baos = ByteArrayOutputStream()
        EncryptionHelper.encrypt(baos, testPassword).use { os ->
            os.write(testData)
        }

        val encryptedBytes = baos.toByteArray()
        val bais = ByteArrayInputStream(encryptedBytes)
        val decryptedBytes = EncryptionHelper.decrypt(bais, testPassword).use { isStream ->
            isStream.readBytes()
        }

        assertArrayEquals(testData, decryptedBytes)
    }

    @Test
    fun encryptAndDecryptOutputStream_withCachedKey_v2_roundTrip() {
        val salt = EncryptionHelper.generateRandom(EncryptionHelper.SALT_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV2(testPassword, salt)

        val baos = ByteArrayOutputStream()
        EncryptionHelper.encrypt(baos, key, salt).use { os ->
            os.write(testData)
        }

        val encryptedBytes = baos.toByteArray()
        val bais = ByteArrayInputStream(encryptedBytes)
        val decryptedBytes = EncryptionHelper.decrypt(
            bais,
            testPassword,
            key,
            salt
        ).use { isStream ->
            isStream.readBytes()
        }

        assertArrayEquals(testData, decryptedBytes)
    }

    @Test
    fun encryptAndDecryptInputStream_v2_roundTrip() {
        val bais = ByteArrayInputStream(testData)
        val encryptedStream = EncryptionHelper.encrypt(bais, testPassword)
        val encryptedBytes = encryptedStream.readBytes()

        val decryptedStream = EncryptionHelper.decrypt(
            ByteArrayInputStream(encryptedBytes),
            testPassword
        )
        val decryptedBytes = decryptedStream.readBytes()

        assertArrayEquals(testData, decryptedBytes)
    }

    @Test
    fun isEncrypted_recognizesV1andV2() {
        val v2Encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val wrappedV2 = EncryptionHelper.wrap(ByteArrayInputStream(v2Encrypted))!!
        assertTrue(EncryptionHelper.isEncrypted(wrappedV2))

        val v1Header = "ME_ENC_01Data...".toByteArray(StandardCharsets.UTF_8)
        val wrappedV1 = EncryptionHelper.wrap(ByteArrayInputStream(v1Header))!!
        assertTrue(EncryptionHelper.isEncrypted(wrappedV1))

        val unencrypted = "PlainUnencryptedData".toByteArray(StandardCharsets.UTF_8)
        val wrappedPlain = EncryptionHelper.wrap(ByteArrayInputStream(unencrypted))!!
        assertFalse(EncryptionHelper.isEncrypted(wrappedPlain))
    }

    @Test(expected = GeneralSecurityException::class)
    fun decrypt_invalidMagicNumber_throwsException() {
        val invalidMagicData = "INVALID_MAGIC_HEADER_DATA_STREAM"
            .toByteArray(StandardCharsets.UTF_8)
        EncryptionHelper.decrypt(invalidMagicData, testPassword)
    }

    @Test
    fun extractSaltV2_returnsEmbeddedSalt() {
        val salt = EncryptionHelper.generateRandom(EncryptionHelper.SALT_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV2(testPassword, salt)
        val encrypted = EncryptionHelper.encrypt(testData, key, salt)

        assertArrayEquals(salt, EncryptionHelper.extractSaltV2(encrypted))
    }

    @Test
    fun extractSaltV2_returnsNullForV1AndShortInput() {
        val v1 = "ME_ENC_01".toByteArray(StandardCharsets.UTF_8) + ByteArray(40)
        assertNull(EncryptionHelper.extractSaltV2(v1))
        assertNull(EncryptionHelper.extractSaltV2("ME_ENC_02".toByteArray(StandardCharsets.UTF_8)))
    }

    @Test(expected = GeneralSecurityException::class)
    fun decrypt_v2_truncatedHeader_throwsException() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val truncated = encrypted.copyOf(EncryptionHelper.MAGIC_NUMBER_V2.length + 5)
        EncryptionHelper.decrypt(truncated, testPassword)
    }

    @Test(expected = GeneralSecurityException::class)
    fun decrypt_v2_tamperedCiphertext_throwsException() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        encrypted[encrypted.size - 1] = (encrypted[encrypted.size - 1].toInt() xor 1).toByte()
        EncryptionHelper.decrypt(encrypted, testPassword)
    }

    @Test
    fun decryptInputStream_v1_legacyCompatibility() {
        val magicNumber = "ME_ENC_01".toByteArray(StandardCharsets.UTF_8)
        val iv = EncryptionHelper.generateRandom(EncryptionHelper.ENCRYPTION_IV_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV1(testPassword)

        val cipher = Cipher.getInstance(EncryptionHelper.ALGORITHM_SYMMETRIC)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            key,
            GCMParameterSpec(EncryptionHelper.GCM_TAG_LENGTH, iv)
        )
        val cipherText = cipher.doFinal(testData)

        val v1Combined = magicNumber + iv + cipherText
        val decrypted = EncryptionHelper.decrypt(
            ByteArrayInputStream(v1Combined),
            testPassword
        ).use {
            it.readBytes()
        }
        assertArrayEquals(testData, decrypted)
    }

    @Test
    fun decryptInputStream_v2_wrongPassword_throwsIOExceptionWithSecurityCause() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val exception = assertThrows(IOException::class.java) {
            EncryptionHelper.decrypt(ByteArrayInputStream(encrypted), "WrongPassword!").use {
                it.readBytes()
            }
        }
        assertTrue(exception.cause is GeneralSecurityException)
    }

    @Test
    fun decryptInputStream_v2_tamperedCiphertext_throwsIOExceptionWithSecurityCause() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        encrypted[encrypted.size - 1] = (encrypted[encrypted.size - 1].toInt() xor 1).toByte()
        val exception = assertThrows(IOException::class.java) {
            EncryptionHelper.decrypt(ByteArrayInputStream(encrypted), testPassword).use {
                it.readBytes()
            }
        }
        assertTrue(exception.cause is GeneralSecurityException)
    }

    @Test
    fun decrypt_withMismatchedCachedSalt_fallsBackToPasswordDerivation() {
        val encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val otherSalt = EncryptionHelper.generateRandom(EncryptionHelper.SALT_LENGTH)
        val otherKey = EncryptionHelper.generateSymmetricKeyFromPasswordV2(testPassword, otherSalt)

        assertArrayEquals(
            testData,
            EncryptionHelper.decrypt(encrypted, testPassword, otherKey, otherSalt)
        )
        val streamDecrypted = EncryptionHelper.decrypt(
            ByteArrayInputStream(encrypted),
            testPassword,
            otherKey,
            otherSalt
        ).use { it.readBytes() }
        assertArrayEquals(testData, streamDecrypted)
    }

    @Test
    fun encrypt_withInvalidSaltLength_throwsIllegalArgumentException() {
        val validSalt = EncryptionHelper.generateRandom(EncryptionHelper.SALT_LENGTH)
        val key = EncryptionHelper.generateSymmetricKeyFromPasswordV2(testPassword, validSalt)
        val shortSalt = ByteArray(EncryptionHelper.SALT_LENGTH - 1)

        assertThrows(IllegalArgumentException::class.java) {
            EncryptionHelper.encrypt(testData, key, shortSalt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EncryptionHelper.encrypt(ByteArrayOutputStream(), key, shortSalt)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EncryptionHelper.encrypt(ByteArrayInputStream(testData), key, shortSalt)
        }
    }

    @Test
    fun isEncrypted_handlesChunkedShortAndEmptyStreams() {
        val v2Encrypted = EncryptionHelper.encrypt(testData, testPassword)
        val chunkedV2 = EncryptionHelper.wrap(
            ChunkedInputStream(ByteArrayInputStream(v2Encrypted), 2)
        )!!
        assertTrue(EncryptionHelper.isEncrypted(chunkedV2))
        assertArrayEquals(v2Encrypted, chunkedV2.readBytes())

        val shortData = "abc".toByteArray(StandardCharsets.UTF_8)
        val wrappedShort = EncryptionHelper.wrap(ByteArrayInputStream(shortData))!!
        assertFalse(EncryptionHelper.isEncrypted(wrappedShort))
        assertArrayEquals(shortData, wrappedShort.readBytes())

        val wrappedEmpty = EncryptionHelper.wrap(ByteArrayInputStream(ByteArray(0)))!!
        assertFalse(EncryptionHelper.isEncrypted(wrappedEmpty))
        assertArrayEquals(ByteArray(0), wrappedEmpty.readBytes())
    }

    private class ChunkedInputStream(
        input: ByteArrayInputStream,
        private val maxChunk: Int
    ) : FilterInputStream(input) {
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, minOf(len, maxChunk))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
