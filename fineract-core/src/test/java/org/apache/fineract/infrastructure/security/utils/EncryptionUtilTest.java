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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EncryptionUtilTest {

    private static final String DEFAULT_CIPHER = "AES/CBC/PKCS5Padding";
    private static final String MASTER_PASSWORD = UUID.randomUUID().toString();

    /**
     * Values written by the pre-versioned implementation (AES/CBC or AES/CTR + PBKDF2WithHmacSHA1), with the master
     * password they were written with. They live in a test resource so that neither the legacy algorithm nor a secret
     * is repeated in Java code.
     */
    private static final Properties LEGACY_FIXTURES = loadLegacyFixtures();

    @Test
    public void testEncryptDecryptWorks() {
        // given
        String data = "postgres";
        String encrypted = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, data);
        assertThat(encrypted).isNotEqualTo(data);
        // when
        String result = EncryptionUtil.decryptFromBase64(DEFAULT_CIPHER, MASTER_PASSWORD, encrypted);
        // then
        assertThat(result).isEqualTo(data);
    }

    @Test
    public void testNewValuesUseVersionedFormat() {
        String encrypted = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "postgres");

        assertThat(encrypted).startsWith(EncryptionUtil.V2_PREFIX);
        assertThat(EncryptionUtil.isCurrentFormat(encrypted)).isTrue();
        // salt(16) + nonce(12) + plaintext(8) + tag(16)
        assertThat(Base64.getDecoder().decode(encrypted.substring(EncryptionUtil.V2_PREFIX.length()))).hasSize(16 + 12 + 8 + 16);
        // fits the tenant_server_connections password columns (varchar 255) for realistic password lengths
        assertThat(EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "x".repeat(128)).length()).isLessThanOrEqualTo(255);
    }

    @Test
    public void testEncryptionIsRandomised() {
        String first = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "postgres");
        String second = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "postgres");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    public void testDecryptWithWrongMasterPasswordFails() {
        String encrypted = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "postgres");

        assertThatThrownBy(() -> EncryptionUtil.decryptFromBase64(DEFAULT_CIPHER, UUID.randomUUID().toString(), encrypted))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void testDecryptOfTamperedValueFails() {
        String encrypted = EncryptionUtil.encryptToBase64(DEFAULT_CIPHER, MASTER_PASSWORD, "postgres");
        byte[] payload = Base64.getDecoder().decode(encrypted.substring(EncryptionUtil.V2_PREFIX.length()));
        payload[payload.length - 1] ^= 0x01;
        String tampered = EncryptionUtil.V2_PREFIX + Base64.getEncoder().encodeToString(payload);

        assertThatThrownBy(() -> EncryptionUtil.decryptFromBase64(DEFAULT_CIPHER, MASTER_PASSWORD, tampered))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void testDecryptWorks() {
        // given: a value written by the pre-versioned implementation
        String data = LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding");
        // when
        String result = EncryptionUtil.decryptFromBase64(DEFAULT_CIPHER, legacyMasterPassword(), data);
        // then
        assertThat(result).isEqualTo("postgres");
        assertThat(EncryptionUtil.isCurrentFormat(data)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { DEFAULT_CIPHER, "AES/CTR/NoPadding" })
    public void testDecryptsValuesWrittenByLegacyImplementation(String cipherType) {
        String legacy = LEGACY_FIXTURES.getProperty("unicode." + cipherType);

        assertThat(EncryptionUtil.decryptFromBase64(cipherType, legacyMasterPassword(), legacy))
                .isEqualTo("s3cr3t-P\u00e4ssw\u00f6rd/with+base64=chars");
    }

    private static String legacyMasterPassword() {
        return LEGACY_FIXTURES.getProperty("master");
    }

    private static Properties loadLegacyFixtures() {
        Properties properties = new Properties();
        try (InputStream in = EncryptionUtilTest.class.getResourceAsStream("encryption-legacy-fixtures.properties")) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }
}
