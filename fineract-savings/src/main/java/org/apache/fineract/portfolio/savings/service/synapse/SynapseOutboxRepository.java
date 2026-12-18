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

import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.logging.SafeLogger;
import org.apache.fineract.portfolio.savings.data.synapse.OutboxEntry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * Task-type agnostic JDBC repository for the {@code synapse_outbox} table.
 */
public class SynapseOutboxRepository {

    private static final SafeLogger log = SafeLogger.getLogger(SynapseOutboxRepository.class);

    /** Source of retry jitter; thread-safe, and the analysers' required random source (CWE-331). */
    private static final SecureRandom JITTER_RANDOM = new SecureRandom();

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    private static final String INSERT_SQL = "INSERT INTO synapse_outbox "
            + "(trace_id, batch_id, task_type, account_id, office_id, payload, status, attempts, max_attempts, created_at, dedup_key) "
            + "VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)";

    // Only an unsent row is superseded: one already dispatched or sent stays, and Synapse dedups what reaches it twice.
    private static final String SUPERSEDE_SQL = "UPDATE synapse_outbox SET status = 'SUPERSEDED', completed_at = ?, error_detail = ? "
            + "WHERE task_type = ? AND account_id = ? AND dedup_key = ? AND status = 'PENDING'";

    private static final String CANCEL_DEAD_SQL = "UPDATE synapse_outbox SET status = 'CANCELLED', completed_at = ?, error_detail = ? "
            + "WHERE id = ? AND status = 'DEAD'";

    private static final String CANCEL_DEAD_BEFORE_SQL = "UPDATE synapse_outbox SET status = 'CANCELLED', completed_at = ?, "
            + "error_detail = ? WHERE task_type = ? AND status = 'DEAD' AND created_at < ?";

    // AB-401: an entry waits while an earlier one for its account is pending or in flight, so concurrent drains and
    // retries keep each account in order. A DEAD interest entry holds the rest until an operator retries it.
    private static final String CLAIM_SQL = "UPDATE synapse_outbox SET status = 'DISPATCHED', "
            + "dispatched_at = ?, attempts = attempts + 1 " + "WHERE id IN (" + "  SELECT o.id FROM synapse_outbox o "
            + "  WHERE o.status = 'PENDING' AND o.task_type = ? AND o.attempts < o.max_attempts "
            + "  AND (o.next_attempt_at IS NULL OR o.next_attempt_at <= ?) "
            + "  AND NOT EXISTS (SELECT 1 FROM synapse_outbox e WHERE e.account_id = o.account_id AND e.task_type = o.task_type "
            + "    AND e.id < o.id AND (e.status IN ('PENDING', 'DISPATCHED') OR (e.status = 'DEAD' AND e.task_type = 'INTEREST_POSTING'))) "
            + "  ORDER BY o.id LIMIT ? FOR UPDATE OF o SKIP LOCKED"
            + ") RETURNING id, trace_id, batch_id, task_type, account_id, office_id, "
            + "payload, status, attempts, max_attempts, error_detail, created_at, dispatched_at, completed_at, next_attempt_at, dedup_key";

    private static final String MARK_SENT_SQL = "UPDATE synapse_outbox SET status = 'SENT', completed_at = ? WHERE id IN (%s)";

    private static final String MARK_FAILED_SQL = "UPDATE synapse_outbox SET status = ?, error_detail = ?, next_attempt_at = ? "
            + "WHERE id = ?";

    private static final String RESET_TO_PENDING_SQL = "UPDATE synapse_outbox SET status = 'PENDING', dispatched_at = NULL, "
            + "attempts = GREATEST(attempts - 1, 0) WHERE id IN (%s)";

    private static final String RETRY_DEAD_SQL = "UPDATE synapse_outbox SET status = 'PENDING', attempts = 0, "
            + "next_attempt_at = NULL WHERE id = ? AND status = 'DEAD'";

    private static final String RECLAIM_STALE_DISPATCHED_SQL = "UPDATE synapse_outbox SET status = 'PENDING', dispatched_at = NULL "
            + "WHERE status = 'DISPATCHED' AND dispatched_at < ?";

    private static final String PURGE_SQL = "DELETE FROM synapse_outbox WHERE status = 'SENT' AND completed_at < ?";

    private static final String STATS_SQL = "SELECT task_type, status, COUNT(*) as cnt FROM synapse_outbox GROUP BY task_type, status";

    private static final OutboxEntryRowMapper ROW_MAPPER = new OutboxEntryRowMapper();

    public SynapseOutboxRepository(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public SynapseOutboxRepository(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, Clock.systemUTC());
    }

    /**
     * Batch-insert outbox entries within the current transaction. An entry with a dedup key first supersedes any unsent
     * entry of its account carrying the same key, so a posting run that starts before the previous one was delivered
     * replaces that run's instructions rather than queueing them twice.
     *
     * @return the number of earlier entries superseded
     */
    public int insertBatch(String taskType, String batchId, List<OutboxEntry> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        Instant now = clock.instant();
        int superseded = supersede(taskType, entries, now);
        jdbcTemplate.batchUpdate(INSERT_SQL, entries, entries.size(), (PreparedStatement ps, OutboxEntry e) -> {
            ps.setString(1, e.getTraceId());
            ps.setString(2, batchId);
            ps.setString(3, taskType);
            ps.setLong(4, e.getAccountId());
            ps.setObject(5, e.getOfficeId());
            ps.setString(6, e.getPayload());
            ps.setInt(7, e.getMaxAttempts());
            ps.setTimestamp(8, Timestamp.from(now));
            ps.setString(9, e.getDedupKey());
        });
        log.debug("Inserted {} outbox entries for taskType={} batchId={} (superseded {})", entries.size(), taskType, batchId, superseded);
        return superseded;
    }

    private int supersede(String taskType, List<OutboxEntry> entries, Instant now) {
        List<OutboxEntry> keyed = entries.stream().filter(e -> e.getDedupKey() != null).toList();
        if (keyed.isEmpty()) {
            return 0;
        }
        int[][] counts = jdbcTemplate.batchUpdate(SUPERSEDE_SQL, keyed, keyed.size(), (PreparedStatement ps, OutboxEntry e) -> {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setString(2, "SUPERSEDED by traceId=" + e.getTraceId());
            ps.setString(3, taskType);
            ps.setLong(4, e.getAccountId());
            ps.setString(5, e.getDedupKey());
        });
        int superseded = 0;
        for (int[] batch : counts) {
            for (int c : batch) {
                superseded += Math.max(c, 0);
            }
        }
        if (superseded > 0) {
            log.info("Superseded {} unsent {} outbox entries with this run's instructions", superseded, taskType);
        }
        return superseded;
    }

    /**
     * Cancel one DEAD entry with an operator's reason. Cancelled entries no longer hold their account's queue.
     *
     * @return 1 when cancelled, 0 when the entry does not exist or is not DEAD
     */
    public int cancelDeadEntry(Long id, String cancelledBy, String reason) {
        int updated = jdbcTemplate.update(CANCEL_DEAD_SQL, Timestamp.from(clock.instant()), cancelNote(cancelledBy, reason), id);
        if (updated > 0) {
            log.warn("Cancelled DEAD outbox entry id={} by {}: {}", id, cancelledBy, reason);
        }
        return updated;
    }

    /** Cancel every DEAD entry of one task type created before {@code createdBefore}; returns how many. */
    public int cancelDeadEntriesBefore(String taskType, Instant createdBefore, String cancelledBy, String reason) {
        int updated = jdbcTemplate.update(CANCEL_DEAD_BEFORE_SQL, Timestamp.from(clock.instant()), cancelNote(cancelledBy, reason),
                taskType, Timestamp.from(createdBefore));
        log.warn("Cancelled {} DEAD {} outbox entries created before {} by {}: {}", updated, taskType, createdBefore, cancelledBy, reason);
        return updated;
    }

    private static String cancelNote(String cancelledBy, String reason) {
        return truncateNote("CANCELLED by " + cancelledBy + ": " + reason);
    }

    private static String truncateNote(String note) {
        return note.length() <= 1000 ? note : note.substring(0, 1000);
    }

    /**
     * Claim up to {@code limit} PENDING rows for the given task type. Uses {@code FOR UPDATE SKIP LOCKED} to avoid
     * contention. Claimed rows are atomically moved to DISPATCHED status.
     *
     * @return the claimed entries (status = DISPATCHED)
     */
    public List<OutboxEntry> claimPending(String taskType, int limit) {
        Timestamp now = Timestamp.from(clock.instant());
        List<OutboxEntry> entries = jdbcTemplate.query(CLAIM_SQL, ROW_MAPPER, now, taskType, now, limit);
        if (!entries.isEmpty()) {
            log.debug("Claimed {} outbox entries for taskType={}", entries.size(), taskType);
        }
        return entries;
    }

    /**
     * Mark the given rows as SENT with completion timestamp.
     */
    public void markSent(List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String sql = String.format(MARK_SENT_SQL, placeholders);
        Object[] params = new Object[ids.size() + 1];
        params[0] = Timestamp.from(clock.instant());
        for (int i = 0; i < ids.size(); i++) {
            params[i + 1] = ids.get(i);
        }
        jdbcTemplate.update(sql, params);
        log.debug("Marked {} outbox entries as SENT", ids.size());
    }

    private static final double BACKOFF_BASE_MINUTES = 1.0;
    private static final double BACKOFF_MULTIPLIER = 1.5;
    private static final double BACKOFF_MAX_MINUTES = 15.0;
    private static final double JITTER_FACTOR = 0.2;
    private static final Duration RETRY_DEADLINE = Duration.ofHours(24);

    /**
     * Mark a single row as FAILED (or DEAD if max attempts or retry deadline reached). Applies exponential backoff with
     * ±20% jitter for the next retry attempt.
     *
     * @return true when the row went DEAD, i.e. it will not be retried automatically
     */
    public boolean markFailed(Long id, String errorDetail, int currentAttempts, int maxAttempts, Instant createdAt) {
        // currentAttempts comes from claimPending, whose CLAIM_SQL has already counted this attempt.
        boolean isDead = currentAttempts >= maxAttempts || clock.instant().isAfter(createdAt.plus(RETRY_DEADLINE));
        Timestamp nextAttempt = null;

        if (!isDead) {
            double delayMinutes = calculateBackoffMinutes(currentAttempts);
            nextAttempt = Timestamp.from(clock.instant().plusSeconds((long) (delayMinutes * 60)));
        }

        // AB-401: persist the deadline verdict too, else an expired entry stays PENDING with no backoff and is retried
        // every run.
        jdbcTemplate.update(MARK_FAILED_SQL, isDead ? "DEAD" : "PENDING", errorDetail, nextAttempt, id);
        log.debug("Marked outbox entry id={} as FAILED/DEAD (nextAttempt={})", id, nextAttempt);
        return isDead;
    }

    /**
     * Calculate the backoff delay in minutes for the given attempt number. Uses exponential backoff with ±20% jitter,
     * capped at {@link #BACKOFF_MAX_MINUTES}.
     */
    double calculateBackoffMinutes(int currentAttempts) {
        double delayMinutes = BACKOFF_BASE_MINUTES * Math.pow(BACKOFF_MULTIPLIER, currentAttempts);
        delayMinutes = Math.min(delayMinutes, BACKOFF_MAX_MINUTES);
        double jitter = 1.0 + JITTER_RANDOM.nextDouble(-JITTER_FACTOR, JITTER_FACTOR);
        return delayMinutes * jitter;
    }

    /** Entries of one task type created at or after {@code since}, counted by status: a posting run's own entries. */
    public Map<String, Long> countByStatusSince(String taskType, Instant since) {
        return jdbcTemplate
                .query("SELECT status, COUNT(*) AS cnt FROM synapse_outbox WHERE task_type = ? AND created_at >= ? GROUP BY status", rs -> {
                    Map<String, Long> counts = new HashMap<>();
                    while (rs.next()) {
                        counts.put(rs.getString("status"), rs.getLong("cnt"));
                    }
                    return counts;
                }, taskType, Timestamp.from(since));
    }

    /** DEAD entries of one task type, whatever their age. */
    public long countDead(String taskType) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM synapse_outbox WHERE task_type = ? AND status = 'DEAD'", Long.class,
                taskType);
        return count == null ? 0 : count;
    }

    /** Accounts holding a DEAD entry of one task type, oldest entry first, at most {@code limit}. */
    public List<Long> findDeadAccountIds(String taskType, int limit) {
        return jdbcTemplate.queryForList("SELECT account_id FROM synapse_outbox WHERE task_type = ? AND status = 'DEAD'"
                + " GROUP BY account_id ORDER BY MIN(id) LIMIT ?", Long.class, taskType, limit);
    }

    /**
     * Returns outbox entry counts grouped by task type and status.
     *
     * @return a map of task_type → (status → count)
     */
    public Map<String, Map<String, Long>> getOutboxStats() {
        return jdbcTemplate.query(STATS_SQL, rs -> {
            Map<String, Map<String, Long>> stats = new HashMap<>();
            while (rs.next()) {
                String taskType = rs.getString("task_type");
                String status = rs.getString("status");
                long count = rs.getLong("cnt");
                stats.computeIfAbsent(taskType, k -> new HashMap<>()).put(status, count);
            }
            return stats;
        });
    }

    /**
     * Reset rows back to PENDING without penalising the attempt count. Used when the circuit breaker is open — the
     * entries themselves did not fail.
     */
    public void resetToPending(List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String sql = String.format(RESET_TO_PENDING_SQL, placeholders);
        Object[] params = ids.toArray();
        jdbcTemplate.update(sql, params);
        log.debug("Reset {} outbox entries to PENDING (circuit breaker open)", ids.size());
    }

    /**
     * Reset a DEAD outbox entry back to PENDING for manual retry.
     *
     * @param id
     *            the outbox entry id
     * @return the number of rows updated (1 if reset, 0 if not found or not DEAD)
     */
    public int retryDeadEntry(Long id) {
        int updated = jdbcTemplate.update(RETRY_DEAD_SQL, id);
        if (updated > 0) {
            log.debug("Reset DEAD outbox entry id={} to PENDING for retry", id);
        } else {
            log.warn("No DEAD outbox entry found with id={}", id);
        }
        return updated;
    }

    /**
     * Reclaim rows stuck in DISPATCHED status for longer than the given threshold. This handles entries left behind by
     * crashed or interrupted runs. Safe because Synapse enforces trace_id idempotency.
     *
     * @param staleMinutes
     *            entries dispatched more than this many minutes ago are reclaimed
     * @return the number of reclaimed rows
     */
    public int reclaimStaleDispatched(int staleMinutes) {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(staleMinutes, ChronoUnit.MINUTES));
        int reclaimed = jdbcTemplate.update(RECLAIM_STALE_DISPATCHED_SQL, cutoff);
        if (reclaimed > 0) {
            log.info("Reclaimed {} stale DISPATCHED outbox entries older than {} minutes", reclaimed, staleMinutes);
        }
        return reclaimed;
    }

    /**
     * Delete SENT outbox entries older than the given retention period.
     *
     * @param retentionDays
     *            number of days to retain completed entries
     * @return the number of deleted rows
     */
    public int purgeOldSentEntries(int retentionDays) {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(retentionDays, ChronoUnit.DAYS));
        int deleted = jdbcTemplate.update(PURGE_SQL, cutoff);
        log.info("Purged {} SENT outbox entries older than {} days (cutoff={})", deleted, retentionDays, cutoff);
        return deleted;
    }

    private static final class OutboxEntryRowMapper implements RowMapper<OutboxEntry> {

        @Override
        public OutboxEntry mapRow(ResultSet rs, int rowNum) throws SQLException {
            return OutboxEntry.builder().id(rs.getLong("id")).traceId(rs.getString("trace_id")).batchId(rs.getString("batch_id"))
                    .taskType(rs.getString("task_type")).accountId(rs.getLong("account_id")).officeId(readNullableLong(rs, "office_id"))
                    .payload(rs.getString("payload")).status(rs.getString("status")).attempts(rs.getInt("attempts"))
                    .maxAttempts(rs.getInt("max_attempts")).errorDetail(rs.getString("error_detail"))
                    .createdAt(toInstant(rs.getTimestamp("created_at"))).dispatchedAt(toInstant(rs.getTimestamp("dispatched_at")))
                    .completedAt(toInstant(rs.getTimestamp("completed_at"))).nextAttemptAt(toInstant(rs.getTimestamp("next_attempt_at")))
                    .dedupKey(rs.getString("dedup_key")).build();
        }

        private static Instant toInstant(Timestamp ts) {
            return ts != null ? ts.toInstant() : null;
        }

        private static Long readNullableLong(ResultSet rs, String column) throws SQLException {
            long value = rs.getLong(column);
            return rs.wasNull() ? null : value;
        }
    }
}
