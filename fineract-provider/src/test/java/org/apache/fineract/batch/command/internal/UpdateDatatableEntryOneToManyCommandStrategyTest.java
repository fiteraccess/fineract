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
package org.apache.fineract.batch.command.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.core.UriInfo;
import java.security.SecureRandom;
import org.apache.fineract.batch.domain.BatchRequest;
import org.apache.fineract.batch.domain.BatchResponse;
import org.apache.fineract.infrastructure.dataqueries.api.DatatablesApiResource;
import org.apache.http.HttpStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Test class for {@link UpdateDatatableEntryOneToManyCommandStrategy}.
 */
public class UpdateDatatableEntryOneToManyCommandStrategyTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static String randomString(int length, String chars) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * Test {@link UpdateDatatableEntryOneToManyCommandStrategy#execute} happy path scenario.
     */
    @Test
    public void testExecuteSuccessScenario() {
        // given
        final TestContext testContext = new TestContext();

        final Long loanId = RANDOM.nextLong(1_000L, 10_000L);
        final Long datatableEntryId = RANDOM.nextLong(100L, 1_000L);
        final String datatableName = randomString(10, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz");
        final BatchRequest request = getBatchRequest(datatableName, loanId, datatableEntryId);
        final String responseBody = "{\"resourceId\":193}";

        given(testContext.datatablesApiResource.updateDatatableEntryOneToMany(eq(datatableName), eq(loanId), eq(datatableEntryId),
                eq(request.getBody()))).willReturn(responseBody);

        // when
        final BatchResponse response = testContext.subjectToTest.execute(request, testContext.uriInfo);

        // then
        assertEquals(HttpStatus.SC_OK, response.getStatusCode());
        assertEquals(request.getRequestId(), response.getRequestId());
        assertEquals(request.getHeaders(), response.getHeaders());
        assertEquals(responseBody, response.getBody());
    }

    /**
     * Creates and returns a create datatable entry request with the given loan id.
     *
     * @param datatableName
     *            the name of the datatable
     * @param loanId
     *            the loan id
     * @param datatableEntryId
     *            the datatable entry id
     * @return BatchRequest
     */
    private BatchRequest getBatchRequest(final String datatableName, final Long loanId, final Long datatableEntryId) {

        final BatchRequest br = new BatchRequest();
        String relativeUrl = String.format("datatables/%s/%s/%s", datatableName, loanId, datatableEntryId);

        br.setRequestId(RANDOM.nextLong(10_000L, 100_000L));
        br.setRelativeUrl(relativeUrl);
        br.setMethod(HttpMethod.PUT);
        br.setBody("{\"locale\":\"en\",\"dateFormat\":\"dd MMMM yyyy\",\"enabled\":true,\"amount\":500.10}");

        return br;
    }

    /**
     * Private test context class used since testng runs in parallel to avoid state between tests
     */
    private static class TestContext {

        @Mock
        private UriInfo uriInfo;

        @Mock
        private DatatablesApiResource datatablesApiResource;

        private final UpdateDatatableEntryOneToManyCommandStrategy subjectToTest;

        TestContext() {
            MockitoAnnotations.openMocks(this);
            subjectToTest = new UpdateDatatableEntryOneToManyCommandStrategy(datatablesApiResource);
        }
    }
}
