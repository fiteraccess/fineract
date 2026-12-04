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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class LogParameterEscapeUtilCleanserTest {

    @Test
    void returnsNullForNull() {
        assertNull(LogParameterEscapeUtil.escapeLogParameter(null));
    }

    @Test
    void cannotStartAForgedLogLine() {
        final char lineSeparator = 0x2028;
        final char nextLine = 0x85;
        final String forged = "report\r\n2026-12-03 INFO forged entry" + lineSeparator + "next" + nextLine + "end";

        final String escaped = LogParameterEscapeUtil.escapeLogParameter(forged);

        assertEquals("report__2026-12-03 INFO forged entry\\u2028next\\u0085end", escaped);
        assertFalse(escaped.chars().anyMatch(Character::isISOControl));
    }

    @Test
    void leavesPlainTextUnchanged() {
        assertEquals("Client Listing - Office 1", LogParameterEscapeUtil.escapeLogParameter("Client Listing - Office 1"));
    }
}
