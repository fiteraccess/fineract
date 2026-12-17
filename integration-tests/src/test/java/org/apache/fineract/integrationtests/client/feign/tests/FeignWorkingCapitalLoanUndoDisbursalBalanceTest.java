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
package org.apache.fineract.integrationtests.client.feign.tests;

import static org.apache.fineract.integrationtests.client.feign.helpers.FeignWorkingCapitalLoanHelper.assertEqualBigDecimal;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.fineract.client.models.GetBalance;
import org.apache.fineract.integrationtests.client.FeignIntegrationTest;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignBusinessDateHelper;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignClientHelper;
import org.apache.fineract.integrationtests.client.feign.helpers.FeignWorkingCapitalLoanHelper;
import org.apache.fineract.integrationtests.client.feign.modules.WorkingCapitalLoanRequestBuilders;
import org.apache.fineract.integrationtests.common.workingcapitalloanproduct.WorkingCapitalLoanProductHelper;
import org.apache.fineract.integrationtests.common.workingcapitalloanproduct.WorkingCapitalLoanProductTestBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Undo-disbursal swaps a Working Capital loan's balance for a fresh one. The old balance is removed by orphan removal
 * and flushed before the new row is inserted, as the balance is unique per loan. Repeating the disburse / undo cycle on
 * one loan replaces the balance several times; if the old row were not deleted first, the insert would break the
 * one-balance-per-loan constraint and the undo would fail.
 */
public class FeignWorkingCapitalLoanUndoDisbursalBalanceTest extends FeignIntegrationTest {

    private static final BigDecimal PRINCIPAL = BigDecimal.valueOf(500);
    private static final BigDecimal DISBURSED = BigDecimal.valueOf(300);
    private static final BigDecimal PERIOD_PAYMENT_RATE = BigDecimal.valueOf(18);
    private static final String ISO_DATE = "2026-01-01";
    private static final String DATE = "01 January 2026";

    private FeignWorkingCapitalLoanHelper wcLoanHelper;
    private FeignClientHelper clientHelper;
    private FeignBusinessDateHelper businessDateHelper;
    private WorkingCapitalLoanProductHelper productHelper;

    private final List<Long> createdLoanIds = new ArrayList<>();

    @BeforeAll
    void setupHelpers() {
        wcLoanHelper = new FeignWorkingCapitalLoanHelper(fineractClient());
        clientHelper = new FeignClientHelper(fineractClient());
        businessDateHelper = new FeignBusinessDateHelper(fineractClient());
        productHelper = new WorkingCapitalLoanProductHelper();
    }

    @AfterAll
    void cleanupEntities() {
        createdLoanIds.forEach(wcLoanHelper::cleanupLoan);
        createdLoanIds.clear();
    }

    @Test
    void repeatedDisburseAndUndoKeepsOneConsistentBalance() {
        businessDateHelper.runAt(ISO_DATE, () -> {
            final Long loanId = submitAndApprove();

            disburse(loanId);
            final Long firstBalanceId = balanceOf(loanId).getId();
            wcLoanHelper.undoDisbursal(loanId, WorkingCapitalLoanRequestBuilders.undoDisbursal());
            final Long secondBalanceId = assertBalanceIsReplaced(loanId, firstBalanceId, "after the first undo-disbursal");

            disburse(loanId);
            assertEqualBigDecimal(DISBURSED, balanceOf(loanId).getTotalDisbursement(), "the fresh balance records the second disbursement");

            wcLoanHelper.undoDisbursal(loanId, WorkingCapitalLoanRequestBuilders.undoDisbursal());
            assertBalanceIsReplaced(loanId, secondBalanceId, "after the second undo-disbursal");

            disburse(loanId);
            final GetBalance balance = balanceOf(loanId);
            assertAll("balance after the third disbursement", //
                    () -> assertEqualBigDecimal(DISBURSED, balance.getTotalDisbursement(), "balance.totalDisbursement"),
                    () -> assertEqualBigDecimal(DISBURSED, balance.getPrincipalOutstanding(), "balance.principalOutstanding"));
        });
    }

    /** The balance is a new row (not the old one reset in place) and carries no disbursement. Returns its id. */
    private Long assertBalanceIsReplaced(final Long loanId, final Long previousBalanceId, final String when) {
        final GetBalance balance = balanceOf(loanId);
        assertAll("balance " + when, //
                () -> assertNotNull(balance.getId(), "balance.id " + when),
                () -> assertNotEquals(previousBalanceId, balance.getId(), "undo-disbursal replaces the balance row " + when),
                () -> assertEqualBigDecimal(BigDecimal.ZERO, balance.getTotalDisbursement(), "balance.totalDisbursement " + when),
                () -> assertEqualBigDecimal(BigDecimal.ZERO, balance.getPrincipalOutstanding(), "balance.principalOutstanding " + when),
                () -> assertEqualBigDecimal(BigDecimal.ZERO, balance.getTotalOutstanding(), "balance.totalOutstanding " + when));
        return balance.getId();
    }

    private Long submitAndApprove() {
        final Long clientId = clientHelper.createClient(DATE);
        final String suffix = UUID.randomUUID().toString().replace("-", "");
        final Long productId = productHelper.createWorkingCapitalLoanProduct(new WorkingCapitalLoanProductTestBuilder()
                .withName("WCL Undo " + suffix.substring(0, 8)).withShortName(suffix.substring(0, 4)).build()).getResourceId();
        final Long loanId = wcLoanHelper.submitApplication(
                WorkingCapitalLoanRequestBuilders.submitApplication(clientId, productId, PRINCIPAL, PERIOD_PAYMENT_RATE, DATE, DATE));
        createdLoanIds.add(loanId);
        wcLoanHelper.approve(loanId, WorkingCapitalLoanRequestBuilders.approve(DATE, PRINCIPAL, DATE));
        return loanId;
    }

    private void disburse(final Long loanId) {
        wcLoanHelper.disburse(loanId, WorkingCapitalLoanRequestBuilders.disburse(DATE, DISBURSED));
    }

    private GetBalance balanceOf(final Long loanId) {
        final GetBalance balance = wcLoanHelper.getLoanDetails(loanId).getBalance();
        assertNotNull(balance, "loan.balance must be present");
        return balance;
    }
}
