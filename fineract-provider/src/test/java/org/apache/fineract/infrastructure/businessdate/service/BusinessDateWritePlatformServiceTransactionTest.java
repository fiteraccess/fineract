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
package org.apache.fineract.infrastructure.businessdate.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.apache.fineract.infrastructure.businessdate.data.service.BusinessDateDTO;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDate;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateRepository;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.persistence.RecordingTransactionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * Access fork: the EOD rollover calls {@code updateBusinessDate} outside any transaction and, on resume, skips it once
 * BUSINESS_DATE has moved. BUSINESS_DATE and the COB_DATE adjusted with it must therefore commit together, or a failure
 * between the two saves would leave COB_DATE stale for good.
 */
class BusinessDateWritePlatformServiceTransactionTest {

    private static final LocalDate CLOSING = LocalDate.of(2026, 11, 30);
    private static final LocalDate NEXT = LocalDate.of(2026, 12, 1);

    private final RecordingTransactionManager transactionManager = new RecordingTransactionManager();
    private final BusinessDateRepository repository = mock(BusinessDateRepository.class);
    private final ConfigurationDomainService configurationDomainService = mock(ConfigurationDomainService.class);
    private final BusinessDate businessDate = BusinessDate.instance(BusinessDateType.BUSINESS_DATE, CLOSING);
    private final BusinessDate cobDate = BusinessDate.instance(BusinessDateType.COB_DATE, CLOSING.minusDays(1));
    private final List<Boolean> savesSawTransaction = new ArrayList<>();

    private BusinessDateWritePlatformService service;

    @BeforeEach
    void setUp() {
        service = transactionManager.transactional(new BusinessDateWritePlatformServiceImpl(repository, configurationDomainService),
                BusinessDateWritePlatformService.class);

        when(configurationDomainService.isBusinessDateEnabled()).thenReturn(true);
        when(configurationDomainService.isCOBDateAdjustmentEnabled()).thenReturn(true);
        when(repository.findByType(eq(BusinessDateType.BUSINESS_DATE))).thenReturn(Optional.of(businessDate));
        when(repository.findByType(eq(BusinessDateType.COB_DATE))).thenReturn(Optional.of(cobDate));
        when(repository.save(eq(businessDate))).thenAnswer(invocation -> recordSave(businessDate));
    }

    @Test
    void savesBothDatesInOneCommittedTransaction() {
        when(repository.save(eq(cobDate))).thenAnswer(invocation -> recordSave(cobDate));

        service.updateBusinessDate(rollTo(NEXT));

        assertEquals(List.of(true, true), savesSawTransaction);
        assertEquals(1, transactionManager.begun());
        assertTrue(transactionManager.committed());
    }

    @Test
    void rollsBackTheBusinessDateWhenTheCobDateSaveFails() {
        when(repository.save(eq(cobDate))).thenThrow(new DataAccessResourceFailureException("connection lost"));

        assertThrows(DataAccessResourceFailureException.class, () -> service.updateBusinessDate(rollTo(NEXT)));

        assertEquals(List.of(true), savesSawTransaction);
        assertEquals(1, transactionManager.begun());
        assertTrue(transactionManager.rolledBack());
        assertFalse(transactionManager.committed());
    }

    private BusinessDate recordSave(BusinessDate saved) {
        savesSawTransaction.add(RecordingTransactionManager.inTransaction());
        return saved;
    }

    private static BusinessDateDTO rollTo(LocalDate date) {
        return BusinessDateDTO.builder().type(BusinessDateType.BUSINESS_DATE).description(BusinessDateType.BUSINESS_DATE.getDescription())
                .date(date).build();
    }
}
