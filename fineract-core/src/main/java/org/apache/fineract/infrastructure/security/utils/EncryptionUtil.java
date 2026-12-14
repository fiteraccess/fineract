/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.security.utils;

import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Password-based symmetric encryption used for secrets stored at rest (e.g. tenant database passwords).
 * <p>
 * New values are written in a versioned format: {@value #V2_PREFIX} followed by
 * {@code Base64(salt[16] | nonce[12] | AES-256-GCM ciphertext+tag)}, with the key derived by PBKDF2-HMAC-SHA512
 * ({@value #V2_KDF_ITERATIONS} iterations). The prefix contains {@code $}, which can never appear in the legacy plain
 * Base64 output, so values written by earlier versions are recognised unambiguously and are still decrypted through
 * {@link LegacyEncryptionUtil}.
 */
public final class EncryptionUtil {

    static final String V2_PREFIX = "$v2$";

    private static final String V2_CIPHER = "AES/GCM/NoPadding";
    private static final String V2_KDF = "PBKDF2WithHmacSHA512";
    static final int V2_KDF_ITERATIONS = 210_000;
    private static final int V2_KEY_BITS = 256;
    private static final int V2_SALT_BYTES = 16;
    private static final int V2_NONCE_BYTES = 12;
    private static final int V2_TAG_BITS = 128;

    private static final SecureRandom RANDOM = new SecureRandom();

    private EncryptionUtil() {}

    /**
     * Encrypts {@code data} with AES-256-GCM using a key derived from {@code masterPassword}.
     *
     * @param cipherType
     *            kept for API compatibility; it only applies to decrypting values written by earlier versions (see
     *            {@link #decryptFromBase64(String, String, String)}). New values always use AES-256-GCM.
     */
    public static String encryptToBase64(@NotNull String cipherType, @NotNull String masterPassword, @NotNull String data) {
        try {
            byte[] salt = new byte[V2_SALT_BYTES];
            byte[] nonce = new byte[V2_NONCE_BYTES];
            RANDOM.nextBytes(salt);
            RANDOM.nextBytes(nonce);

            Cipher cipher = Cipher.getInstance(V2_CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, deriveV2Key(masterPassword, salt), new GCMParameterSpec(V2_TAG_BITS, nonce));
            cipher.updateAAD(V2_PREFIX.getBytes(StandardCharsets.US_ASCII));
            byte[] encrypted = cipher.doFinal(data.getBytes(StandardCharsets.UTF_8));

            byte[] payload = new byte[V2_SALT_BYTES + V2_NONCE_BYTES + encrypted.length];
            System.arraycopy(salt, 0, payload, 0, V2_SALT_BYTES);
            System.arraycopy(nonce, 0, payload, V2_SALT_BYTES, V2_NONCE_BYTES);
            System.arraycopy(encrypted, 0, payload, V2_SALT_BYTES + V2_NONCE_BYTES, encrypted.length);
            return V2_PREFIX + Base64.getEncoder().encodeToString(payload);
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to encrypt data. Please check if the master password and algorithm is correct.", e);
        }
    }

    /**
     * Decrypts a value produced by {@link #encryptToBase64(String, String, String)}. Values without the
     * {@value #V2_PREFIX} prefix were written by earlier versions and are decrypted with the configured legacy
     * {@code cipherType} (by default {@code AES/CBC/PKCS5Padding}).
     */
    public static String decryptFromBase64(@NotNull String cipherType, @NotNull String masterPassword, @NotNull String encryptedData) {
        try {
            if (!encryptedData.startsWith(V2_PREFIX)) {
                return LegacyEncryptionUtil.decryptFromBase64(cipherType, masterPassword, encryptedData);
            }
            byte[] payload = Base64.getDecoder().decode(encryptedData.substring(V2_PREFIX.length()));
            if (payload.length < V2_SALT_BYTES + V2_NONCE_BYTES + V2_TAG_BITS / 8) {
                throw new IllegalArgumentException("Encrypted value is too short");
            }
            byte[] salt = new byte[V2_SALT_BYTES];
            byte[] nonce = new byte[V2_NONCE_BYTES];
            System.arraycopy(payload, 0, salt, 0, V2_SALT_BYTES);
            System.arraycopy(payload, V2_SALT_BYTES, nonce, 0, V2_NONCE_BYTES);
            int offset = V2_SALT_BYTES + V2_NONCE_BYTES;

            Cipher cipher = Cipher.getInstance(V2_CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, deriveV2Key(masterPassword, salt), new GCMParameterSpec(V2_TAG_BITS, nonce));
            cipher.updateAAD(V2_PREFIX.getBytes(StandardCharsets.US_ASCII));
            return new String(cipher.doFinal(payload, offset, payload.length - offset), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to decrypt data. Please check if the master password and algorithm is correct.", e);
        }
    }

    /**
     * Tells whether {@code encryptedData} was written in the current format (as opposed to a legacy value that should
     * eventually be re-encrypted).
     */
    public static boolean isCurrentFormat(String encryptedData) {
        return encryptedData != null && encryptedData.startsWith(V2_PREFIX);
    }

    private static SecretKeySpec deriveV2Key(String masterPassword, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(masterPassword.toCharArray(), salt, V2_KDF_ITERATIONS, V2_KEY_BITS);
        try {
            byte[] key = SecretKeyFactory.getInstance(V2_KDF).generateSecret(spec).getEncoded();
            return new SecretKeySpec(key, "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
