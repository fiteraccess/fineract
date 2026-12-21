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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.fineract.portfolio.savings.SavingsAccountTransactionType;
import org.junit.jupiter.api.Test;

/**
 * The one-off running balance rebuild hard-codes which transaction types add and which subtract. Those lists must be
 * exactly the types {@code SavingsAccount.recalculateDailyBalances} treats that way, or the rebuild writes balances the
 * application disagrees with (and a new type would silently count zero).
 */
class SavingsRunningBalanceRebuildSqlTest {

    private static final String SQL = "db/changelog/tenant/module/savings/parts/parts/2021_rebuild_savings_running_balance_and_daily_snapshot.sql";

    @Test
    void signedTypeListsMatchTheRunningBalanceRule() throws IOException {
        final String sql = read();
        final Set<Integer> adding = Arrays.stream(SavingsAccountTransactionType.values()).filter(t -> t.isCredit() || t.isAmountRelease())
                .map(SavingsAccountTransactionType::getValue).collect(Collectors.toSet());
        final Set<Integer> subtracting = Arrays.stream(SavingsAccountTransactionType.values())
                .filter(t -> t.isDebit() || t.isAmountOnHold()).map(SavingsAccountTransactionType::getValue).collect(Collectors.toSet());

        assertThat(typeList(sql, "THEN amount")).isEqualTo(adding);
        assertThat(typeList(sql, "THEN -amount")).isEqualTo(subtracting);
    }

    private static Set<Integer> typeList(final String sql, final String branch) {
        final Matcher matcher = Pattern.compile("transaction_type_enum IN \\(([0-9,\\s]+)\\) " + Pattern.quote(branch)).matcher(sql);
        assertThat(matcher.find()).as("CASE branch '%s' in %s", branch, SQL).isTrue();
        return Arrays.stream(matcher.group(1).split(",")).map(String::trim).map(Integer::valueOf).collect(Collectors.toSet());
    }

    private static String read() throws IOException {
        try (InputStream in = SavingsRunningBalanceRebuildSqlTest.class.getClassLoader().getResourceAsStream(SQL)) {
            assertThat(in).as(SQL).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
