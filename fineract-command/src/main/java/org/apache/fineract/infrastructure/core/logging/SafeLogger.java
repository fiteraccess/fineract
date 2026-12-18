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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

/**
 * An SLF4J {@link Logger} that neutralises every logged value against log forging (CWE-117), so call sites can log
 * untrusted data (request values, ids, remote responses, exception messages) without wrapping each argument.
 * <p>
 * Every argument, and every message passed without a format, goes through
 * {@link org.apache.fineract.infrastructure.security.utils.LogParameterEscapeUtil#escapeLogParameter(Object)} (line
 * breaks and tabs become {@code _}, then commons-text {@code escapeJava}, a CWE-117 cleanser static analysers
 * recognise). Format strings are left as written: they are compile-time constants at the call site. A {@link Throwable}
 * is replaced by an {@link EscapedException}, an escaped copy with the same stack trace, so that SLF4J still prints the
 * stack trace but no unescaped exception text reaches the log. Nothing is escaped when the level is disabled.
 * <p>
 * It deliberately does <b>not</b> implement {@link Logger}: analysers treat every {@code org.slf4j.Logger} as a log
 * sink, so a call on a {@code Logger}-typed wrapper would still be reported with the raw arguments. The method names
 * and overloads are the SLF4J ones, so call sites read exactly like SLF4J calls.
 * <p>
 * Use it instead of Lombok's {@code @Slf4j} in classes that log untrusted data:
 *
 * <pre>
 *
 * private static final SafeLogger log = SafeLogger.getLogger(MyService.class);
 * </pre>
 */
public final class SafeLogger {

    /** Logged in place of a value whose {@code toString()} throws, the same text SLF4J logs. */
    static final String FAILED_TO_STRING = "[FAILED toString()]";

    private final Logger delegate;

    private SafeLogger(Logger delegate) {
        this.delegate = delegate;
    }

    public static SafeLogger getLogger(Class<?> type) {
        return new SafeLogger(LoggerFactory.getLogger(type));
    }

    public static SafeLogger getLogger(String name) {
        return new SafeLogger(LoggerFactory.getLogger(name));
    }

    static SafeLogger wrap(Logger delegate) {
        return new SafeLogger(delegate);
    }

    public String getName() {
        return delegate.getName();
    }

    private static Object escape(Object argument) {
        if (argument instanceof Throwable throwable) {
            return EscapedException.of(throwable);
        }
        try {
            return escapeLogParameter(argument);
        } catch (RuntimeException e) {
            // As SLF4J does: a value whose toString() fails must not make the log call fail.
            return FAILED_TO_STRING;
        }
    }

    private static Object[] escape(Object[] arguments) {
        if (arguments == null) {
            return null;
        }
        Object[] escaped = new Object[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            escaped[i] = escape(arguments[i]);
        }
        return escaped;
    }

    public boolean isTraceEnabled() {
        return delegate.isTraceEnabled();
    }

    public boolean isTraceEnabled(Marker marker) {
        return delegate.isTraceEnabled(marker);
    }

    public void trace(String msg) {
        if (delegate.isTraceEnabled()) {
            delegate.trace(escapeLogParameter(msg));
        }
    }

    public void trace(String format, Object arg) {
        if (delegate.isTraceEnabled()) {
            delegate.trace(format, escape(arg));
        }
    }

    public void trace(String format, Object arg1, Object arg2) {
        if (delegate.isTraceEnabled()) {
            delegate.trace(format, escape(arg1), escape(arg2));
        }
    }

    public void trace(String format, Object... arguments) {
        if (delegate.isTraceEnabled()) {
            delegate.trace(format, escape(arguments));
        }
    }

    public void trace(String msg, Throwable t) {
        if (delegate.isTraceEnabled()) {
            delegate.trace(escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public void trace(Marker marker, String msg) {
        if (delegate.isTraceEnabled(marker)) {
            delegate.trace(marker, escapeLogParameter(msg));
        }
    }

    public void trace(Marker marker, String format, Object arg) {
        if (delegate.isTraceEnabled(marker)) {
            delegate.trace(marker, format, escape(arg));
        }
    }

    public void trace(Marker marker, String format, Object arg1, Object arg2) {
        if (delegate.isTraceEnabled(marker)) {
            delegate.trace(marker, format, escape(arg1), escape(arg2));
        }
    }

    public void trace(Marker marker, String format, Object... arguments) {
        if (delegate.isTraceEnabled(marker)) {
            delegate.trace(marker, format, escape(arguments));
        }
    }

    public void trace(Marker marker, String msg, Throwable t) {
        if (delegate.isTraceEnabled(marker)) {
            delegate.trace(marker, escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public boolean isDebugEnabled() {
        return delegate.isDebugEnabled();
    }

    public boolean isDebugEnabled(Marker marker) {
        return delegate.isDebugEnabled(marker);
    }

    public void debug(String msg) {
        if (delegate.isDebugEnabled()) {
            delegate.debug(escapeLogParameter(msg));
        }
    }

    public void debug(String format, Object arg) {
        if (delegate.isDebugEnabled()) {
            delegate.debug(format, escape(arg));
        }
    }

    public void debug(String format, Object arg1, Object arg2) {
        if (delegate.isDebugEnabled()) {
            delegate.debug(format, escape(arg1), escape(arg2));
        }
    }

    public void debug(String format, Object... arguments) {
        if (delegate.isDebugEnabled()) {
            delegate.debug(format, escape(arguments));
        }
    }

    public void debug(String msg, Throwable t) {
        if (delegate.isDebugEnabled()) {
            delegate.debug(escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public void debug(Marker marker, String msg) {
        if (delegate.isDebugEnabled(marker)) {
            delegate.debug(marker, escapeLogParameter(msg));
        }
    }

    public void debug(Marker marker, String format, Object arg) {
        if (delegate.isDebugEnabled(marker)) {
            delegate.debug(marker, format, escape(arg));
        }
    }

    public void debug(Marker marker, String format, Object arg1, Object arg2) {
        if (delegate.isDebugEnabled(marker)) {
            delegate.debug(marker, format, escape(arg1), escape(arg2));
        }
    }

    public void debug(Marker marker, String format, Object... arguments) {
        if (delegate.isDebugEnabled(marker)) {
            delegate.debug(marker, format, escape(arguments));
        }
    }

    public void debug(Marker marker, String msg, Throwable t) {
        if (delegate.isDebugEnabled(marker)) {
            delegate.debug(marker, escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public boolean isInfoEnabled() {
        return delegate.isInfoEnabled();
    }

    public boolean isInfoEnabled(Marker marker) {
        return delegate.isInfoEnabled(marker);
    }

    public void info(String msg) {
        if (delegate.isInfoEnabled()) {
            delegate.info(escapeLogParameter(msg));
        }
    }

    public void info(String format, Object arg) {
        if (delegate.isInfoEnabled()) {
            delegate.info(format, escape(arg));
        }
    }

    public void info(String format, Object arg1, Object arg2) {
        if (delegate.isInfoEnabled()) {
            delegate.info(format, escape(arg1), escape(arg2));
        }
    }

    public void info(String format, Object... arguments) {
        if (delegate.isInfoEnabled()) {
            delegate.info(format, escape(arguments));
        }
    }

    public void info(String msg, Throwable t) {
        if (delegate.isInfoEnabled()) {
            delegate.info(escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public void info(Marker marker, String msg) {
        if (delegate.isInfoEnabled(marker)) {
            delegate.info(marker, escapeLogParameter(msg));
        }
    }

    public void info(Marker marker, String format, Object arg) {
        if (delegate.isInfoEnabled(marker)) {
            delegate.info(marker, format, escape(arg));
        }
    }

    public void info(Marker marker, String format, Object arg1, Object arg2) {
        if (delegate.isInfoEnabled(marker)) {
            delegate.info(marker, format, escape(arg1), escape(arg2));
        }
    }

    public void info(Marker marker, String format, Object... arguments) {
        if (delegate.isInfoEnabled(marker)) {
            delegate.info(marker, format, escape(arguments));
        }
    }

    public void info(Marker marker, String msg, Throwable t) {
        if (delegate.isInfoEnabled(marker)) {
            delegate.info(marker, escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public boolean isWarnEnabled() {
        return delegate.isWarnEnabled();
    }

    public boolean isWarnEnabled(Marker marker) {
        return delegate.isWarnEnabled(marker);
    }

    public void warn(String msg) {
        if (delegate.isWarnEnabled()) {
            delegate.warn(escapeLogParameter(msg));
        }
    }

    public void warn(String format, Object arg) {
        if (delegate.isWarnEnabled()) {
            delegate.warn(format, escape(arg));
        }
    }

    public void warn(String format, Object arg1, Object arg2) {
        if (delegate.isWarnEnabled()) {
            delegate.warn(format, escape(arg1), escape(arg2));
        }
    }

    public void warn(String format, Object... arguments) {
        if (delegate.isWarnEnabled()) {
            delegate.warn(format, escape(arguments));
        }
    }

    public void warn(String msg, Throwable t) {
        if (delegate.isWarnEnabled()) {
            delegate.warn(escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public void warn(Marker marker, String msg) {
        if (delegate.isWarnEnabled(marker)) {
            delegate.warn(marker, escapeLogParameter(msg));
        }
    }

    public void warn(Marker marker, String format, Object arg) {
        if (delegate.isWarnEnabled(marker)) {
            delegate.warn(marker, format, escape(arg));
        }
    }

    public void warn(Marker marker, String format, Object arg1, Object arg2) {
        if (delegate.isWarnEnabled(marker)) {
            delegate.warn(marker, format, escape(arg1), escape(arg2));
        }
    }

    public void warn(Marker marker, String format, Object... arguments) {
        if (delegate.isWarnEnabled(marker)) {
            delegate.warn(marker, format, escape(arguments));
        }
    }

    public void warn(Marker marker, String msg, Throwable t) {
        if (delegate.isWarnEnabled(marker)) {
            delegate.warn(marker, escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public boolean isErrorEnabled() {
        return delegate.isErrorEnabled();
    }

    public boolean isErrorEnabled(Marker marker) {
        return delegate.isErrorEnabled(marker);
    }

    public void error(String msg) {
        if (delegate.isErrorEnabled()) {
            delegate.error(escapeLogParameter(msg));
        }
    }

    public void error(String format, Object arg) {
        if (delegate.isErrorEnabled()) {
            delegate.error(format, escape(arg));
        }
    }

    public void error(String format, Object arg1, Object arg2) {
        if (delegate.isErrorEnabled()) {
            delegate.error(format, escape(arg1), escape(arg2));
        }
    }

    public void error(String format, Object... arguments) {
        if (delegate.isErrorEnabled()) {
            delegate.error(format, escape(arguments));
        }
    }

    public void error(String msg, Throwable t) {
        if (delegate.isErrorEnabled()) {
            delegate.error(escapeLogParameter(msg), EscapedException.of(t));
        }
    }

    public void error(Marker marker, String msg) {
        if (delegate.isErrorEnabled(marker)) {
            delegate.error(marker, escapeLogParameter(msg));
        }
    }

    public void error(Marker marker, String format, Object arg) {
        if (delegate.isErrorEnabled(marker)) {
            delegate.error(marker, format, escape(arg));
        }
    }

    public void error(Marker marker, String format, Object arg1, Object arg2) {
        if (delegate.isErrorEnabled(marker)) {
            delegate.error(marker, format, escape(arg1), escape(arg2));
        }
    }

    public void error(Marker marker, String format, Object... arguments) {
        if (delegate.isErrorEnabled(marker)) {
            delegate.error(marker, format, escape(arguments));
        }
    }

    public void error(Marker marker, String msg, Throwable t) {
        if (delegate.isErrorEnabled(marker)) {
            delegate.error(marker, escapeLogParameter(msg), EscapedException.of(t));
        }
    }
}
