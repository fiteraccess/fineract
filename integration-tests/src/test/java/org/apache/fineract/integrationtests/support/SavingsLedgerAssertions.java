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
package org.apache.fineract.integrationtests.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks a savings account's stored running balances and daily balance snapshot against its ledger, read straight from
 * the tenant database: the running sum of the standing rows by the rule and in the order
 * {@code SavingsAccount.recalculateDailyBalances} uses (credits and hold releases add, debits and holds subtract,
 * ordered by transaction date, created_on_utc, id).
 */
public final class SavingsLedgerAssertions {

    private static final String LEDGER = """
            SELECT id, transaction_date, created_on_utc, running_balance_derived,
                   SUM(CASE WHEN transaction_type_enum IN (1, 3, 8, 21) THEN amount
                            WHEN transaction_type_enum IN (2, 4, 5, 7, 17, 18, 20, 24, 25, 26, 27, 28, 29) THEN -amount
                            ELSE 0 END)
                       OVER (ORDER BY transaction_date, created_on_utc NULLS LAST, id ROWS UNBOUNDED PRECEDING) AS ledger_balance
              FROM m_savings_account_transaction
             WHERE savings_account_id = ? AND is_reversed = false AND is_reversal = false
            """;

    private SavingsLedgerAssertions() {}

    /** Every standing row's running balance equals the ledger's balance after that row. */
    public static void assertRunningBalancesMatchLedger(final JdbcTemplate jdbc, final long savingsId) {
        final List<Map<String, Object>> wrong = jdbc
                .queryForList(
                        "SELECT id, transaction_date, running_balance_derived, ledger_balance FROM (" + LEDGER
                                + ") l WHERE running_balance_derived IS DISTINCT FROM ledger_balance ORDER BY transaction_date, id",
                        savingsId);
        assertThat(wrong).as("rows whose running balance disagrees with the ledger on savings account %s", savingsId).isEmpty();
    }

    /**
     * Every date with a standing transaction has a snapshot row holding that date's closing ledger balance, and no
     * other date has one. Run the daily balance sync first.
     */
    public static void assertDailySnapshotMatchesLedger(final JdbcTemplate jdbc, final long savingsId) {
        final String endOfDay = "SELECT DISTINCT ON (transaction_date) transaction_date AS balance_date, ledger_balance FROM (" + LEDGER
                + ") l ORDER BY transaction_date, created_on_utc DESC NULLS FIRST, id DESC";
        final List<Map<String, Object>> wrong = jdbc.queryForList("""
                SELECT COALESCE(e.balance_date, s.balance_date) AS balance_date, e.ledger_balance, s.end_of_day_balance
                  FROM (%s) e
                  FULL JOIN (SELECT balance_date, end_of_day_balance FROM m_savings_account_daily_balance WHERE savings_account_id = ?) s
                    ON s.balance_date = e.balance_date
                 WHERE s.end_of_day_balance IS DISTINCT FROM e.ledger_balance
                 ORDER BY 1
                """.formatted(endOfDay), savingsId, savingsId);
        assertThat(wrong).as("daily balance snapshot rows that disagree with the ledger on savings account %s", savingsId).isEmpty();
    }
}
