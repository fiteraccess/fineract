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
package org.apache.fineract.infrastructure.core.service.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;
import java.util.UUID;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.security.utils.EncryptionUtil;
import org.junit.jupiter.api.Test;

class DatabasePasswordEncryptorReencryptionTest {

    private static final Properties LEGACY_FIXTURES = loadLegacyFixtures();

    @Test
    void reencryptsALegacyValueThatDecryptsToTheKnownPassword() {
        DatabasePasswordEncryptor encryptor = encryptor(LEGACY_FIXTURES.getProperty("master"));
        String legacy = LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding");
        String known = encryptor.decrypt(legacy);

        String reencrypted = encryptor.reencryptLegacy(legacy, known).orElseThrow();

        assertThat(EncryptionUtil.isCurrentFormat(reencrypted)).isTrue();
        assertThat(encryptor.decrypt(reencrypted)).isEqualTo(known);
    }

    @Test
    void leavesALegacyValueThatDoesNotDecryptToTheKnownPassword() {
        DatabasePasswordEncryptor encryptor = encryptor(LEGACY_FIXTURES.getProperty("master"));
        String legacy = LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding");

        assertThat(encryptor.reencryptLegacy(legacy, UUID.randomUUID().toString())).isEmpty();
    }

    @Test
    void reencryptsALegacyEmptyPasswordProvenByAnEmptyKnownPassword() {
        DatabasePasswordEncryptor encryptor = encryptor(LEGACY_FIXTURES.getProperty("master"));
        String legacyEmpty = LEGACY_FIXTURES.getProperty("empty.AES/CBC/PKCS5Padding");

        String reencrypted = encryptor.reencryptLegacy(legacyEmpty, "").orElseThrow();

        assertThat(EncryptionUtil.isCurrentFormat(reencrypted)).isTrue();
        assertThat(encryptor.decrypt(reencrypted)).isEmpty();
        assertThat(encryptor.reencryptLegacy(legacyEmpty, "not-empty")).isEmpty();
        assertThat(encryptor.reencryptLegacy(LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding"), "")).isEmpty();
    }

    @Test
    void refusesAutomaticConversionWithAnUnverifiedLegacyCipher() {
        String master = LEGACY_FIXTURES.getProperty("master");
        String legacy = LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding");
        String known = encryptor(master).decrypt(legacy);
        String hash = encryptor(master).getMasterPasswordHash();
        DatabasePasswordEncryptor configured = encryptor(master, "AES/CTR/NoPadding");

        assertThat(configured.isMasterPasswordHashValid(hash)).isTrue();
        assertThatThrownBy(() -> configured.reencryptLegacy(legacy, known)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leavesCurrentBlankAndUnknownValuesAlone() {
        DatabasePasswordEncryptor encryptor = encryptor(UUID.randomUUID().toString());
        String current = encryptor.encrypt("secret");

        assertThat(encryptor.reencryptLegacy(current, "secret")).isEmpty();
        assertThat(encryptor.reencryptLegacy("", "secret")).isEmpty();
        assertThat(encryptor.reencryptLegacy(null, "secret")).isEmpty();
        assertThat(encryptor.reencryptLegacy(LEGACY_FIXTURES.getProperty("postgres.AES/CBC/PKCS5Padding"), null)).isEmpty();
    }

    private static DatabasePasswordEncryptor encryptor(String masterPassword) {
        return encryptor(masterPassword, DatabasePasswordEncryptor.DEFAULT_ENCRYPTION);
    }

    private static DatabasePasswordEncryptor encryptor(String masterPassword, String cipher) {
        FineractProperties properties = new FineractProperties();
        FineractProperties.FineractTenantProperties tenant = new FineractProperties.FineractTenantProperties();
        tenant.setMasterPassword(masterPassword);
        tenant.setEncryption(cipher);
        properties.setTenant(tenant);
        FineractProperties.FineractDatabaseProperties database = new FineractProperties.FineractDatabaseProperties();
        database.setDefaultMasterPassword(masterPassword);
        properties.setDatabase(database);
        return new DatabasePasswordEncryptor(properties);
    }

    private static Properties loadLegacyFixtures() {
        Properties properties = new Properties();
        try (InputStream in = EncryptionUtil.class.getResourceAsStream("encryption-legacy-fixtures.properties")) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }
}
