--
-- Licensed to the Apache Software Foundation (ASF) under one
-- or more contributor license agreements. See the NOTICE file
-- distributed with this work for additional information
-- regarding copyright ownership. The ASF licenses this file
-- to you under the Apache License, Version 2.0 (the
-- "License"), you may not use this file except in compliance
-- with the License. You may obtain a copy of the License at
--
-- http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing,
-- software distributed under the License is distributed on an
-- "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
-- KIND, either express or implied. See the License for the
-- specific language governing permissions and limitations
-- under the License.
--

-- One-off correction of savings running balances and the daily balance snapshot (PostgreSQL).
--
-- Run by Liquibase (2021_rebuild_savings_running_balance_and_daily_snapshot.xml) and safe to run again by hand as a
-- reconciliation, in one transaction:  psql -1 -v ON_ERROR_STOP=1 -f <this file>
-- A second run changes nothing. Stop every savings writer and the daily balance sync on every application instance,
-- whatever its version, before running it, and resume only after it commits: one transaction makes the correction
-- atomic but does not serialise its window sums against a concurrent writer, which could commit a newer balance that
-- this run then overwrites. The table lock below fails fast (NOWAIT) instead of running alongside an open writer.
--
-- 1. running_balance_derived on every standing row (not reversed, not a reversal mirror) is re-derived from the ledger
--    by the rule SavingsAccount.recalculateDailyBalances applies, in the order SavingsAccountTransactionComparator
--    gives (transaction date, created_on_utc, id): credits and hold releases add, debits and holds subtract, escheat,
--    accruals and every other type count zero. Only rows whose value differs are written, last_modified_on_utc,
--    overdraft amounts, reversed rows and the account summary are not touched.
-- 2. m_savings_account_daily_balance is rebuilt from those rows: a date with no standing transaction loses its row,
--    every other date takes the running balance of its last standing row (as the hourly sync's drain does).
--
-- The dirty queue and the sync watermark are left alone: pairs queued meanwhile are re-derived from the corrected
-- running balances by the next sync.
--
-- The type lists below must match SavingsAccountTransactionType (isCredit/isAmountRelease, isDebit/isAmountOnHold),
-- SavingsRunningBalanceRebuildSqlTest checks them.

LOCK TABLE m_savings_account_transaction, m_savings_account_daily_balance IN SHARE ROW EXCLUSIVE MODE NOWAIT;

UPDATE m_savings_account_transaction t
   SET running_balance_derived = d.running_balance
  FROM (SELECT id,
               SUM(CASE WHEN transaction_type_enum IN (1, 3, 8, 21) THEN amount
                        WHEN transaction_type_enum IN (2, 4, 5, 7, 17, 18, 20, 24, 25, 26, 27, 28, 29) THEN -amount
                        ELSE 0 END)
                   OVER (PARTITION BY savings_account_id
                         ORDER BY transaction_date, created_on_utc NULLS LAST, id
                         ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS running_balance
          FROM m_savings_account_transaction
         WHERE is_reversed = false
           AND is_reversal = false) d
 WHERE t.id = d.id
   AND t.running_balance_derived IS DISTINCT FROM d.running_balance;

DELETE FROM m_savings_account_daily_balance s
 WHERE NOT EXISTS (SELECT 1
                     FROM m_savings_account_transaction t
                    WHERE t.savings_account_id = s.savings_account_id
                      AND t.transaction_date = s.balance_date
                      AND t.is_reversed = false
                      AND t.is_reversal = false);

INSERT INTO m_savings_account_daily_balance (savings_account_id, balance_date, end_of_day_balance)
SELECT DISTINCT ON (savings_account_id, transaction_date)
       savings_account_id, transaction_date, running_balance_derived
  FROM m_savings_account_transaction
 WHERE is_reversed = false
   AND is_reversal = false
 ORDER BY savings_account_id, transaction_date, created_on_utc DESC NULLS FIRST, id DESC
ON CONFLICT (savings_account_id, balance_date)
DO UPDATE SET end_of_day_balance = EXCLUDED.end_of_day_balance
 WHERE m_savings_account_daily_balance.end_of_day_balance IS DISTINCT FROM EXCLUDED.end_of_day_balance;
