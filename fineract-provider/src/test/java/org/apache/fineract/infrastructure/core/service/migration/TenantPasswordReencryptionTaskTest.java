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

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.service.database.DatabasePasswordEncryptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

class TenantPasswordReencryptionTaskTest {

    private static final String LEGACY = "bGVnYWN5LXZhbHVl";
    private static final String KNOWN = "tenant-db-secret";
    private static final String KNOWN_READ_ONLY = "read-only-secret";
    private static final String CURRENT = "$v2$Y3VycmVudA==";
    private static final String HASH = "$2a$10$hash";

    private final DatabasePasswordEncryptor encryptor = mock(DatabasePasswordEncryptor.class);
    private final Database database = mock(Database.class);
    private final ResultSet rows = mock(ResultSet.class);
    private final PreparedStatement schemaUpdate = mock(PreparedStatement.class);
    private final PreparedStatement readOnlyUpdate = mock(PreparedStatement.class);
    private final TenantPasswordReencryptionTask task = new TenantPasswordReencryptionTask();

    @BeforeEach
    void setUp() throws Exception {
        FineractProperties properties = new FineractProperties();
        FineractProperties.FineractTenantProperties tenant = new FineractProperties.FineractTenantProperties();
        tenant.setPassword(KNOWN);
        tenant.setReadOnlyPassword(KNOWN_READ_ONLY);
        properties.setTenant(tenant);
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(DatabasePasswordEncryptor.class)).thenReturn(encryptor);
        when(context.getBean(FineractProperties.class)).thenReturn(properties);
        task.setApplicationContext(context);

        JdbcConnection liquibaseConnection = mock(JdbcConnection.class);
        Connection connection = mock(Connection.class);
        PreparedStatement select = mock(PreparedStatement.class);
        when(database.getConnection()).thenReturn(liquibaseConnection);
        when(liquibaseConnection.prepareStatement(startsWith("SELECT"))).thenReturn(select);
        when(liquibaseConnection.getUnderlyingConnection()).thenReturn(connection);
        when(select.executeQuery()).thenReturn(rows);
        when(connection.prepareStatement(startsWith("UPDATE tenant_server_connections SET schema_password"))).thenReturn(schemaUpdate);
        when(connection.prepareStatement(startsWith("UPDATE tenant_server_connections SET readonly_schema_password")))
                .thenReturn(readOnlyUpdate);
        when(schemaUpdate.executeUpdate()).thenReturn(1);
        when(readOnlyUpdate.executeUpdate()).thenReturn(1);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong("id")).thenReturn(7L);
        when(rows.getString("master_password_hash")).thenReturn(HASH);
        when(encryptor.isMasterPasswordHashValid(HASH)).thenReturn(true);
        when(encryptor.reencryptLegacy(LEGACY, KNOWN)).thenReturn(Optional.of(CURRENT));
    }

    @Test
    void reencryptsALegacyPasswordProvenAgainstTheConfiguredPassword() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);

        task.execute(database);

        verify(schemaUpdate).setString(1, CURRENT);
        verify(schemaUpdate).setLong(2, 7L);
        verify(schemaUpdate).setString(3, LEGACY);
        verify(schemaUpdate).setString(4, HASH);
        verify(readOnlyUpdate, never()).executeUpdate();
    }

    @Test
    void provesTheReadOnlyPasswordAgainstTheConfiguredReadOnlyPassword() throws Exception {
        when(rows.getString("readonly_schema_password")).thenReturn(LEGACY);
        when(encryptor.reencryptLegacy(LEGACY, KNOWN_READ_ONLY)).thenReturn(Optional.of(CURRENT));

        task.execute(database);

        verify(readOnlyUpdate).setString(1, CURRENT);
        verify(encryptor, never()).reencryptLegacy(LEGACY, KNOWN);
    }

    @Test
    void leavesAPasswordThatDoesNotDecryptToTheConfiguredOne() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(encryptor.reencryptLegacy(LEGACY, KNOWN)).thenReturn(Optional.empty());

        task.execute(database);

        verify(schemaUpdate, never()).executeUpdate();
    }

    @Test
    void leavesAPasswordWhenTheMasterPasswordDoesNotMatch() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(encryptor.isMasterPasswordHashValid(HASH)).thenReturn(false);

        task.execute(database);

        verify(encryptor, never()).reencryptLegacy(anyString(), anyString());
        verify(schemaUpdate, never()).executeUpdate();
    }

    @Test
    void treatsAMalformedMasterPasswordHashAsNotMatching() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(encryptor.isMasterPasswordHashValid(HASH)).thenThrow(new IllegalArgumentException("Invalid salt version"));

        task.execute(database);

        verify(schemaUpdate, never()).executeUpdate();
    }

    @Test
    void leavesAValueThatWouldNotFitTheColumn() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(encryptor.reencryptLegacy(LEGACY, KNOWN))
                .thenReturn(Optional.of("$v2$" + "A".repeat(TenantPasswordReencryptionTask.PASSWORD_COLUMN_LENGTH)));

        task.execute(database);

        verify(schemaUpdate, never()).executeUpdate();
    }

    @Test
    void leavesAPasswordThatCannotBeDecrypted() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(encryptor.reencryptLegacy(LEGACY, KNOWN)).thenThrow(new IllegalArgumentException("bad"));

        task.execute(database);

        verify(schemaUpdate, never()).executeUpdate();
    }

    @Test
    void reportsARowThatChangedDuringTheRun() throws Exception {
        when(rows.getString("schema_password")).thenReturn(LEGACY);
        when(schemaUpdate.executeUpdate()).thenReturn(0);

        task.execute(database);

        verify(schemaUpdate).executeUpdate();
    }

    @Test
    void leavesCurrentPasswordsAlone() throws Exception {
        when(rows.getString("schema_password")).thenReturn(CURRENT);
        when(rows.getString("readonly_schema_password")).thenReturn(CURRENT);

        task.execute(database);

        verify(encryptor, never()).isMasterPasswordHashValid(anyString());
        verify(schemaUpdate, never()).executeUpdate();
        verify(readOnlyUpdate, never()).executeUpdate();
    }
}
