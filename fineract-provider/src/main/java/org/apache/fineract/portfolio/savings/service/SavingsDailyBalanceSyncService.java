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
package org.apache.fineract.portfolio.savings.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.portfolio.savings.domain.SavingsDailyBalanceSyncRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrator for the savings daily-balance sync subsystem (§4.2 of the optimization plan).
 *
 * <p>
 * {@link #syncNow()} is the single public entry point. It:
 * <ol>
 * <li>Acquires a {@code FOR UPDATE} lock on the singleton watermark row (serializes concurrent runs),</li>
 * <li>Runs Pass 1 from {@link #SCAN_OVERLAP} behind the watermark up to "now" minus a short pullback, in fixed-size
 * hourly windows (bounds WAL bursts on backfill / large gaps), recording the touched {@code (account, date)}
 * pairs,</li>
 * <li>Advances the watermark to that upper bound and commits,</li>
 * <li>Runs Pass 2 (drain the recorded pairs) in bounded batches, each in its own transaction.</li>
 * </ol>
 *
 * <p>
 * Idempotent and safe to invoke from the hourly job, the interest tasklet, and tests.
 *
 * <p>
 * <b>Race note:</b> a writer stamps {@code last_modified_on_utc} at flush and becomes visible at commit, so a scan can
 * pass a row before it is committed. The scan overlap re-records the last {@link #SCAN_OVERLAP} on every run, which
 * covers any writer transaction shorter than that. Writers that re-stamp many rows outside a full recalculation
 * (Synapse replays and their reversals, back-dated reference-leg re-chains) also queue their dates themselves, inside
 * their own transaction, so they do not depend on the scan at all.
 */
@Service
@Slf4j
public class SavingsDailyBalanceSyncService {

    private static final int MAX_WINDOW_HOURS = 1;

    /**
     * Dates re-derived per drain statement. Each batch is its own transaction, so a run after the nightly accrual job,
     * which touches a date on every interest-bearing account, proceeds in bounded steps instead of one long statement.
     */
    static final int DRAIN_BATCH_SIZE = 5_000;

    private final SavingsDailyBalanceSyncRepository repo;
    private final TransactionTemplate transactionTemplate;

    public SavingsDailyBalanceSyncService(final SavingsDailyBalanceSyncRepository repo,
            final PlatformTransactionManager transactionManager) {
        this.repo = repo;
        // Own transactions, whatever the caller has open: the watermark lock is released as soon as the touched dates
        // are recorded, and each drain batch commits by itself.
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Bounded result of a single {@link #syncNow()} invocation. Used by the tasklet for log lines / metrics.
     */
    public record SyncResult(int upserted, int drained, OffsetDateTime from, OffsetDateTime to) {
    }

    /**
     * Pullback applied to {@code upTo} to guard against the JPA-auditing race: a writer transaction sets
     * {@code last_modified_on_utc} at flush time but the row only becomes visible at commit time. Without a pullback, a
     * row whose {@code last_modified_on_utc} is set just before our scan but committed just after would be missed
     * forever. 100ms is short enough that backdate/reversal cascades — which take at least one HTTP round-trip plus a
     * scheduler poll cycle to land before the next SA_DSYNC — are always picked up; long enough to cover normal
     * Postgres commit latency.
     */
    private static final int UP_TO_PULLBACK_MILLIS = 100;

    /**
     * How far behind the watermark each scan starts. The pullback above only covers commit latency; a writer
     * transaction that runs longer (a back-dated recalculation persisting many rows, the accrual job) stamps
     * {@code last_modified_on_utc} at flush and becomes visible at commit, possibly after a scan has advanced the
     * watermark past those stamps. Re-scanning the last 15 minutes catches any writer shorter than that; recording is
     * {@code ON CONFLICT DO NOTHING}, so the overlap only re-records pairs. Writers this does not bound (longer
     * transactions) must queue their dates themselves with {@code enqueueDirty}/{@code enqueueDirtyFrom}, as the
     * Synapse replays and back-dated reference re-chains do. The watermark itself still only moves forward.
     */
    static final Duration SCAN_OVERLAP = Duration.ofMinutes(15);

    /**
     * Records the dates touched since the watermark and advances it, then drains the recorded dates in batches. The
     * recorded dates are durable, so advancing the watermark first is safe: a drain that fails leaves its dates in the
     * dirty table for the next run.
     */
    public SyncResult syncNow() {
        final SyncResult recorded = this.transactionTemplate.execute(status -> recordTouchedDates());
        int drained = 0;
        int batch;
        do {
            final Integer drainedInBatch = this.transactionTemplate.execute(status -> this.repo.drainDirty(DRAIN_BATCH_SIZE));
            batch = drainedInBatch == null ? 0 : drainedInBatch;
            drained += batch;
        } while (batch >= DRAIN_BATCH_SIZE);
        return new SyncResult(recorded.upserted(), drained, recorded.from(), recorded.to());
    }

    private SyncResult recordTouchedDates() {
        OffsetDateTime watermark = repo.readAndLockWatermark();
        OffsetDateTime upTo = OffsetDateTime.now(ZoneOffset.UTC).minusNanos(UP_TO_PULLBACK_MILLIS * 1_000_000L);

        if (!watermark.isBefore(upTo)) {
            // Edge case: clock skew across replicas pushed watermark past now(). The caller still drains, in case a
            // reversal landed since the previous run, but nothing is recorded and the watermark stays (advancing it
            // would be non-monotonic).
            return new SyncResult(0, 0, watermark, upTo);
        }

        int recorded = 0;
        OffsetDateTime cursor = watermark.minus(SCAN_OVERLAP);
        while (cursor.plusHours(MAX_WINDOW_HOURS).isBefore(upTo)) {
            OffsetDateTime windowEnd = cursor.plusHours(MAX_WINDOW_HOURS);
            recorded += repo.syncFromTransactions(cursor, windowEnd);
            cursor = windowEnd;
        }
        recorded += repo.syncFromTransactions(cursor, upTo);

        repo.advanceWatermark(upTo);
        return new SyncResult(recorded, 0, watermark, upTo);
    }
}
