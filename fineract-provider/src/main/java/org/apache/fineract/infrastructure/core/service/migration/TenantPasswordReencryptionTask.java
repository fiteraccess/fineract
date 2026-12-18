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
package org.apache.fineract.infrastructure.core.service.migration;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.DatabaseException;
import liquibase.exception.SetupException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.logging.SafeLogger;
import org.apache.fineract.infrastructure.core.service.database.DatabasePasswordEncryptor;
import org.apache.fineract.infrastructure.security.utils.EncryptionUtil;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Re-encrypts tenant database passwords still stored in the legacy format (PBKDF2-HMAC-SHA1 key, AES-CBC) into the
 * current one (PBKDF2-HMAC-SHA512 key, AES-256-GCM), so that the legacy key derivation is no longer needed to read them
 * (CWE-916).
 * <p>
 * The legacy format has no integrity check: a wrong master password or cipher can decrypt a value to a different, wrong
 * password without any error. A value is therefore converted only when it decrypts to exactly the password configured
 * for that connection ({@code fineract.tenant.password} for {@code schema_password},
 * {@code fineract.tenant.read-only-password} for {@code readonly_schema_password}) and the row's
 * {@code master_password_hash} matches the configured master password. No additional connections to tenant databases
 * are opened. Anything that cannot be proven this way - another tenant's password, a value too long for the column, a
 * concurrent change - is left unchanged and logged; re-encrypt it by hand with {@code DatabasePasswordEncryptor}'s
 * command-line entry point.
 * <p>
 * It runs with every tenant-store Liquibase update and only touches legacy values, so it is safe to repeat.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TenantPasswordReencryptionTask implements CustomTaskChange, ApplicationContextAware {

    private static final SafeLogger log = SafeLogger.getLogger(TenantPasswordReencryptionTask.class);

    /** Length of the schema_password and readonly_schema_password columns. */
    static final int PASSWORD_COLUMN_LENGTH = 255;

    private static final String SELECT_ROWS = """
            SELECT id, master_password_hash, schema_password, readonly_schema_password
            FROM tenant_server_connections
            """;

    private static final String UPDATE_SCHEMA_PASSWORD = "UPDATE tenant_server_connections SET schema_password = ?"
            + " WHERE id = ? AND schema_password = ? AND master_password_hash = ?";
    private static final String UPDATE_READONLY_PASSWORD = "UPDATE tenant_server_connections SET readonly_schema_password = ?"
            + " WHERE id = ? AND readonly_schema_password = ? AND master_password_hash = ?";

    private static DatabasePasswordEncryptor databasePasswordEncryptor;
    private static FineractProperties fineractProperties;

    private int converted;
    private int skipped;

    private record Credential(String column, String update, String stored, String knownPlaintext) {
    }

    @Override
    public void execute(Database database) throws CustomChangeException {
        if (databasePasswordEncryptor == null) {
            throw new CustomChangeException("DatabasePasswordEncryptor is not initialized");
        }
        if (!(database.getConnection() instanceof JdbcConnection connection)) {
            throw new CustomChangeException("Expected a Liquibase JdbcConnection");
        }
        converted = 0;
        skipped = 0;
        try (PreparedStatement select = connection.prepareStatement(SELECT_ROWS); ResultSet rows = select.executeQuery()) {
            while (rows.next()) {
                reencryptRow(connection.getUnderlyingConnection(), rows);
            }
        } catch (SQLException | DatabaseException e) {
            throw new CustomChangeException("Failed to re-encrypt tenant database passwords", e);
        }
        if (converted > 0 || skipped > 0) {
            log.info("Legacy tenant database passwords: {} re-encrypted, {} left unchanged", converted, skipped);
        }
    }

    private void reencryptRow(Connection connection, ResultSet row) throws SQLException {
        final long id = row.getLong("id");
        final String masterPasswordHash = row.getString("master_password_hash");
        final FineractProperties.FineractTenantProperties tenant = fineractProperties.getTenant();
        final List<Credential> credentials = List.of(
                new Credential("schema_password", UPDATE_SCHEMA_PASSWORD, row.getString("schema_password"),
                        tenant == null ? null : tenant.getPassword()),
                new Credential("readonly_schema_password", UPDATE_READONLY_PASSWORD, row.getString("readonly_schema_password"),
                        tenant == null ? null : tenant.getReadOnlyPassword()));
        for (Credential credential : credentials) {
            final String stored = credential.stored();
            if (stored == null || stored.isBlank() || EncryptionUtil.isCurrentFormat(stored)) {
                continue;
            }
            final String reason = convert(connection, id, masterPasswordHash, credential);
            if (reason == null) {
                converted++;
            } else {
                log.warn("Tenant connection {}: legacy {} left unchanged: {}", id, credential.column(), reason);
                skipped++;
            }
        }
    }

    /** Converts one legacy value; returns why it was left unchanged, or {@code null} once it is converted. */
    private static String convert(Connection connection, long id, String masterPasswordHash, Credential credential) throws SQLException {
        if (!masterPasswordMatches(masterPasswordHash)) {
            return "the configured master password does not match the row's master_password_hash";
        }
        final Optional<String> current;
        try {
            current = databasePasswordEncryptor.reencryptLegacy(credential.stored(), credential.knownPlaintext());
        } catch (IllegalArgumentException e) {
            return "it cannot be decrypted with the configured master password and cipher";
        }
        if (current.isEmpty()) {
            return "it does not decrypt to the password configured for this connection; re-encrypt it by hand";
        }
        if (current.get().length() > PASSWORD_COLUMN_LENGTH) {
            return "the re-encrypted value would exceed the column length";
        }
        try (PreparedStatement update = connection.prepareStatement(credential.update())) {
            update.setString(1, current.get());
            update.setLong(2, id);
            update.setString(3, credential.stored());
            update.setString(4, masterPasswordHash);
            return update.executeUpdate() == 1 ? null : "the row changed during the migration";
        }
    }

    private static boolean masterPasswordMatches(String masterPasswordHash) {
        if (masterPasswordHash == null || masterPasswordHash.isBlank()) {
            return false;
        }
        try {
            return databasePasswordEncryptor.isMasterPasswordHashValid(masterPasswordHash);
        } catch (IllegalArgumentException e) {
            // not a BCrypt hash
            return false;
        }
    }

    @Override
    public String getConfirmationMessage() {
        return "Legacy tenant database passwords re-encrypted where they could be proven";
    }

    @Override
    public void setUp() throws SetupException {
        // Not required
    }

    @Override
    public void setFileOpener(ResourceAccessor resourceAccessor) {
        // Not required
    }

    @Override
    public ValidationErrors validate(Database database) {
        ValidationErrors validationErrors = new ValidationErrors();
        if (databasePasswordEncryptor == null) {
            validationErrors.addError("DatabasePasswordEncryptor is not initialized");
        }
        return validationErrors;
    }

    @Override
    @SuppressFBWarnings("ST_WRITE_TO_STATIC_FROM_INSTANCE_METHOD")
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        TenantPasswordReencryptionTask.databasePasswordEncryptor = applicationContext.getBean(DatabasePasswordEncryptor.class);
        TenantPasswordReencryptionTask.fineractProperties = applicationContext.getBean(FineractProperties.class);
    }
}
