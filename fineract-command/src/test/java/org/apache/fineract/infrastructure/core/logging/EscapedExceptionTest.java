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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.Invocation;
import org.slf4j.Logger;

class EscapedExceptionTest {

    private static final String FORGED = "id-1\r\n2026-12-11 INFO forged entry";

    @Test
    void escapesTheMessageAndKeepsTheOriginalClassName() {
        EscapedException copy = EscapedException.of(new IllegalArgumentException(FORGED));

        assertThat(copy.getMessage()).isEqualTo("java.lang.IllegalArgumentException: id-1__2026-12-11 INFO forged entry");
    }

    @Test
    void keepsTheStackTrace() {
        IllegalStateException original = new IllegalStateException("boom");

        EscapedException copy = EscapedException.of(original);

        assertThat(copy.getStackTrace()).isEqualTo(original.getStackTrace());
    }

    @Test
    void copiesTheCauseChainAndSuppressedExceptions() {
        IllegalStateException original = new IllegalStateException("outer", new IllegalArgumentException(FORGED));
        original.addSuppressed(new RuntimeException("suppressed\nline"));

        EscapedException copy = EscapedException.of(original);

        assertThat(copy.getCause()).isInstanceOf(EscapedException.class)
                .hasMessage("java.lang.IllegalArgumentException: id-1__2026-12-11 INFO forged entry");
        assertThat(copy.getCause().getStackTrace()).isEqualTo(original.getCause().getStackTrace());
        assertThat(copy.getSuppressed()).singleElement().extracting(Throwable::getMessage)
                .isEqualTo("java.lang.RuntimeException: suppressed_line");
    }

    @Test
    void stopsAtACycleInTheCauseChain() {
        Exception first = new Exception("first");
        Exception second = new Exception("second", first);
        first.initCause(second);

        EscapedException copy = EscapedException.of(first);

        assertThat(copy.getCause()).hasMessage("java.lang.Exception: second");
        assertThat(copy.getCause().getCause()).isNull();
    }

    @Test
    void copesWithAnExceptionThatReportsNoStackTrace() {
        Throwable mocked = mock(Throwable.class);

        EscapedException copy = EscapedException.of(mocked);

        assertThat(copy).isNotNull();
        assertThat(copy.getStackTrace()).isEmpty();
    }

    @Test
    void describesTheOriginalByClassAndMessageEvenWhenToStringIsOverridden() {
        Exception original = new IllegalStateException("real message") {

            private static final long serialVersionUID = 1L;

            @Override
            public String toString() {
                return "custom\nformat";
            }
        };

        assertThat(EscapedException.of(original).getMessage()).isEqualTo(original.getClass().getName() + ": real message");
    }

    @Test
    void describesAnExceptionWithoutMessageByItsClassName() {
        assertThat(EscapedException.of(new IllegalStateException()).getMessage()).isEqualTo("java.lang.IllegalStateException");
    }

    @Test
    void skipsNullFramesAndKeepsTheRest() {
        Throwable mocked = mock(Throwable.class);
        StackTraceElement frame = new StackTraceElement("org.example.Service", "run", "Service.java", 42);
        when(mocked.getStackTrace()).thenReturn(new StackTraceElement[] { frame, null });
        when(mocked.getLocalizedMessage()).thenReturn("kept");

        EscapedException copy = EscapedException.of(mocked);

        assertThat(copy.getStackTrace()).containsExactly(frame);
        assertThat(copy.getMessage()).endsWith(": kept");
    }

    @Test
    void returnsNullForNull() {
        assertThat(EscapedException.of(null)).isNull();
    }

    @Test
    void safeLoggerLogsTheEscapedCopyInEveryThrowablePosition() {
        Logger delegate = mock(Logger.class);
        when(delegate.isErrorEnabled()).thenReturn(true);
        when(delegate.isWarnEnabled()).thenReturn(true);
        SafeLogger log = SafeLogger.wrap(delegate);
        IllegalArgumentException original = new IllegalArgumentException(FORGED);

        log.error("failed", original);
        log.warn("failed for {}", 7L, original);

        // read the recorded calls rather than verifying through Logger methods, which SpotBugs' SLF4J detector
        // treats as real log calls with a non-constant format
        List<Invocation> calls = List.copyOf(mockingDetails(delegate).getInvocations()).stream()
                .filter(call -> List.of("error", "warn").contains(call.getMethod().getName())).toList();
        assertThat(calls).hasSize(2);
        Object[] errorArguments = calls.get(0).getArguments();
        assertThat(errorArguments[0]).isEqualTo("failed");
        assertThat((Throwable) errorArguments[1]).isInstanceOf(EscapedException.class)
                .hasMessage("java.lang.IllegalArgumentException: id-1__2026-12-11 INFO forged entry");
        Object[] warnArguments = calls.get(1).getArguments();
        assertThat(warnArguments).hasSize(3);
        assertThat(warnArguments[0]).isEqualTo("failed for {}");
        assertThat(warnArguments[1]).isEqualTo("7");
        Object second = warnArguments[2];
        assertThat(second).isInstanceOf(EscapedException.class);
        assertThat(((Throwable) second).getStackTrace()).isEqualTo(original.getStackTrace());
    }
}
