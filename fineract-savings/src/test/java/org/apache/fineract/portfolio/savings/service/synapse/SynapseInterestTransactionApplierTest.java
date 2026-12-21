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
package org.apache.fineract.portfolio.savings.service.synapse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.savings.SavingsAccountTransactionType;
import org.apache.fineract.portfolio.savings.domain.SavingsAccount;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountSummary;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountTransaction;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountTransactionRepository;
import org.apache.fineract.portfolio.savings.domain.SavingsAccountTransactionSummaryWrapper;
import org.apache.fineract.portfolio.savings.service.synapse.SynapseInterestTransactionApplier.ReplayResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SynapseInterestTransactionApplierTest {

    private static MockedStatic<MoneyHelper> moneyHelper;

    @Mock
    private SavingsAccountTransactionRepository transactionRepository;

    private final SavingsAccountTransactionSummaryWrapper summaryWrapper = new SavingsAccountTransactionSummaryWrapper();

    @BeforeAll
    static void initMoney() {
        moneyHelper = Mockito.mockStatic(MoneyHelper.class);
        moneyHelper.when(MoneyHelper::getMathContext).thenReturn(new MathContext(12, RoundingMode.HALF_EVEN));
        moneyHelper.when(MoneyHelper::getRoundingMode).thenReturn(RoundingMode.HALF_EVEN);
    }

    @AfterAll
    static void closeMoney() {
        moneyHelper.close();
    }

    @BeforeEach
    void setBusinessDate() {
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 20))));
    }

    @AfterEach
    void clearBusinessDate() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void interestPosting_createsTransaction_andCreditsBalance() throws Exception {
        SavingsAccount account = buildAccount(1L, new BigDecimal("1000.00"));
        when(transactionRepository.findByRefNo("trace-1")).thenReturn(Collections.emptyList());

        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult result = service.replay(account, "INTEREST_POSTING", new BigDecimal("250.00"), LocalDate.of(2026, 3, 20), null,
                "trace-1");

        assertThat(result.alreadyExists()).isFalse();
        assertThat(result.transaction().getTypeOf()).isEqualTo(SavingsAccountTransactionType.INTEREST_POSTING.getValue());
        assertThat(result.transaction().getRefNo()).isEqualTo("trace-1");
        assertThat(result.transaction().getAmount()).isEqualByComparingTo("250.00");
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1250.00");
        assertThat(result.transaction().getRunningBalance()).isEqualByComparingTo("1250.00");
    }

    @Test
    void overdraftInterest_createsTransaction_andDebitsBalance() throws Exception {
        SavingsAccount account = buildAccount(2L, new BigDecimal("1000.00"));
        when(transactionRepository.findByRefNo("trace-2")).thenReturn(Collections.emptyList());

        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult result = service.replay(account, "OVERDRAFT_INTEREST", new BigDecimal("50.00"), LocalDate.of(2026, 3, 20),
                new BigDecimal("300.00"), "trace-2");

        assertThat(result.alreadyExists()).isFalse();
        assertThat(result.transaction().getTypeOf()).isEqualTo(SavingsAccountTransactionType.OVERDRAFT_INTEREST.getValue());
        assertThat(result.transaction().getOverdraftAmount(account.getCurrency()).getAmount()).isEqualByComparingTo("300.00");
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("950.00");
    }

    @Test
    void withholdTax_createsTransaction_andDebitsBalance() throws Exception {
        SavingsAccount account = buildAccount(3L, new BigDecimal("1000.00"));
        when(transactionRepository.findByRefNo("trace-3")).thenReturn(Collections.emptyList());

        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult result = service.replay(account, "WITHHOLD_TAX", new BigDecimal("25.00"), LocalDate.of(2026, 3, 20), null, "trace-3");

        assertThat(result.alreadyExists()).isFalse();
        assertThat(result.transaction().getTypeOf()).isEqualTo(SavingsAccountTransactionType.WITHHOLD_TAX.getValue());
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("975.00");
    }

    @Test
    void duplicateTraceId_returnsExistingTransaction() throws Exception {
        SavingsAccount account = buildAccount(4L, new BigDecimal("1000.00"));
        SavingsAccountTransaction existingTx = SavingsAccountTransaction.interestPosting(account, account.office(),
                LocalDate.of(2026, 3, 19),
                org.apache.fineract.organisation.monetary.domain.Money.of(account.getCurrency(), new BigDecimal("100.00")), false);
        when(transactionRepository.findByRefNo("trace-dup")).thenReturn(List.of(existingTx));

        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult result = service.replay(account, "INTEREST_POSTING", new BigDecimal("250.00"), LocalDate.of(2026, 3, 20), null,
                "trace-dup");

        assertThat(result.alreadyExists()).isTrue();
        assertThat(result.transaction()).isSameAs(existingTx);
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void replayOfAPostingSinceReversed_isNotBookedAgain() throws Exception {
        SavingsAccount account = buildAccount(11L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult posted = postedInterest(service, account, 80L);
        service.reverse(account, "INTEREST_POSTING", 80L);
        when(transactionRepository.findByRefNo("trace-post")).thenReturn(List.of(posted.transaction()));

        ReplayResult late = service.replay(account, "INTEREST_POSTING", new BigDecimal("250.00"), LocalDate.of(2026, 2, 28), null,
                "trace-post");

        assertThat(late.alreadyExists()).isTrue();
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void aManualPostingReplaysAsManual() throws Exception {
        SavingsAccount account = buildAccount(12L, new BigDecimal("1000.00"));
        when(transactionRepository.findByRefNo("trace-manual")).thenReturn(Collections.emptyList());
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        ReplayResult result = service.replay(account, "INTEREST_POSTING", new BigDecimal("12.00"), LocalDate.of(2026, 3, 15), null,
                "trace-manual", true);

        assertThat(result.transaction().isManualTransaction()).isTrue();
    }

    @Test
    void unknownTransactionType_throwsValidationException() throws Exception {
        SavingsAccount account = buildAccount(5L, new BigDecimal("1000.00"));
        when(transactionRepository.findByRefNo("trace-bad")).thenReturn(Collections.emptyList());

        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        assertThatThrownBy(
                () -> service.replay(account, "INVALID_TYPE", new BigDecimal("10.00"), LocalDate.of(2026, 3, 20), null, "trace-bad"))
                .isInstanceOfSatisfying(PlatformApiDataValidationException.class, ex -> assertThat(ex.getErrors()).singleElement()
                        .satisfies(err -> assertThat(err.getDefaultUserMessage()).contains("INVALID_TYPE")));
    }

    private ReplayResult postedInterest(SynapseInterestTransactionApplier service, SavingsAccount account, long txId) throws Exception {
        when(transactionRepository.findByRefNo("trace-post")).thenReturn(Collections.emptyList());
        ReplayResult posted = service.replay(account, "INTEREST_POSTING", new BigDecimal("250.00"), LocalDate.of(2026, 2, 28), null,
                "trace-post");
        setField(AbstractPersistableCustom.class, posted.transaction(), "id", txId);
        return posted;
    }

    @Test
    void backdatedReplay_stampsItsLedgerPosition_andReChainsLaterRows() throws Exception {
        // Interest for a closed period is replayed after a later withdrawal was already booked.
        SavingsAccount account = buildAccount(21L, new BigDecimal("1000.00"));
        SavingsAccountTransaction laterWithdrawal = SavingsAccountTransaction.withdrawal(account, account.office(), null,
                LocalDate.of(2026, 3, 15), Money.of(account.getCurrency(), new BigDecimal("300.00")), null);
        laterWithdrawal.setRunningBalance(Money.of(account.getCurrency(), new BigDecimal("700.00")));
        account.addTransaction(laterWithdrawal);
        when(transactionRepository.findByRefNo("trace-backdated")).thenReturn(Collections.emptyList());

        ReplayResult result = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account,
                "INTEREST_POSTING", new BigDecimal("50.00"), LocalDate.of(2026, 3, 10), null, "trace-backdated");

        assertThat(result.transaction().getRunningBalance()).isEqualByComparingTo("1050.00");
        assertThat(laterWithdrawal.getRunningBalance()).isEqualByComparingTo("750.00");
    }

    @Test
    void replay_countsActiveHoldsInTheRunningBalance() throws Exception {
        // The summary's account balance ignores holds; the running balance (and the daily snapshot copied from it)
        // does not.
        SavingsAccount account = buildAccount(22L, new BigDecimal("1000.00"));
        account.addTransaction(SavingsAccountTransaction.holdAmount(account, account.office(), null, LocalDate.of(2026, 3, 5),
                Money.of(account.getCurrency(), new BigDecimal("100.00")), false));
        when(transactionRepository.findByRefNo("trace-hold")).thenReturn(Collections.emptyList());

        ReplayResult result = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account,
                "INTEREST_POSTING", new BigDecimal("50.00"), LocalDate.of(2026, 3, 20), null, "trace-hold");

        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1050.00");
        assertThat(result.transaction().getRunningBalance()).isEqualByComparingTo("950.00");
    }

    @Test
    void reverse_reChainsTheRowsAfterTheReversedPosting() throws Exception {
        SavingsAccount account = buildAccount(23L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        postedInterest(service, account, 80L);
        SavingsAccountTransaction laterWithdrawal = SavingsAccountTransaction.withdrawal(account, account.office(), null,
                LocalDate.of(2026, 3, 15), Money.of(account.getCurrency(), new BigDecimal("300.00")), null);
        laterWithdrawal.setRunningBalance(Money.of(account.getCurrency(), new BigDecimal("950.00")));
        account.addTransaction(laterWithdrawal);

        service.reverse(account, "INTEREST_POSTING", 80L);

        assertThat(laterWithdrawal.getRunningBalance()).isEqualByComparingTo("700.00");
    }

    @Test
    void reverse_marksThePostingReversed_andTakesItBackOutOfTheBalances() throws Exception {
        SavingsAccount account = buildAccount(6L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        ReplayResult posted = postedInterest(service, account, 77L);

        ReplayResult result = service.reverse(account, "INTEREST_POSTING", 77L);

        assertThat(result.alreadyExists()).isFalse();
        assertThat(result.transaction()).isSameAs(posted.transaction());
        assertThat(result.transaction().isReversed()).isTrue();
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1000.00");
        assertThat(account.getSummary().getTotalInterestPosted()).isEqualByComparingTo("0");
        assertThat(account.getSummary().getInterestPostedTillDate()).isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void reverse_ofAnAlreadyReversedPosting_changesNothing() throws Exception {
        SavingsAccount account = buildAccount(7L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        postedInterest(service, account, 78L);
        service.reverse(account, "INTEREST_POSTING", 78L);

        ReplayResult again = service.reverse(account, "INTEREST_POSTING", 78L);

        assertThat(again.alreadyExists()).isTrue();
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void reverse_refusesAPostingOfAnotherType() throws Exception {
        SavingsAccount account = buildAccount(8L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        postedInterest(service, account, 79L);

        assertThatThrownBy(() -> service.reverse(account, "WITHHOLD_TAX", 79L)).isInstanceOfSatisfying(
                GeneralPlatformDomainRuleException.class,
                ex -> assertThat(ex.getGlobalisationMessageCode()).isEqualTo("error.msg.savings.replay.original.type.mismatch"));
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1250.00");
    }

    @Test
    void reverse_refusesATransactionNotOnTheAccount() throws Exception {
        SavingsAccount account = buildAccount(9L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        assertThatThrownBy(() -> service.reverse(account, "INTEREST_POSTING", 404L)).isInstanceOfSatisfying(
                GeneralPlatformDomainRuleException.class,
                ex -> assertThat(ex.getGlobalisationMessageCode()).isEqualTo("error.msg.savings.replay.original.not.found"));
    }

    @Test
    void reverse_needsTheOriginalTransactionId() throws Exception {
        SavingsAccount account = buildAccount(10L, new BigDecimal("1000.00"));
        SynapseInterestTransactionApplier service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        assertThatThrownBy(() -> service.reverse(account, "INTEREST_POSTING", null)).isInstanceOf(PlatformApiDataValidationException.class);
    }

    private static final LocalDate OPENING_DATE = LocalDate.of(2026, 1, 1);

    private static SavingsAccount buildAccount(Long id, BigDecimal balance) throws Exception {
        MonetaryCurrency ngn = new MonetaryCurrency("NGN", 2, null);

        Office office = Office.headOffice("HQ", LocalDate.of(2020, 1, 1), null);
        setField(AbstractPersistableCustom.class, office, "id", 1L);

        Client client = new Client() {};
        client.setOffice(office);
        setField(AbstractPersistableCustom.class, client, "id", id);

        java.lang.reflect.Constructor<SavingsAccountSummary> ctor = SavingsAccountSummary.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        SavingsAccountSummary summary = ctor.newInstance();
        summary.setAccountBalance(balance);

        SavingsAccount account = new SavingsAccount() {};
        setField(AbstractPersistableCustom.class, account, "id", id);
        setField(SavingsAccount.class, account, "currency", ngn);
        setField(SavingsAccount.class, account, "client", client);
        setField(SavingsAccount.class, account, "summary", summary);
        // The ledger behind the summary balance: replays stamp running balances from the transactions, not the summary.
        account.addTransaction(SavingsAccountTransaction.deposit(account, office, null, OPENING_DATE,
                org.apache.fineract.organisation.monetary.domain.Money.of(ngn, balance), null));

        return account;
    }

    private void goalProduct(SavingsAccount account) throws Exception {
        var product = Mockito.mock(org.apache.fineract.portfolio.savings.domain.SavingsProduct.class);
        when(product.getProductCategory()).thenReturn(org.apache.fineract.portfolio.savings.SavingsProductCategory.GOAL);
        setField(SavingsAccount.class, account, "product", product);
    }

    @Test
    void goalPenaltyReducesPayableWithoutDebitingPrincipal() throws Exception {
        var account = buildAccount(561L, new BigDecimal("1000.00"));
        goalProduct(account);
        account.addTransaction(SavingsAccountTransaction.accrual(account, account.office(), LocalDate.of(2026, 3, 19),
                org.apache.fineract.organisation.monetary.domain.Money.of(account.getCurrency(), new BigDecimal("4.12")), false, null));
        var result = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account, "GOAL_PENALTY",
                new BigDecimal("2.06"), LocalDate.of(2026, 3, 20), null, "goal-penalty");
        assertThat(result.transaction().getTransactionType()).isEqualTo(SavingsAccountTransactionType.GOAL_PENALTY);
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1000.00");
        assertThat(result.transaction().getRunningBalance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void fullForfeiturePermanentlyStopsAccrualWithoutTax() throws Exception {
        var account = buildAccount(562L, new BigDecimal("90000.00"));
        goalProduct(account);
        account.addTransaction(SavingsAccountTransaction.accrual(account, account.office(), LocalDate.of(2026, 3, 19),
                org.apache.fineract.organisation.monetary.domain.Money.of(account.getCurrency(), new BigDecimal("3275")), false, null));
        new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account, "GOAL_FORFEITURE",
                new BigDecimal("3275"), LocalDate.of(2026, 3, 20), null, "goal-forfeit");
        assertThat(account.isGoalAccrualStopped()).isTrue();
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("90000");
    }

    @Test
    void cannotForfeitMoreThanAccruedPayable() throws Exception {
        var account = buildAccount(563L, new BigDecimal("1000"));
        goalProduct(account);
        assertThatThrownBy(() -> new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account,
                "GOAL_PENALTY", BigDecimal.ONE, LocalDate.of(2026, 3, 20), null, "over-payable"))
                .isInstanceOf(GeneralPlatformDomainRuleException.class);
    }

    @Test
    void zeroInterestForfeitureStillStopsAccrual() throws Exception {
        var account = buildAccount(564L, new BigDecimal("1000"));
        goalProduct(account);
        new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account, "GOAL_FORFEITURE", BigDecimal.ZERO,
                LocalDate.of(2026, 3, 20), null, "zero-forfeit");
        assertThat(account.isGoalAccrualStopped()).isTrue();
    }

    private SavingsAccountTransaction forfeited(SynapseInterestTransactionApplier service, SavingsAccount account, String trace, long txId)
            throws Exception {
        var forfeiture = service.replay(account, "GOAL_FORFEITURE", BigDecimal.ZERO, LocalDate.of(2026, 3, 20), null, trace).transaction();
        setField(AbstractPersistableCustom.class, forfeiture, "id", txId);
        return forfeiture;
    }

    @Test
    void reversingTheOnlyForfeitureRestartsAccrual() throws Exception {
        var account = buildAccount(566L, new BigDecimal("1000"));
        goalProduct(account);
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        forfeited(service, account, "forfeit-1", 901L);

        service.reverse(account, "GOAL_FORFEITURE", 901L);

        assertThat(account.isGoalAccrualStopped()).isFalse();
    }

    @Test
    void aPenaltyIsReversedByTheTraceIdItWasReplayedUnder() throws Exception {
        var account = buildAccount(569L, new BigDecimal("1000"));
        goalProduct(account);
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        var penalty = service.replay(account, "GOAL_PENALTY", BigDecimal.ZERO, LocalDate.of(2026, 3, 20), null, "penalty-trace")
                .transaction();
        setField(AbstractPersistableCustom.class, penalty, "id", 906L);

        var result = service.reverse(account, "GOAL_PENALTY", null, "penalty-trace");

        assertThat(result.alreadyExists()).isFalse();
        assertThat(result.transaction()).isSameAs(penalty);
        assertThat(penalty.isReversed()).isTrue();
        assertThat(service.reverse(account, "GOAL_PENALTY", null, "penalty-trace").alreadyExists()).isTrue();
    }

    @Test
    void aReversalNamingNeitherIdNorReferenceIsRefused() throws Exception {
        var account = buildAccount(570L, new BigDecimal("1000"));
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        assertThatThrownBy(() -> service.reverse(account, "GOAL_PENALTY", null, " "))
                .isInstanceOf(PlatformApiDataValidationException.class);
    }

    @Test
    void anUnknownReferenceIsRefused() throws Exception {
        var account = buildAccount(571L, new BigDecimal("1000"));
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);

        assertThatThrownBy(() -> service.reverse(account, "GOAL_PENALTY", null, "no-such-trace"))
                .isInstanceOf(GeneralPlatformDomainRuleException.class);
    }

    @Test
    void reversingOneOfTwoForfeituresKeepsAccrualStopped() throws Exception {
        var account = buildAccount(567L, new BigDecimal("1000"));
        goalProduct(account);
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        forfeited(service, account, "forfeit-1", 902L);
        forfeited(service, account, "forfeit-2", 903L);

        service.reverse(account, "GOAL_FORFEITURE", 902L);

        assertThat(account.isGoalAccrualStopped()).isTrue();
    }

    @Test
    void reversingInterestPostingNeverTouchesTheForfeitureStop() throws Exception {
        var account = buildAccount(568L, new BigDecimal("1000"));
        goalProduct(account);
        var service = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper);
        forfeited(service, account, "forfeit-1", 904L);
        postedInterest(service, account, 905L);

        service.reverse(account, "INTEREST_POSTING", 905L);

        assertThat(account.isGoalAccrualStopped()).isTrue();
    }

    @Test
    void smallWithholdingTaxRetainsExactAmountAndTaxComponent() throws Exception {
        var account = buildAccount(565L, new BigDecimal("1002.06"));
        var component = org.apache.fineract.portfolio.tax.domain.TaxComponent.createTaxComponent("WHT", new BigDecimal("10"), null, null,
                org.apache.fineract.accounting.glaccount.domain.GLAccountType.LIABILITY,
                Mockito.mock(org.apache.fineract.accounting.glaccount.domain.GLAccount.class), LocalDate.of(2020, 1, 1));
        var mapping = org.apache.fineract.portfolio.tax.domain.TaxGroupMappings.createTaxGroupMappings(component, LocalDate.of(2020, 1, 1));
        var group = org.apache.fineract.portfolio.tax.domain.TaxGroup.createTaxGroup("WHT",
                new java.util.HashSet<>(java.util.Set.of(mapping)));
        setField(SavingsAccount.class, account, "taxGroup", group);
        var result = new SynapseInterestTransactionApplier(transactionRepository, summaryWrapper).replay(account, "WITHHOLD_TAX",
                new BigDecimal("0.21"), LocalDate.of(2026, 3, 20), null, "goal-tax");
        assertThat(account.getSummary().getAccountBalance()).isEqualByComparingTo("1001.85");
        assertThat(result.transaction().getTaxDetails()).hasSize(1);
    }

    private static void setField(Class<?> clazz, Object target, String name, Object value) throws Exception {
        java.lang.reflect.Field f = clazz.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
