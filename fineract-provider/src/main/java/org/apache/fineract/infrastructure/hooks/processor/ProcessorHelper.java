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
package org.apache.fineract.infrastructure.hooks.processor;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.apache.fineract.infrastructure.security.utils.LogParameterEscapeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

@Service
public final class ProcessorHelper {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessorHelper.class);

    /**
     * Creates the HTTP client for a hook call. Certificates and host names are always verified against the JVM trust
     * store; a hook endpoint with a private or self-signed certificate needs its CA added to that trust store.
     */
    private OkHttpClient createClient() {
        return new OkHttpClient.Builder().build();
    }

    @SuppressWarnings("rawtypes")
    public Callback createCallback(final String url) {
        return new Callback() {

            @Override
            public void onResponse(@SuppressWarnings("unused") Call call, retrofit2.Response response) {
                LOG.debug("URL: {} - Status: {}", LogParameterEscapeUtil.escapeLogParameter(url), response.code());
            }

            @Override
            public void onFailure(@SuppressWarnings("unused") Call call, Throwable t) {
                LOG.error("URL: {} - Retrofit failure occurred", LogParameterEscapeUtil.escapeLogParameter(url), t);
            }
        };
    }

    /**
     * Creates the client for a hook URL. Requests pass the hook URL itself with {@code @Url}, so the base URL is only
     * the scheme, host and port of the hook URL (Retrofit requires a base URL that ends with "/").
     *
     * @param url
     *            the hook URL
     * @return the client
     * @throws IllegalArgumentException
     *             if the URL is not a valid http or https URL
     */
    public WebHookService createWebHookService(final String url) {
        final OkHttpClient client = createClient();
        final Retrofit.Builder retrofitBuilder = new Retrofit.Builder();
        retrofitBuilder.baseUrl(HttpUrl.get(url).resolve("/"));
        retrofitBuilder.client(client);
        retrofitBuilder.addConverterFactory(GsonConverterFactory.create());
        final Retrofit retrofit = retrofitBuilder.build();
        return retrofit.create(WebHookService.class);
    }

    @SuppressWarnings("rawtypes")
    public Callback createCallback(final String url, String payload) {

        return new Callback() {

            @Override
            public void onResponse(@SuppressWarnings("unused") Call call, retrofit2.Response response) {
                LOG.debug("URL: {} - Status: {}", LogParameterEscapeUtil.escapeLogParameter(url), response.code());
            }

            @Override
            public void onFailure(@SuppressWarnings("unused") Call call, Throwable t) {
                LOG.error("URL: {} - Retrofit failure occurred", LogParameterEscapeUtil.escapeLogParameter(url), t);
            }
        };
    }
}
