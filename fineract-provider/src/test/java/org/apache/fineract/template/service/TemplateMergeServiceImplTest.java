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
package org.apache.fineract.template.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.fineract.template.data.TemplateData;
import org.apache.fineract.template.data.TemplateMapperData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TemplateMergeServiceImplTest {

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final TemplateMergeServiceImpl service = new TemplateMergeServiceImpl();

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void mergesTheTemplateWithTheGivenScopes() {
        final Map<String, Object> scopes = new HashMap<>();
        final Map<String, Object> client = new HashMap<>();
        client.put("displayName", "Jane");
        scopes.put("client", client);

        assertEquals("Dear Jane", service.compile(template("Dear {{client.displayName}}", List.of()), scopes));
    }

    @Test
    void neverFetchesMapperUrls() {
        final List<TemplateMapperData> mappers = List.of(
                mapper("client", "http://127.0.0.1:" + server.getAddress().getPort() + "/clients/1"),
                mapper("metadata", "http://169.254.169.254/latest/meta-data"), mapper("loan", "loans/{{loanId}}"));
        final Map<String, Object> scopes = new HashMap<>();
        scopes.put("loanId", 7);

        final String result = service.compile(template("[{{client.displayName}}]", mappers), scopes);

        assertEquals("[]", result);
        assertEquals(0, requests.get(), "template merge must not make outbound HTTP requests");
        assertTrue(!scopes.containsKey("client") && !scopes.containsKey("metadata") && !scopes.containsKey("loan"));
    }

    private static TemplateMapperData mapper(final String key, final String value) {
        return TemplateMapperData.builder().mapperorder(0).mapperkey(key).mappervalue(value).build();
    }

    private static TemplateData template(final String text, final List<TemplateMapperData> mappers) {
        return TemplateData.builder().name("t").text(text).mappers(mappers).build();
    }
}
