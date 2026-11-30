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
package org.apache.fineract.cob.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.apache.fineract.cob.COBBusinessStep;
import org.apache.fineract.cob.COBBusinessStepService;
import org.apache.fineract.cob.COBBusinessStepServiceImpl;
import org.apache.fineract.cob.domain.BatchBusinessStepRepository;
import org.apache.fineract.cob.exceptions.BusinessStepException;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.persistence.RecordingTransactionManager;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.event.business.service.BusinessEventNotifierService;
import org.apache.fineract.portfolio.eod.domain.EodRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Access fork: {@code run} is SUPPORTS so the EOD chain, which calls it with no transaction, commits each step's writes
 * as it goes, while a COB worker inside its chunk transaction still joins it and marks it rollback-only on failure.
 * Exercised through a real Spring transaction proxy, as the application calls it.
 */
class COBBusinessStepServiceTransactionTest {

    private static final String STEP = "eodStep";

    private final RecordingTransactionManager transactionManager = new RecordingTransactionManager();
    private final ApplicationContext applicationContext = mock(ApplicationContext.class);
    private final ConfigurationDomainService configurationDomainService = mock(ConfigurationDomainService.class);
    private final ReloaderService reloaderService = mock(ReloaderService.class);
    @SuppressWarnings("unchecked")
    private final COBBusinessStep<EodRun> step = mock(COBBusinessStep.class);
    private final EodRun run = EodRun.start(LocalDate.of(2026, 11, 30), LocalDateTime.of(2026, 11, 30, 18, 0));
    private final List<Boolean> stepSawTransaction = new ArrayList<>();

    private COBBusinessStepService service;

    @BeforeEach
    void setUp() {
        service = transactionManager.transactional(
                new COBBusinessStepServiceImpl(mock(BatchBusinessStepRepository.class), applicationContext, mock(ListableBeanFactory.class),
                        mock(BusinessEventNotifierService.class), configurationDomainService, reloaderService),
                COBBusinessStepService.class);

        when(configurationDomainService.isCOBBulkEventEnabled()).thenReturn(false);
        when(applicationContext.getBean(eq(STEP))).thenReturn(step);
        when(reloaderService.reload(eq(run))).thenReturn(run);
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Nested
    class CalledWithoutATransaction {

        @Test
        void runsTheStepWithoutOpeningOne() {
            when(step.execute(eq(run))).thenAnswer(invocation -> recordTransaction());

            service.run(steps(), run);

            assertEquals(List.of(false), stepSawTransaction);
            assertEquals(0, transactionManager.begun());
        }
    }

    @Nested
    class CalledInsideATransaction {

        @Test
        void joinsIt() {
            when(step.execute(eq(run))).thenAnswer(invocation -> recordTransaction());

            new TransactionTemplate(transactionManager).executeWithoutResult(status -> service.run(steps(), run));

            assertEquals(List.of(true), stepSawTransaction);
            assertEquals(1, transactionManager.begun());
        }

        @Test
        void marksItRollbackOnlyWhenAStepFails() {
            when(step.execute(eq(run))).thenThrow(new IllegalStateException("boom"));

            assertThrows(UnexpectedRollbackException.class, () -> new TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> assertThrows(BusinessStepException.class, () -> service.run(steps(), run))));

            assertTrue(transactionManager.rolledBack());
            assertFalse(transactionManager.committed());
        }
    }

    private EodRun recordTransaction() {
        stepSawTransaction.add(RecordingTransactionManager.inTransaction());
        return run;
    }

    private static TreeMap<Long, String> steps() {
        var steps = new TreeMap<Long, String>();
        steps.put(1L, STEP);
        return steps;
    }
}
