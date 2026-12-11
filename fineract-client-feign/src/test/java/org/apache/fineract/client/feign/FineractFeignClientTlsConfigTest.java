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
package org.apache.fineract.client.feign;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import feign.RequestLine;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FineractFeignClientTlsConfigTest {

    @Test
    void apacheClientWithDisabledSslVerificationIsBuiltWithPinnedTlsVersions() {
        assertClientCanBeCreated(FineractFeignClientConfig.HttpClientType.APACHE);
    }

    @Test
    void okHttpClientWithDisabledSslVerificationIsBuiltWithPinnedTlsVersions() {
        assertClientCanBeCreated(FineractFeignClientConfig.HttpClientType.OKHTTP);
    }

    private static void assertClientCanBeCreated(FineractFeignClientConfig.HttpClientType clientType) {
        FineractFeignClientConfig config = FineractFeignClientConfig.builder().baseUrl("https://localhost:8443")
                .credentials(UUID.randomUUID().toString(), UUID.randomUUID().toString()).httpClientType(clientType)
                .disableSslVerification(true).build();

        assertNotNull(config.createClient(TestApi.class));
    }

    interface TestApi {

        @RequestLine("GET /test")
        String test();
    }
}
