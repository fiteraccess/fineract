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

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Read-only support for values encrypted by Fineract versions before the versioned format of {@link EncryptionUtil}:
 * {@code Base64(iv[16] | salt[16] | ciphertext)}, key derived by PBKDF2-HMAC-SHA1 with 65536 iterations, cipher taken
 * from {@code fineract.tenant.encryption} (default {@code AES/CBC/PKCS5Padding}).
 * <p>
 * This class deliberately offers <b>decryption only</b>: it exists so secrets already stored (e.g. in
 * {@code tenant_server_connections}) keep working. Nothing new is ever encrypted with these parameters.
 */
final class LegacyEncryptionUtil {

    private static final int LEGACY_IV_BYTES = 16;
    private static final int LEGACY_SALT_BYTES = 16;
    private static final int LEGACY_KDF_ITERATIONS = 65536;
    private static final int LEGACY_KEY_BITS = 256;
    private static final String LEGACY_KDF = "PBKDF2WithHmacSHA1";

    private LegacyEncryptionUtil() {}

    static String decryptFromBase64(String cipherType, String masterPassword, String encryptedData) throws GeneralSecurityException {
        byte[] rawData = Base64.getDecoder().decode(encryptedData);
        int headerLength = LEGACY_IV_BYTES + LEGACY_SALT_BYTES;
        if (rawData.length <= headerLength) {
            throw new IllegalArgumentException("Encrypted value is too short");
        }
        byte[] ivBytes = new byte[LEGACY_IV_BYTES];
        byte[] salt = new byte[LEGACY_SALT_BYTES];
        System.arraycopy(rawData, 0, ivBytes, 0, LEGACY_IV_BYTES);
        System.arraycopy(rawData, LEGACY_IV_BYTES, salt, 0, LEGACY_SALT_BYTES);

        Cipher cipher = Cipher.getInstance(cipherType);
        cipher.init(Cipher.DECRYPT_MODE, deriveLegacyKey(masterPassword, salt), new IvParameterSpec(ivBytes));
        return new String(cipher.doFinal(rawData, headerLength, rawData.length - headerLength), StandardCharsets.UTF_8);
    }

    private static SecretKeySpec deriveLegacyKey(String masterPassword, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(masterPassword.toCharArray(), salt, LEGACY_KDF_ITERATIONS, LEGACY_KEY_BITS);
        try {
            byte[] key = SecretKeyFactory.getInstance(LEGACY_KDF).generateSecret(spec).getEncoded();
            return new SecretKeySpec(key, "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
