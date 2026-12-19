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

import static org.apache.fineract.infrastructure.security.utils.LogParameterEscapeUtil.escapeLogParameter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * A copy of a logged exception in which every text the log prints has been neutralised against log forging (CWE-117).
 * <p>
 * An exception message can carry request data, including line breaks, so {@link SafeLogger} does not hand the original
 * exception to the log. It hands over this copy instead: the original's class name and message, every stack frame, the
 * cause chain and suppressed exceptions all pass through
 * {@link org.apache.fineract.infrastructure.security.utils.LogParameterEscapeUtil#escapeLogParameter(String)}. The full
 * stack trace is still printed (null frames are skipped, and an exception reached twice in the cause chain or the
 * suppressed list is copied once); the only visible difference is that the first line of each exception reads
 * {@code EscapedException: <original class>: <message>}.
 */
final class EscapedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private EscapedException(String message, Throwable cause) {
        super(message, cause, true, true);
    }

    /**
     * The frames are copied from the original, so the copy does not capture where it was made.
     */
    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }

    /**
     * Returns the escaped copy of {@code original}, or {@code null} when it is {@code null}.
     */
    static EscapedException of(Throwable original) {
        if (original == null) {
            return null;
        }
        try {
            return copy(original, Collections.newSetFromMap(new IdentityHashMap<>()));
        } catch (RuntimeException e) {
            // Logging must not fail because an exception misbehaves; keep at least its class name.
            return new EscapedException(escapeLogParameter(original.getClass().getName()), null);
        }
    }

    private static EscapedException copy(Throwable original, Set<Throwable> copied) {
        copied.add(original);
        final Throwable cause = original.getCause();
        final EscapedException copy = new EscapedException(escapeLogParameter(describe(original)),
                cause == null || copied.contains(cause) ? null : copy(cause, copied));
        copy.setStackTrace(escape(original.getStackTrace()));
        final Throwable[] suppressedExceptions = original.getSuppressed();
        for (Throwable suppressed : suppressedExceptions == null ? new Throwable[0] : suppressedExceptions) {
            if (suppressed != null && !copied.contains(suppressed)) {
                copy.addSuppressed(copy(suppressed, copied));
            }
        }
        return copy;
    }

    /**
     * The original class name and message, built here rather than with {@code toString()}, which an exception may
     * override (PlatformApiDataValidationException does).
     */
    private static String describe(Throwable original) {
        final String message = original.getLocalizedMessage();
        final String className = original.getClass().getName();
        return message == null ? className : className + ": " + message;
    }

    private static StackTraceElement[] escape(StackTraceElement[] frames) {
        if (frames == null) {
            return new StackTraceElement[0];
        }
        final List<StackTraceElement> escaped = new ArrayList<>(frames.length);
        for (StackTraceElement frame : frames) {
            if (frame == null) {
                continue;
            }
            escaped.add(new StackTraceElement(escapeLogParameter(frame.getClassLoaderName()), escapeLogParameter(frame.getModuleName()),
                    escapeLogParameter(frame.getModuleVersion()), escapeLogParameter(frame.getClassName()),
                    escapeLogParameter(frame.getMethodName()), escapeLogParameter(frame.getFileName()), frame.getLineNumber()));
        }
        return escaped.toArray(new StackTraceElement[0]);
    }
}
