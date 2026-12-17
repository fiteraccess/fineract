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

import static org.apache.fineract.client.feign.util.FeignCalls.fail;
import static org.apache.fineract.client.feign.util.FeignCalls.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.fineract.client.feign.util.CallFailedRuntimeException;
import org.apache.fineract.client.models.InterestRateChartCreateRequest;
import org.apache.fineract.client.models.InterestRateChartSlabData;
import org.apache.fineract.client.models.InterestRateChartSlabsDeleteResponse;
import org.apache.fineract.integrationtests.client.FeignIntegrationTest;
import org.apache.fineract.integrationtests.support.TenantJdbcSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Deleting a slab removes it from its chart; orphan removal deletes the slab row and its incentives. The other slabs of
 * the chart stay, and a slab id that does not belong to the chart is still rejected as not found.
 *
 * <p>
 * Slabs are inserted directly: {@code POST /interestratecharts/{chartId}/chartslabs} drops the currency code and fails
 * on the {@code NOT NULL} column, and {@code GET .../chartslabs/{chartSlabId}} queries an undefined alias. Both are
 * separate existing defects, so the test reads slabs through the list endpoint and incentives through JDBC.
 */
public class FeignInterestRateChartSlabDeleteTest extends FeignIntegrationTest {

    private static final int MONTHS = 2;
    private static final int CUSTOMER = 2;
    private static final int AGE = 3;
    private static final int GREATER_THAN = 3;
    private static final int INCENTIVE = 3;

    private final JdbcTemplate jdbc = TenantJdbcSupport.tenantJdbc();
    private final List<Long> createdChartIds = new ArrayList<>();

    @AfterAll
    void cleanupCharts() {
        createdChartIds.forEach(chartId -> ok(() -> fineractClient().interestRateChart().deleteInterestRateChart(chartId)));
        createdChartIds.clear();
    }

    @Test
    void deletingASlabRemovesItAndItsIncentivesButKeepsTheOtherSlabs() {
        final Long chartId = createChart();
        final Long deletedSlabId = createSlab(chartId, 1, 12, 5.0);
        final Long keptSlabId = createSlab(chartId, 13, 24, 6.0);

        assertEquals(1, incentiveCount(deletedSlabId));
        final InterestRateChartSlabsDeleteResponse response = ok(
                () -> fineractClient().interestRateSlabAKAInterestBands().deleteInterestRateChartSlab(chartId, deletedSlabId));

        assertEquals(deletedSlabId, response.getResourceId());
        final List<Long> remainingSlabIds = ok(
                () -> fineractClient().interestRateSlabAKAInterestBands().retrieveAllInterestRateChartSlabs(chartId)).stream()
                .map(InterestRateChartSlabData::getId).toList();
        assertEquals(List.of(keptSlabId), remainingSlabIds, "only the deleted slab is gone");

        assertEquals(0, incentiveCount(deletedSlabId));
        assertEquals(1, incentiveCount(keptSlabId));
    }

    @Test
    void deletingASlabOfAnotherChartIsRejectedAndChangesNothing() {
        final Long chartId = createChart();
        final Long otherChartId = createChart();
        final Long otherChartSlabId = createSlab(otherChartId, 1, 12, 5.0);

        final CallFailedRuntimeException failure = fail(
                () -> fineractClient().interestRateSlabAKAInterestBands().deleteInterestRateChartSlab(chartId, otherChartSlabId));

        assertEquals(404, failure.getStatus(), "a slab is only found through its own chart");
        assertEquals(List.of(otherChartSlabId),
                ok(() -> fineractClient().interestRateSlabAKAInterestBands().retrieveAllInterestRateChartSlabs(otherChartId)).stream()
                        .map(InterestRateChartSlabData::getId).toList());
        assertEquals(1, incentiveCount(otherChartSlabId));
    }

    private Long createChart() {
        final Long chartId = ok(
                () -> fineractClient().interestRateChart()
                        .createInterestRateChart(new InterestRateChartCreateRequest()
                                .name("Slab delete " + UUID.randomUUID().toString().substring(0, 8)).description("CWE-566 regression")
                                .locale("en").dateFormat("dd MMMM yyyy").fromDate("01 January 2026")))
                .getResourceId();
        createdChartIds.add(chartId);
        return chartId;
    }

    private Long createSlab(final Long chartId, final int fromPeriod, final int toPeriod, final double annualInterestRate) {
        Long slabId = jdbc.queryForObject("""
                insert into m_interest_rate_slab
                    (interest_rate_chart_id, period_type_enum, from_period, to_period, annual_interest_rate, currency_code)
                values (?, ?, ?, ?, ?, 'USD') returning id
                """, Long.class, chartId, MONTHS, fromPeriod, toPeriod, annualInterestRate);
        jdbc.update("""
                insert into m_interest_incentives
                    (interest_rate_slab_id, entiry_type, attribute_name, condition_type, attribute_value, incentive_type, amount)
                values (?, ?, ?, ?, '30', ?, 1)
                """, slabId, CUSTOMER, AGE, GREATER_THAN, INCENTIVE);
        return slabId;
    }

    private int incentiveCount(Long slabId) {
        return jdbc.queryForObject("select count(*) from m_interest_incentives where interest_rate_slab_id = ?", Integer.class, slabId);
    }
}
