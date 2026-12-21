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
package org.apache.fineract.portfolio.savings.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.client.domain.Client;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Running balances re-stamped outside a full recalculation: the rule and order must be those of
 * {@code recalculateDailyBalances}, and nothing but the running balance may change (no overdraft reallocation, no
 * re-booking of an already-journalled row).
 */
class SavingsAccountRunningBalanceRestampTest {

    private static final LocalDate D1 = LocalDate.of(2026, 3, 1);
    private static final LocalDate D2 = LocalDate.of(2026, 3, 2);
    private static final LocalDate D3 = LocalDate.of(2026, 3, 3);
    private static final LocalDate D4 = LocalDate.of(2026, 3, 4);

    private static MockedStatic<MoneyHelper> moneyHelper;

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
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 10))));
    }

    @AfterEach
    void clearBusinessDate() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void restampFollowsTheRecalculationRule_holdsAndReleasesCount_escheatAndReversedRowsDoNot() throws Exception {
        final SavingsAccount account = account();
        final SavingsAccountTransaction deposit = add(account,
                SavingsAccountTransaction.deposit(account, account.office(), null, D1, money(account, "1000"), null));
        final SavingsAccountTransaction hold = add(account,
                SavingsAccountTransaction.holdAmount(account, account.office(), null, D2, money(account, "200"), false));
        final SavingsAccountTransaction reversed = add(account,
                SavingsAccountTransaction.withdrawal(account, account.office(), null, D2, money(account, "50"), null));
        reversed.reverse();
        final SavingsAccountTransaction release = add(account, SavingsAccountTransaction.releaseAmount(hold, D3));
        final SavingsAccountTransaction escheat = add(account, SavingsAccountTransaction.escheat(account, D4, money(account, "1000"), "t"));

        account.restampRunningBalancesFrom(D1);

        assertThat(deposit.getRunningBalance()).isEqualByComparingTo("1000");
        assertThat(hold.getRunningBalance()).isEqualByComparingTo("800");
        assertThat(reversed.getRunningBalance()).isNull();
        assertThat(release.getRunningBalance()).isEqualByComparingTo("1000");
        assertThat(escheat.getRunningBalance()).isEqualByComparingTo("1000");
    }

    @Test
    void restampLeavesRowsBeforeTheDateAlone() throws Exception {
        final SavingsAccount account = account();
        final SavingsAccountTransaction deposit = add(account,
                SavingsAccountTransaction.deposit(account, account.office(), null, D1, money(account, "1000"), null));
        deposit.setRunningBalance(money(account, "999"));
        final SavingsAccountTransaction later = add(account,
                SavingsAccountTransaction.withdrawal(account, account.office(), null, D3, money(account, "100"), null));

        account.restampRunningBalancesFrom(D2);

        assertThat(deposit.getRunningBalance()).isEqualByComparingTo("999");
        assertThat(later.getRunningBalance()).isEqualByComparingTo("900");
    }

    @Test
    void referenceLegReChainNeverRebooksAJournalledRowWhoseOverdraftPortionWouldChange() throws Exception {
        // D1 deposit 1000, D3 withdrawal 1000 already persisted and carrying an overdraft portion of 100 from the
        // parent's
        // own recalculation, D4 deposit 500, on an interest-bearing account. A backdated D2 fee leg of 7.50 lands
        // afterwards. A full recalculation sees D3's overdraft portion move to 107.50 and reverse-and-rebooks it with
        // no
        // journal entries (see the control test below); the re-chain must only move running balances.
        final Fixture fixture = overdraftFixture();

        fixture.account.recalculateRunningBalancesAfterReferenceLegs(D2, LocalDate.of(2026, 3, 10), false);

        assertThat(fixture.account.getTransactions()).containsExactlyElementsOf(fixture.before);
        assertThat(fixture.d3.isReversed()).isFalse();
        assertThat(fixture.d3.getOverdraftAmount()).isEqualByComparingTo("100");
        assertThat(fixture.vat.getRunningBalance()).isEqualByComparingTo("892.50");
        assertThat(fixture.d3.getRunningBalance()).isEqualByComparingTo("-107.50");
        assertThat(fixture.d4.getRunningBalance()).isEqualByComparingTo("392.50");
    }

    @Test
    void controlAFullRecalculationOnTheSameFixtureDoesRebookTheJournalledRow() throws Exception {
        // Proves the fixture reaches the reverse-and-rebook branch the re-chain must stay out of.
        final Fixture fixture = overdraftFixture();

        fixture.account.recalculateDailyBalances(Money.zero(fixture.account.getCurrency()), LocalDate.of(2026, 3, 10), false, false);

        assertThat(fixture.d3.isReversed()).isTrue();
        assertThat(fixture.account.getTransactions()).hasSizeGreaterThan(fixture.before.size());
    }

    private record Fixture(SavingsAccount account, SavingsAccountTransaction vat, SavingsAccountTransaction d3,
            SavingsAccountTransaction d4, List<SavingsAccountTransaction> before) {
    }

    private static Fixture overdraftFixture() throws Exception {
        final SavingsAccount account = account();
        setField(SavingsAccount.class, account, "nominalAnnualInterestRate", new BigDecimal("5"));
        add(account, SavingsAccountTransaction.deposit(account, account.office(), null, D1, money(account, "1000"), null));
        add(account, SavingsAccountTransaction.withdrawal(account, account.office(), null, D2, money(account, "100"), null));
        final SavingsAccountTransaction vat = add(account,
                SavingsAccountTransaction.vat(account, account.office(), D2, money(account, "7.50"), "ref", null));
        final SavingsAccountTransaction d3 = add(account,
                SavingsAccountTransaction.withdrawal(account, account.office(), null, D3, money(account, "1000"), null));
        setField(AbstractPersistableCustom.class, d3, "id", 303L);
        d3.setOverdraftAmount(money(account, "100"));
        d3.setRunningBalance(money(account, "-100"));
        final SavingsAccountTransaction d4 = add(account,
                SavingsAccountTransaction.deposit(account, account.office(), null, D4, money(account, "500"), null));
        d4.setRunningBalance(money(account, "400"));
        return new Fixture(account, vat, d3, d4, new ArrayList<>(account.getTransactions()));
    }

    @Test
    void endOfDayBalancesOverAGivenListMatchTheAccountsOwn() throws Exception {
        final SavingsAccount account = account();
        add(account, SavingsAccountTransaction.deposit(account, account.office(), null, D1, money(account, "1000"), null));
        add(account, SavingsAccountTransaction.holdAmount(account, account.office(), null, D1, money(account, "100"), false));
        add(account, SavingsAccountTransaction.interestPosting(account, account.office(), D3, money(account, "5"), false));

        assertThat(amounts(SavingsAccount.endOfDayRunningBalances(account.getTransactions(), account.getCurrency())))
                .isEqualTo(amounts(account.endOfDayRunningBalances()));
        assertThat(account.endOfDayRunningBalances().get(D1).getAmount()).isEqualByComparingTo("900");
        assertThat(account.endOfDayRunningBalances().get(D3).getAmount()).isEqualByComparingTo("905");
    }

    private static Map<LocalDate, BigDecimal> amounts(final Map<LocalDate, Money> balances) {
        final Map<LocalDate, BigDecimal> amounts = new java.util.TreeMap<>();
        balances.forEach((date, balance) -> amounts.put(date, balance.getAmount().stripTrailingZeros()));
        return amounts;
    }

    private static SavingsAccountTransaction add(final SavingsAccount account, final SavingsAccountTransaction transaction) {
        account.addTransaction(transaction);
        return transaction;
    }

    private static Money money(final SavingsAccount account, final String amount) {
        return Money.of(account.getCurrency(), new BigDecimal(amount));
    }

    private static SavingsAccount account() throws Exception {
        final MonetaryCurrency ngn = new MonetaryCurrency("NGN", 2, null);
        final Office office = Office.headOffice("HQ", LocalDate.of(2020, 1, 1), null);
        setField(AbstractPersistableCustom.class, office, "id", 1L);
        final Client client = new Client() {};
        client.setOffice(office);
        setField(AbstractPersistableCustom.class, client, "id", 1L);
        final java.lang.reflect.Constructor<SavingsAccountSummary> ctor = SavingsAccountSummary.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        final SavingsAccount account = new SavingsAccount() {};
        setField(AbstractPersistableCustom.class, account, "id", 1L);
        setField(SavingsAccount.class, account, "currency", ngn);
        setField(SavingsAccount.class, account, "client", client);
        setField(SavingsAccount.class, account, "summary", ctor.newInstance());
        return account;
    }

    private static void setField(final Class<?> clazz, final Object target, final String name, final Object value) throws Exception {
        final java.lang.reflect.Field field = clazz.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
