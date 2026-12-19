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
package org.apache.fineract.portfolio.savings.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.apache.fineract.infrastructure.core.data.PaginationParameters;
import org.apache.fineract.infrastructure.core.data.PaginationParametersDataValidator;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.savings.DepositAccountType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
class DepositAccountReadPlatformServiceImplOrderByTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private PlatformSecurityContext context;
    @Spy
    private PaginationParametersDataValidator paginationParametersDataValidator = new PaginationParametersDataValidator();

    @InjectMocks
    private DepositAccountReadPlatformServiceImpl service;

    @Test
    void appendsTheSameOrderAndLimitClauseAsPaginationParameters() {
        final PaginationParameters parameters = PaginationParameters.builder().orderBy("officeName").sortOrder("asc").limit(10).offset(20)
                .build();

        service.retrieveAll(DepositAccountType.FIXED_DEPOSIT, parameters);

        final ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        final String expected = parameters.paginationSql().replace(" asc", " ASC");
        assertTrue(sql.getValue().endsWith(expected), sql.getValue());
        assertTrue(sql.getValue().endsWith("  order by officeName ASC  limit 10 offset 20"), sql.getValue());
    }

    @Test
    void rejectsUnsupportedColumnBeforeQuerying() {
        final PaginationParameters parameters = PaginationParameters.builder().orderBy("sa.id; delete").build();

        assertThrows(PlatformApiDataValidationException.class, () -> service.retrieveAll(DepositAccountType.FIXED_DEPOSIT, parameters));
        verify(paginationParametersDataValidator).validateParameterValues(eq(parameters), anySet(), anyString());
        verify(jdbcTemplate, never()).query(anyString(), any(RowMapper.class), any(Object[].class));
    }
}
