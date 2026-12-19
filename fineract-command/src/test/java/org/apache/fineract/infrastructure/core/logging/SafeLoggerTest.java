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
package org.apache.fineract.infrastructure.core.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.Marker;
import org.slf4j.MarkerFactory;

class SafeLoggerTest {

    private static final String FORGED = "id-1\r\n2026-12-11 INFO forged entry";
    private static final String NEUTRALISED = "id-1__2026-12-11 INFO forged entry";

    private Logger delegate;
    private SafeLogger log;

    @BeforeEach
    void setUp() {
        delegate = mock(Logger.class);
        when(delegate.isDebugEnabled()).thenReturn(true);
        when(delegate.isWarnEnabled()).thenReturn(true);
        when(delegate.isErrorEnabled()).thenReturn(true);
        when(delegate.isInfoEnabled(any(Marker.class))).thenReturn(true);
        log = SafeLogger.wrap(delegate);
    }

    @Test
    void escapesASingleArgument() {
        log.debug("Received {}", FORGED);

        verify(delegate).debug("Received {}", NEUTRALISED);
    }

    @Test
    void escapesTwoArgumentsAndNonStringValues() {
        log.warn("Account {} amount {}", 42L, FORGED);

        verify(delegate).warn("Account {} amount {}", "42", NEUTRALISED);
    }

    @Test
    void escapesVarargsAndLogsAnEscapedCopyOfTheThrowable() {
        IllegalStateException failure = new IllegalStateException("boom");

        log.error("{} {} {}", FORGED, "b\tc", 7, failure);

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(delegate).error(anyString(), args.capture());
        assertThat(args.getValue()).hasSize(4).startsWith(NEUTRALISED, "b_c", "7");
        assertThat((Throwable) args.getValue()[3]).isInstanceOf(EscapedException.class).hasMessage("java.lang.IllegalStateException: boom");
        assertThat(((Throwable) args.getValue()[3]).getStackTrace()).isEqualTo(failure.getStackTrace());
    }

    @Test
    void escapesAThrowablePassedAsTheSecondOfTwoArguments() {
        RuntimeException failure = new RuntimeException("x");

        log.error("Failed for {}", FORGED, failure);

        ArgumentCaptor<Object> logged = ArgumentCaptor.forClass(Object.class);
        verify(delegate).error(org.mockito.ArgumentMatchers.eq("Failed for {}"), org.mockito.ArgumentMatchers.eq(NEUTRALISED),
                logged.capture());
        assertThat((Throwable) logged.getValue()).isInstanceOf(EscapedException.class).hasMessage("java.lang.RuntimeException: x");
    }

    @Test
    void escapesAMessageLoggedWithoutFormat() {
        log.debug(FORGED);
        log.error(FORGED, new RuntimeException());

        verify(delegate).debug(NEUTRALISED);
        verify(delegate).error(org.mockito.ArgumentMatchers.eq(NEUTRALISED), any(Throwable.class));
    }

    @Test
    void escapesMarkerVariants() {
        Marker marker = MarkerFactory.getMarker("AUDIT");

        log.info(marker, "user {}", FORGED);

        verify(delegate).info(marker, "user {}", NEUTRALISED);
    }

    @Test
    void keepsNullArgumentsAsNull() {
        log.debug("value {}", (Object) null);

        verify(delegate).debug("value {}", (Object) null);
    }

    @Test
    void doesNothingWhenTheLevelIsDisabled() {
        when(delegate.isDebugEnabled()).thenReturn(false);

        log.debug("Received {}", FORGED);
        log.debug("{} {} {}", 1, 2, 3);

        verify(delegate, never()).debug(anyString(), any(Object.class));
        verify(delegate, never()).debug(anyString(), any(Object[].class));
    }

    @Test
    void logsAPlaceholderForAValueWhoseToStringFails() {
        Object key = new Object() {

            @Override
            public String toString() {
                throw new IllegalStateException("formatting failed");
            }
        };

        log.warn("key={}", key);

        verify(delegate).warn("key={}", SafeLogger.FAILED_TO_STRING);
    }

    @Test
    void reportsTheDelegatesName() {
        when(delegate.getName()).thenReturn("org.apache.fineract.Example");

        assertThat(log.getName()).isEqualTo("org.apache.fineract.Example");
    }
}
