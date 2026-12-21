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

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Repository for the savings daily-balance sync subsystem.
 *
 * <p>
 * Backs the hourly batch that derives {@code m_savings_account_daily_balance} rows from
 * {@code m_savings_account_transaction.running_balance_derived}. All timestamps are {@link OffsetDateTime} (UTC) to
 * match the {@code last_modified_on_utc} column on auditable entities.
 * </p>
 */
public interface SavingsDailyBalanceSyncRepository {

    /**
     * Reads and locks the singleton watermark row in {@code m_savings_daily_balance_sync_state}.
     * <p>
     * Uses {@code SELECT ... FOR UPDATE} so concurrent batch runs serialize cleanly. The lock is released on
     * transaction commit.
     * </p>
     *
     * @return the current watermark
     */
    OffsetDateTime readAndLockWatermark();

    /**
     * Advance the watermark to {@code newValue}. Must be called within the same transaction as
     * {@link #readAndLockWatermark()}.
     */
    void advanceWatermark(OffsetDateTime newValue);

    /**
     * Pass 1: record every {@code (account, date)} that had a transaction modified after {@code watermark} and up to
     * {@code upTo}, standing or reversed, in {@code m_savings_daily_balance_dirty}. Nothing is copied here; the drain
     * re-derives each recorded date from the rows that still stand.
     *
     * @param watermark
     *            exclusive lower bound on {@code last_modified_on_utc}
     * @param upTo
     *            inclusive upper bound on {@code last_modified_on_utc}
     * @return number of {@code (account, date)} pairs newly recorded
     */
    int syncFromTransactions(OffsetDateTime watermark, OffsetDateTime upTo);

    /**
     * Pass 2a: enqueue an {@code (account, date)} pair into {@code m_savings_daily_balance_dirty}. Idempotent — uses
     * {@code ON CONFLICT DO NOTHING}.
     */
    void enqueueDirty(Long savingsAccountId, LocalDate balanceDate);

    /**
     * Enqueue {@code fromDate} and every later date with a standing transaction on the account: the dates whose
     * end-of-day balance a back-dated posting, reversal or re-chain from {@code fromDate} changes. Call it inside the
     * writer's transaction. {@code fromDate} itself is always queued, so a date the change emptied loses its row.
     *
     * <p>
     * A pair that is already queued is updated, not skipped, so the writer holds its lock until it commits and a drain
     * running meanwhile ({@code FOR UPDATE SKIP LOCKED}) leaves it alone instead of re-deriving it from rows the writer
     * has not committed yet.
     */
    void enqueueDirtyFrom(Long savingsAccountId, LocalDate fromDate);

    /**
     * Pass 2b: drain one batch of the dirty set. For each recorded {@code (account, date)}: DELETE the snapshot row if
     * no standing transaction remains on that date; otherwise UPSERT it from the last standing transaction's
     * {@code running_balance_derived}. One statement, which consumes exactly the rows it processes, so a pair enqueued
     * concurrently is left for a later batch instead of being discarded.
     *
     * @param batchSize
     *            the most dirty rows to drain in this call
     * @return number of dirty rows drained; fewer than {@code batchSize} means the set is empty
     */
    int drainDirty(int batchSize);
}
