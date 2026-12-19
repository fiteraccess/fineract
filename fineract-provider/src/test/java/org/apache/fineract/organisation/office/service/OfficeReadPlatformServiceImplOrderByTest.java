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
package org.apache.fineract.organisation.office.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.apache.fineract.infrastructure.core.service.SearchParameters;
import org.apache.fineract.infrastructure.security.exception.InputValidationException;
import org.apache.fineract.infrastructure.security.service.InputValidator;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
class OfficeReadPlatformServiceImplOrderByTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private PlatformSecurityContext context;
    @Mock
    private InputValidator inputValidator;
    @Mock
    private AppUser user;
    @Mock
    private Office office;

    @InjectMocks
    private OfficeReadPlatformServiceImpl service;

    @BeforeEach
    void setUp() {
        when(context.authenticatedUser()).thenReturn(user);
        when(user.getOffice()).thenReturn(office);
        when(office.getHierarchy()).thenReturn(".");
    }

    @Test
    void sortsByTheRequestedColumnAndDirection() {
        service.retrieveAllOffices(true, SearchParameters.builder().orderBy("nameDecorated").sortOrder("desc").build());

        final ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        assertTrue(sql.getValue().endsWith("order by nameDecorated DESC"), sql.getValue());
        verify(inputValidator).validate("office-order-by", "nameDecorated");
    }

    @Test
    void rejectsColumnOutsideTheFixedListEvenIfTheValidatorAcceptsIt() {
        final SearchParameters parameters = SearchParameters.builder().orderBy("name; drop table m_office").build();

        assertThrows(InputValidationException.class, () -> service.retrieveAllOffices(true, parameters));
        verify(jdbcTemplate, never()).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void rejectsUnknownSortDirection() {
        final SearchParameters parameters = SearchParameters.builder().orderBy("id").sortOrder("sideways").build();

        assertThrows(InputValidationException.class, () -> service.retrieveAllOffices(true, parameters));
    }
}
