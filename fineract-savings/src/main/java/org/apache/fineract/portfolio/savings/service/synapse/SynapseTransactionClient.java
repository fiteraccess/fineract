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

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.LocalDate;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.logging.SafeLogger;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseBatchPostingResponse;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseBusinessDateRequest;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseBusinessDateResponse;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseDormancyStatusInstruction;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseDormancyStatusResponse;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseEodCalendar;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseFinancialYearClose;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseFinancialYearCloseRequest;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseInterestPostingBatch;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseMirrorRun;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseMirrorRunRequest;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseReplayStatus;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseZeroCheck;
import org.apache.fineract.portfolio.savings.data.synapse.SynapseZeroCheckRequest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

public class SynapseTransactionClient {

    private static final SafeLogger log = SafeLogger.getLogger(SynapseTransactionClient.class);

    private static final String BATCH_ENDPOINT_PATH = "/api/v1/proxy/savings/interest-postings:batch";
    private static final String DORMANCY_ENDPOINT_PATH = "/api/v1/proxy/savings/dormancy-statuses";
    private static final String MONTHLY_STATEMENT_PLAN_PATH = "/api/v1/proxy/statements/monthly:plan";
    private static final String EOD_BUSINESS_DATE_PATH = "/api/v1/proxy/eod/business-date";
    private static final String EOD_REPLAY_STATUS_PATH = "/api/v1/proxy/eod/replay-status";
    private static final String EOD_MIRROR_RUNS_PATH = "/api/v1/proxy/eod/mirror-runs";
    private static final String EOD_ZERO_CHECKS_PATH = "/api/v1/proxy/eod/zero-checks";
    private static final String EOD_CALENDAR_PATH = "/api/v1/proxy/eod/calendar";
    private static final String EOD_FINANCIAL_YEARS_PATH = "/api/v1/proxy/eod/financial-years";
    private static final String TENANT_HEADER = "Fineract-Platform-TenantId";

    private final RestTemplate restTemplate;
    private final String postUrl;
    private final String dormancyUrl;
    private final String monthlyStatementPlanUrl;
    private final String eodBusinessDateUrl;
    private final String eodReplayStatusUrl;
    private final String eodMirrorRunsUrl;
    private final String eodZeroChecksUrl;
    private final String eodCalendarUrl;
    private final String eodFinancialYearsUrl;
    private final String apiKey;

    @SuppressFBWarnings(value = "CT_CONSTRUCTOR_THROW")
    public SynapseTransactionClient(RestTemplate restTemplate, String baseUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "fineract.synapse.api-key (FINERACT_SYNAPSE_API_KEY) must be set when fineract.synapse.enabled=true");
        }
        this.restTemplate = restTemplate;
        this.postUrl = baseUrl + BATCH_ENDPOINT_PATH;
        this.dormancyUrl = baseUrl + DORMANCY_ENDPOINT_PATH;
        this.monthlyStatementPlanUrl = baseUrl + MONTHLY_STATEMENT_PLAN_PATH;
        this.eodBusinessDateUrl = baseUrl + EOD_BUSINESS_DATE_PATH;
        this.eodReplayStatusUrl = baseUrl + EOD_REPLAY_STATUS_PATH;
        this.eodMirrorRunsUrl = baseUrl + EOD_MIRROR_RUNS_PATH;
        this.eodZeroChecksUrl = baseUrl + EOD_ZERO_CHECKS_PATH;
        this.eodCalendarUrl = baseUrl + EOD_CALENDAR_PATH;
        this.eodFinancialYearsUrl = baseUrl + EOD_FINANCIAL_YEARS_PATH;
        this.apiKey = apiKey;
    }

    public SynapseBatchPostingResponse postBatch(SynapseInterestPostingBatch batch) {
        log.debug("Posting batch {} with {} instructions to {}", batch.getBatchId(), batch.getTotalCount(), postUrl);
        SynapseBatchPostingResponse body;
        try {
            body = post(postUrl, batch, SynapseBatchPostingResponse.class);
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException("Synapse posting failed with HTTP " + e.getStatusCode() + " batchId=" + batch.getBatchId()
                    + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException("Synapse posting failed: connection error to " + postUrl + " batchId=" + batch.getBatchId(),
                    e);
        }
        log.debug("Batch {} response: accepted={}, failed={}", batch.getBatchId(), body != null ? body.getAccepted() : "null",
                body != null ? body.getFailed() : "null");
        return body;
    }

    public SynapseDormancyStatusResponse postDormancyStatus(SynapseDormancyStatusInstruction instruction) {
        log.debug("Posting dormancy status traceId={} to {}", instruction.getTraceId(), dormancyUrl);
        SynapseDormancyStatusResponse body;
        try {
            body = post(dormancyUrl, instruction, SynapseDormancyStatusResponse.class);
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException("Synapse posting failed with HTTP " + e.getStatusCode() + " traceId="
                    + instruction.getTraceId() + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException(
                    "Synapse posting failed: connection error to " + dormancyUrl + " traceId=" + instruction.getTraceId(), e);
        }
        log.debug("Dormancy status traceId={} response: status={}", instruction.getTraceId(), body != null ? body.getStatus() : "null");
        return body;
    }

    /**
     * Asks Synapse to enqueue the previous month's statement run (AB-358, R-D-24).
     *
     * <p>
     * Sends no period: Synapse derives the month itself so the two services cannot disagree about which month "now"
     * belongs to — this fires at 02:00 on the 1st, close enough to a boundary for two independently-read clocks to land
     * in different months.
     *
     * <p>
     * Returns once the rows exist, well inside the read timeout. Delivery happens afterwards in Synapse's own worker,
     * so a success here means <em>enqueued</em>.
     */
    public SynapseMonthlyStatementPlanResponse postMonthlyStatementPlan() {
        log.debug("Requesting monthly statement plan from {}", monthlyStatementPlanUrl);
        SynapseMonthlyStatementPlanResponse body;
        try {
            body = post(monthlyStatementPlanUrl, null, SynapseMonthlyStatementPlanResponse.class);
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException(
                    "Synapse monthly statement planning failed with HTTP " + e.getStatusCode() + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException("Synapse monthly statement planning failed: connection error to " + monthlyStatementPlanUrl,
                    e);
        }
        return body;
    }

    /**
     * The EOD rollover's push: tells every Synapse pod the business date Fineract has just advanced to. Synapse refuses
     * a date ahead of its own reading of Fineract (409), which surfaces here as a posting exception.
     */
    public SynapseBusinessDateResponse postBusinessDate(LocalDate businessDate, LocalDate previousBusinessDate) {
        log.debug("Pushing business date {} (previous {}) to {}", businessDate, previousBusinessDate, eodBusinessDateUrl);
        try {
            return post(eodBusinessDateUrl, new SynapseBusinessDateRequest(businessDate.toString(), previousBusinessDate.toString()),
                    SynapseBusinessDateResponse.class);
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException("Synapse business-date push failed with HTTP " + e.getStatusCode() + " date=" + businessDate
                    + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException("Synapse business-date push failed: connection error to " + eodBusinessDateUrl, e);
        }
    }

    /** The replay-drain gate's poll: what dated on or before {@code businessDate} has not reached Fineract. */
    public SynapseReplayStatus getReplayStatus(LocalDate businessDate) {
        return get(eodReplayStatusUrl + "?businessDate=" + businessDate, SynapseReplayStatus.class, "replay status");
    }

    /** As {@link #getReplayStatus(LocalDate)}, with the interest rows counted over businessDate..interestThrough. */
    public SynapseReplayStatus getReplayStatus(LocalDate businessDate, LocalDate interestThrough) {
        return get(eodReplayStatusUrl + "?businessDate=" + businessDate + "&interestThrough=" + interestThrough, SynapseReplayStatus.class,
                "replay status");
    }

    /**
     * Starts the GL mirror run of {@code job} for {@code businessDate}, or returns the existing one (a FAILED run is
     * reopened). Synapse answers 409/400 when the day cannot be mirrored; its reason is kept in the message.
     */
    public SynapseMirrorRun startMirrorRun(LocalDate businessDate, String job) {
        return postEod(eodMirrorRunsUrl, new SynapseMirrorRunRequest(businessDate.toString(), job), SynapseMirrorRun.class,
                "mirror-run start date=" + businessDate + " job=" + job);
    }

    public SynapseMirrorRun getMirrorRun(LocalDate businessDate, String job) {
        return get(eodMirrorRunsUrl + "/" + businessDate + "/" + job, SynapseMirrorRun.class, "mirror run");
    }

    /**
     * Computes (or returns the stored CLEAR) zero-balance checks for {@code businessDate}; 409 until every mirror
     * completed.
     */
    public SynapseZeroCheck runZeroCheck(LocalDate businessDate) {
        return postEod(eodZeroChecksUrl, new SynapseZeroCheckRequest(businessDate.toString()), SynapseZeroCheck.class,
                "zero-check date=" + businessDate);
    }

    public SynapseZeroCheck getZeroCheck(LocalDate businessDate) {
        return get(eodZeroChecksUrl + "/" + businessDate, SynapseZeroCheck.class, "zero check");
    }

    /**
     * The financial period and year covering {@code closing} and {@code next}, and what stops a roll into a new year.
     */
    public SynapseEodCalendar getEodCalendar(LocalDate closing, LocalDate next) {
        return get(eodCalendarUrl + "?closing=" + closing + "&next=" + next, SynapseEodCalendar.class, "EOD calendar");
    }

    /**
     * Marks {@code financialCycle} closed by the run that closed {@code closedOn}; a repeat answers the stored date.
     */
    public SynapseFinancialYearClose closeFinancialYear(String financialCycle, LocalDate closedOn) {
        return postEod(eodFinancialYearsUrl + "/" + financialCycle + "/close", new SynapseFinancialYearCloseRequest(closedOn.toString()),
                SynapseFinancialYearClose.class, "financial-year close cycle=" + financialCycle + " closedOn=" + closedOn);
    }

    private <ReqT, ResT> ResT postEod(String url, ReqT body, Class<ResT> responseType, String what) {
        try {
            return post(url, body, responseType);
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException(
                    "Synapse " + what + " failed with HTTP " + e.getStatusCode() + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException("Synapse " + what + " failed: connection error to " + url, e);
        }
    }

    private <ResT> ResT get(String url, Class<ResT> responseType, String what) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, apiKey);
        headers.set(TENANT_HEADER, tenantIdentifier());
        try {
            ResponseEntity<ResT> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), responseType);
            return response.getBody();
        } catch (RestClientResponseException e) {
            throw new SynapsePostingException(
                    "Synapse " + what + " read failed with HTTP " + e.getStatusCode() + ": " + e.getResponseBodyAsString(), e);
        } catch (ResourceAccessException e) {
            throw new SynapsePostingException("Synapse " + what + " read failed: connection error to " + url, e);
        }
    }

    private <ReqT, ResT> ResT post(String url, ReqT body, Class<ResT> responseType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(HttpHeaders.AUTHORIZATION, apiKey);
        headers.set(TENANT_HEADER, tenantIdentifier());
        HttpEntity<ReqT> request = new HttpEntity<>(body, headers);
        ResponseEntity<ResT> response = restTemplate.postForEntity(url, request, responseType);
        return response.getBody();
    }

    /**
     * Synapse rejects any request without a tenant indication, so dispatching without a tenant context would only
     * produce an opaque 400 downstream; fail here with the actual cause instead. The outbox executor propagates the
     * scheduler's tenant context installed by {@code SynapseOutboxTasklet}.
     */
    private static String tenantIdentifier() {
        FineractPlatformTenant tenant = ThreadLocalContextUtil.getTenant();
        if (tenant == null) {
            throw new SynapsePostingException("No tenant context available for Synapse dispatch");
        }
        return tenant.getTenantIdentifier();
    }
}
