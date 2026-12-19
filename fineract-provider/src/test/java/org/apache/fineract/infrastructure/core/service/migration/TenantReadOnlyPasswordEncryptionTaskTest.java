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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import org.apache.fineract.infrastructure.core.service.database.DatabasePasswordEncryptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

class TenantReadOnlyPasswordEncryptionTaskTest {

    private static final String EXISTING_HASH = "$2a$10$existing";

    private final DatabasePasswordEncryptor encryptor = mock(DatabasePasswordEncryptor.class);
    private final Database database = mock(Database.class);
    private final ResultSet rows = mock(ResultSet.class);
    private final PreparedStatement update = mock(PreparedStatement.class);
    private final TenantReadOnlyPasswordEncryptionTask task = new TenantReadOnlyPasswordEncryptionTask();

    @BeforeEach
    void setUp() throws Exception {
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBean(DatabasePasswordEncryptor.class)).thenReturn(encryptor);
        task.setApplicationContext(context);
        JdbcConnection connection = mock(JdbcConnection.class);
        PreparedStatement select = mock(PreparedStatement.class);
        when(database.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(startsWith("SELECT"))).thenReturn(select);
        when(connection.prepareStatement(startsWith("UPDATE"))).thenReturn(update);
        when(select.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getLong("id")).thenReturn(1L);
        when(rows.getString("readonly_schema_password")).thenReturn("plain-read-only");
        when(rows.getString("master_password_hash")).thenReturn(EXISTING_HASH);
        when(encryptor.getMasterPasswordHash()).thenReturn("$2a$10$new");
        when(encryptor.encrypt("plain-read-only")).thenReturn("$v2$encrypted");
    }

    @Test
    void refusesToReplaceAHashWrittenWithAnotherMasterPassword() throws Exception {
        when(encryptor.isMasterPasswordHashValid(EXISTING_HASH)).thenReturn(false);

        assertThatThrownBy(() -> task.execute(database)).isInstanceOf(CustomChangeException.class);
        verify(update, never()).executeUpdate();
    }

    @Test
    void encryptsTheReadOnlyPasswordWhenTheExistingHashMatches() throws Exception {
        when(encryptor.isMasterPasswordHashValid(EXISTING_HASH)).thenReturn(true);

        task.execute(database);

        verify(update).setString(1, "$v2$encrypted");
        verify(update).executeUpdate();
    }
}
