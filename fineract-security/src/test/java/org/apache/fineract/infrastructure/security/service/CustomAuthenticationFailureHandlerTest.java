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
package org.apache.fineract.infrastructure.security.service;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;

class CustomAuthenticationFailureHandlerTest {

    private static final String FAILURE_URL = "/login-failed";

    private CustomAuthenticationFailureHandler handler;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        handler = new CustomAuthenticationFailureHandler();
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    @Test
    void redirectCarriesUrlEncodedToken() throws Exception {
        handler.setDefaultFailureUrl(FAILURE_URL);
        request.setParameter("oauth_token", "abc.DEF-123_~+/=");

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("bad"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FAILURE_URL + "?oauth_token=abc.DEF-123_%7E%2B%2F%3D");
        assertThat(request.getAttribute("oauth_token")).isEqualTo("abc.DEF-123_~+/=");
    }

    @Test
    void redirectDropsTokenWithHeaderInjection() throws Exception {
        handler.setDefaultFailureUrl(FAILURE_URL);
        request.setParameter("oauth_token", "abc\r\nSet-Cookie: session=evil");

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("bad"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FAILURE_URL);
        assertThat(request.getAttribute("oauth_token")).isNull();
    }

    @Test
    void redirectWithoutTokenGoesToFailureUrl() throws Exception {
        handler.setDefaultFailureUrl(FAILURE_URL);

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("bad"));

        assertThat(response.getRedirectedUrl()).isEqualTo(FAILURE_URL);
    }

    @Test
    void unauthorizedErrorDoesNotExposeExceptionMessage() throws Exception {
        handler.onAuthenticationFailure(request, response, new BadCredentialsException("user admin locked: secret detail"));

        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(response.getErrorMessage()).isEqualTo("Authentication Failed");
    }
}
