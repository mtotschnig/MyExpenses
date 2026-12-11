/*
 * Copyright (C) 2017-2018 Jakob Nixdorf
 * Copyright (C) 2015 Bruno Bierbaumer
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.totschnig.myexpenses.util.crypt;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Arrays;
import java.util.Collections;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

//Credits: https://github.com/andOTP/andOTP
public class EncryptionHelper {
  public final static int ENCRYPTION_IV_LENGTH = 12;
  public final static int GCM_TAG_LENGTH = 128;
  public final static int SALT_LENGTH = 16;
  public final static int PBKDF2_ITERATIONS = 600000;
  public final static String ALGORITHM_SYMMETRIC = "AES/GCM/NoPadding";
  public final static String MAGIC_NUMBER_V1 = "ME_ENC_01";
  public final static String MAGIC_NUMBER_V2 = "ME_ENC_02";
  @Deprecated
  @SuppressWarnings("unused")
  public final static String MAGIC_NUMBER = MAGIC_NUMBER_V2;

  public static byte[] generateRandom(int length) {
    final byte[] raw = new byte[length];
    //noinspection TrulyRandom
    new SecureRandom().nextBytes(raw);
    return raw;
  }

  @Deprecated
  public static SecretKey generateSymmetricKeyFromPassword(String password)
      throws NoSuchAlgorithmException {
    return generateSymmetricKeyFromPasswordV1(password);
  }

  public static SecretKey generateSymmetricKeyFromPasswordV1(String password)
      throws NoSuchAlgorithmException {
    MessageDigest sha = MessageDigest.getInstance("SHA-256");

    return new SecretKeySpec(sha.digest(password.getBytes(StandardCharsets.UTF_8)), "AES");
  }

  public static SecretKey generateSymmetricKeyFromPasswordV2(@NonNull String password, @NonNull byte[] salt)
      throws GeneralSecurityException {
    PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256);
    byte[] keyBytes = null;
    try {
      SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
      keyBytes = factory.generateSecret(spec).getEncoded();
      return new SecretKeySpec(keyBytes, "AES");
    } finally {
      spec.clearPassword();
      if (keyBytes != null) {
        Arrays.fill(keyBytes, (byte) 0);
      }
    }
  }

  private static void validateSalt(byte[] salt) {
    if (salt == null || salt.length != SALT_LENGTH) {
      throw new IllegalArgumentException("Salt must be " + SALT_LENGTH + " bytes");
    }
  }

  /**
   * @return the salt embedded in a V2 ciphertext, or null if the input is not in V2 format
   */
  public static @Nullable byte[] extractSaltV2(@NonNull byte[] cipherText) {
    final byte[] magic = MAGIC_NUMBER_V2.getBytes(StandardCharsets.UTF_8);
    if (cipherText.length < magic.length + SALT_LENGTH) return null;
    if (!Arrays.equals(Arrays.copyOfRange(cipherText, 0, magic.length), magic)) return null;
    return Arrays.copyOfRange(cipherText, magic.length, magic.length + SALT_LENGTH);
  }

  public static byte[] encrypt(byte[] plaintext, String password) throws GeneralSecurityException {
    final byte[] salt = generateRandom(SALT_LENGTH);
    SecretKey key = generateSymmetricKeyFromPasswordV2(password, salt);
    return encrypt(plaintext, key, salt);
  }

  public static byte[] encrypt(byte[] plaintext, SecretKey secretKey, byte[] salt) throws GeneralSecurityException {
    validateSalt(salt);
    final byte[] magicNumber = MAGIC_NUMBER_V2.getBytes(StandardCharsets.UTF_8);
    final byte[] iv = generateRandom(ENCRYPTION_IV_LENGTH);
    final byte[] cipherText = encrypt(secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv), plaintext);
    final byte[] combined = new byte[magicNumber.length + salt.length + iv.length + cipherText.length];

    System.arraycopy(magicNumber, 0, combined, 0, magicNumber.length);
    System.arraycopy(salt, 0, combined, magicNumber.length, salt.length);
    System.arraycopy(iv, 0, combined, magicNumber.length + salt.length, iv.length);
    System.arraycopy(cipherText, 0, combined, magicNumber.length + salt.length + iv.length, cipherText.length);

    return combined;
  }

  private static byte[] encrypt(SecretKey secretKey, AlgorithmParameterSpec params, byte[] plainText)
      throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
    cipher.init(Cipher.ENCRYPT_MODE, secretKey, params);

    return cipher.doFinal(plainText);
  }

  public static byte[] decrypt(SecretKey secretKey, AlgorithmParameterSpec params, byte[] cipherText) throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
    cipher.init(Cipher.DECRYPT_MODE, secretKey, params);

    return cipher.doFinal(cipherText);
  }

  public static byte[] decrypt(byte[] cipherText, String password) throws GeneralSecurityException {
    return decrypt(cipherText, password, null, null);
  }

  public static byte[] decrypt(byte[] cipherText, String password, @Nullable SecretKey cachedKey, @Nullable byte[] cachedSalt)
      throws GeneralSecurityException {
    final int magicLength = MAGIC_NUMBER_V2.length();
    if (cipherText.length < magicLength) {
      throw new GeneralSecurityException("Invalid Ciphertext");
    }
    byte[] magic = Arrays.copyOfRange(cipherText, 0, magicLength);
    String magicStr = new String(magic, StandardCharsets.UTF_8);

    if (MAGIC_NUMBER_V2.equals(magicStr)) {
      final int saltTo = magicLength + SALT_LENGTH;
      final int ivTo = saltTo + ENCRYPTION_IV_LENGTH;
      if (cipherText.length < ivTo) {
        throw new GeneralSecurityException("Invalid Ciphertext Length");
      }
      byte[] salt = Arrays.copyOfRange(cipherText, magicLength, saltTo);
      byte[] iv = Arrays.copyOfRange(cipherText, saltTo, ivTo);
      byte[] encrypted = Arrays.copyOfRange(cipherText, ivTo, cipherText.length);

      SecretKey key;
      if (cachedKey != null && cachedSalt != null && Arrays.equals(salt, cachedSalt)) {
        key = cachedKey;
      } else {
        key = generateSymmetricKeyFromPasswordV2(password, salt);
      }
      return decrypt(key, new GCMParameterSpec(GCM_TAG_LENGTH, iv), encrypted);
    } else if (MAGIC_NUMBER_V1.equals(magicStr)) {
      final int to = magicLength + ENCRYPTION_IV_LENGTH;
      if (cipherText.length < to) {
        throw new GeneralSecurityException("Invalid Ciphertext Length");
      }
      byte[] iv = Arrays.copyOfRange(cipherText, magicLength, to);
      byte[] encrypted = Arrays.copyOfRange(cipherText, to, cipherText.length);
      return decrypt(generateSymmetricKeyFromPasswordV1(password), new GCMParameterSpec(GCM_TAG_LENGTH, iv), encrypted);
    } else {
      throw new GeneralSecurityException("Invalid Magic Number");
    }
  }

  public static OutputStream encrypt(@NonNull OutputStream outputStream, String password)
      throws IOException, GeneralSecurityException {
    final byte[] salt = generateRandom(SALT_LENGTH);
    SecretKey key = generateSymmetricKeyFromPasswordV2(password, salt);
    return encrypt(outputStream, key, salt);
  }

  public static OutputStream encrypt(@NonNull OutputStream outputStream, SecretKey secretKey, byte[] salt)
      throws IOException, GeneralSecurityException {
    validateSalt(salt);
    outputStream.write(MAGIC_NUMBER_V2.getBytes(StandardCharsets.UTF_8));
    outputStream.write(salt);
    final Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
    final byte[] iv = generateRandom(ENCRYPTION_IV_LENGTH);
    cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
    outputStream.write(iv);
    return new CipherOutputStream(outputStream, cipher);
  }

  public static InputStream decrypt(InputStream inputStream, String password)
      throws IOException, GeneralSecurityException {
    return decrypt(inputStream, password, null, null);
  }

  public static InputStream decrypt(InputStream inputStream, String password, @Nullable SecretKey cachedKey, @Nullable byte[] cachedSalt)
      throws IOException, GeneralSecurityException {
    final int magicLength = MAGIC_NUMBER_V2.length();
    byte[] magic = new byte[magicLength];
    int read = read(inputStream, magic);
    if (read == 0) return inputStream;
    if (read < magicLength) {
      throw new GeneralSecurityException("Invalid Magic Number");
    }
    String magicStr = new String(magic, StandardCharsets.UTF_8);

    if (MAGIC_NUMBER_V2.equals(magicStr)) {
      byte[] salt = new byte[SALT_LENGTH];
      if (read(inputStream, salt) < SALT_LENGTH) {
        throw new GeneralSecurityException("Truncated salt");
      }
      byte[] iv = new byte[ENCRYPTION_IV_LENGTH];
      if (read(inputStream, iv) < ENCRYPTION_IV_LENGTH) {
        throw new GeneralSecurityException("Truncated IV");
      }
      SecretKey key;
      if (cachedKey != null && cachedSalt != null && Arrays.equals(salt, cachedSalt)) {
        key = cachedKey;
      } else {
        key = generateSymmetricKeyFromPasswordV2(password, salt);
      }
      final Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
      return new CipherInputStream(inputStream, cipher);
    } else if (MAGIC_NUMBER_V1.equals(magicStr)) {
      byte[] iv = new byte[ENCRYPTION_IV_LENGTH];
      if (read(inputStream, iv) < ENCRYPTION_IV_LENGTH) {
        throw new GeneralSecurityException("Truncated IV");
      }
      SecretKey key = generateSymmetricKeyFromPasswordV1(password);
      final Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
      return new CipherInputStream(inputStream, cipher);
    } else {
      throw new GeneralSecurityException("Invalid Magic Number");
    }
  }

  public static int read(InputStream in, byte[] b)
      throws IOException {
    int total = 0;
    while (total < b.length) {
      int result = in.read(b, total, b.length - total);
      if (result == -1) {
        break;
      }
      total += result;
    }
    return total;
  }

  public static @Nullable PushbackInputStream wrap(@Nullable InputStream is) {
    return is == null ? null : new PushbackInputStream(is, MAGIC_NUMBER_V2.length());
  }

  public static boolean isEncrypted(@NonNull InputStream pb) throws IOException {
    final int magicLength = MAGIC_NUMBER_V2.length();
    byte[] magic = new byte[magicLength];
    int bytesRead = read(pb, magic);
    if (pb instanceof PushbackInputStream && bytesRead > 0) {
      ((PushbackInputStream) pb).unread(magic, 0, bytesRead);
    }
    if (bytesRead < magicLength) {
      return false;
    }
    String magicStr = new String(magic, StandardCharsets.UTF_8);
    return MAGIC_NUMBER_V2.equals(magicStr) || MAGIC_NUMBER_V1.equals(magicStr);
  }

  public static InputStream encrypt(InputStream inputStream, String password)
      throws GeneralSecurityException {
    final byte[] salt = generateRandom(SALT_LENGTH);
    SecretKey key = generateSymmetricKeyFromPasswordV2(password, salt);
    return encrypt(inputStream, key, salt);
  }

  public static InputStream encrypt(InputStream inputStream, SecretKey secretKey, byte[] salt)
      throws GeneralSecurityException {
    validateSalt(salt);
    InputStream magicNumber = new ByteArrayInputStream(MAGIC_NUMBER_V2.getBytes(StandardCharsets.UTF_8));
    InputStream saltStream = new ByteArrayInputStream(salt);
    final Cipher cipher = Cipher.getInstance(ALGORITHM_SYMMETRIC);
    final byte[] iv = generateRandom(ENCRYPTION_IV_LENGTH);
    cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
    InputStream ivStream = new ByteArrayInputStream(iv);
    return new SequenceInputStream(Collections.enumeration(Arrays.asList(
        magicNumber, saltStream, ivStream, new CipherInputStream(inputStream, cipher) {
          @Override
          public void close() throws IOException {
            try {
              super.close();
            } catch (IllegalStateException ignored) {
              /* https://github.com/google/conscrypt/issues/548#issuecomment-426968330 */
            }
          }
        })));
  }
}
