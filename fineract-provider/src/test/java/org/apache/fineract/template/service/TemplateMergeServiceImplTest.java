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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.net.Authenticator;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import org.apache.fineract.infrastructure.core.config.FineractProperties;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.template.data.TemplateData;
import org.apache.fineract.template.data.TemplateMapperData;
import org.apache.fineract.template.exception.TemplateForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class TemplateMergeServiceImplTest {

    private HttpServer server;
    private final List<String> authorizationHeaders = new ArrayList<>();
    private final FineractProperties properties = new FineractProperties();
    private TemplateMergeServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/client", exchange -> {
            authorizationHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            final byte[] body = "{\"displayName\":\"Jane\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        final FineractProperties.FineractTemplateProperties template = new FineractProperties.FineractTemplateProperties();
        template.setRegexWhitelistEnabled(true);
        template.setRegexWhitelist(List.of("http://127\\.0\\.0\\.1:\\d+/client"));
        properties.setTemplate(template);
        service = new TemplateMergeServiceImpl(properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        SecurityContextHolder.clearContext();
        ThreadLocalContextUtil.setAuthToken(null);
        Authenticator.setDefault(null);
    }

    @Test
    void sendsTheUserCredentialsOnThisRequestOnlyWithoutAJvmWideAuthenticator() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("mifos", "secret"));

        final String result = service.compile(template("{{client.displayName}}", url()), new HashMap<>());

        assertEquals("Jane", result);
        assertEquals("Basic " + Base64.getEncoder().encodeToString("mifos:secret".getBytes(StandardCharsets.UTF_8)),
                authorizationHeaders.get(0));
        assertNull(Authenticator.getDefault(), "no JVM-wide Authenticator may be installed");
    }

    @Test
    void prefersTheRequestAuthToken() {
        ThreadLocalContextUtil.setAuthToken("dG9rZW4=");

        service.compile(template("{{client.displayName}}", url()), new HashMap<>());

        assertEquals("Basic dG9rZW4=", authorizationHeaders.get(0));
    }

    @Test
    void refusesAUrlOutsideTheAllowList() {
        final TemplateData template = template("{{client.displayName}}", "http://169.254.169.254/latest/meta-data");

        assertThrows(TemplateForbiddenException.class, () -> service.compile(template, new HashMap<>()));
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/client";
    }

    private static TemplateData template(final String text, final String mapperUrl) {
        return TemplateData.builder().name("t").text(text)
                .mappers(List.of(TemplateMapperData.builder().mapperorder(0).mapperkey("client").mappervalue(mapperUrl).build())).build();
    }
}
