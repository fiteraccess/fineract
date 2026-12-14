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
package org.apache.fineract.infrastructure.security.utils;

import org.apache.commons.text.StringEscapeUtils;

/**
 * Neutralises untrusted values before they are written to a log (CWE-117, log forging).
 */
public final class LogParameterEscapeUtil {

    private LogParameterEscapeUtil() {}

    /**
     * Makes an untrusted value safe to log. Line breaks and tabs become {@code _}, so one value cannot start a forged
     * log line; the result then goes through {@link StringEscapeUtils#escapeJava(String)}, which escapes any remaining
     * control or non-ASCII character and is a cleanser that static analysers (Veracode) recognise for CWE-117.
     *
     * @param logParameter
     *            the untrusted value, may be {@code null}
     * @return the value safe to log, or {@code null}
     */
    public static String escapeLogParameter(String logParameter) {
        if (logParameter == null) {
            return null;
        }
        return StringEscapeUtils.escapeJava(logParameter.replaceAll("[\n\r\t]", "_"));
    }

    /**
     * Makes any untrusted value safe to log: its {@link String#valueOf(Object)} form goes through
     * {@link #escapeLogParameter(String)}. Use it for ids, numbers, dates and objects taken from a request, the
     * database or a remote response, so that every logged value passes the same CWE-117 cleanser.
     *
     * @param logParameter
     *            the untrusted value, may be {@code null}
     * @return the value safe to log, or {@code null}
     */
    public static String escapeLogParameter(Object logParameter) {
        return logParameter == null ? null : escapeLogParameter(String.valueOf(logParameter));
    }

    public static String escapeLogMDCParameter(String logParameter) {
        return logParameter.replaceAll("[\r\n]", "");
    }
}
