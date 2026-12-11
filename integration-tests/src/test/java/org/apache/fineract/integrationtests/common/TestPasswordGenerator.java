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
package org.apache.fineract.integrationtests.common;

import java.nio.CharBuffer;
import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Generates passwords for the users that integration tests create themselves, so that no password is hard-coded in the
 * test sources.
 *
 * <p>
 * Generated passwords satisfy the strictest password validation policy shipped with Fineract (key {@code strong}): 12
 * to 50 characters, at least one upper case letter, one lower case letter, one digit and one special character, no
 * whitespace and no consecutive repeating characters. They are returned as {@code char[]} so callers can keep them out
 * of immutable {@link String}s until an API demands one.
 */
public final class TestPasswordGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";
    // No ':' (Basic auth separator), no whitespace, no characters that need escaping in JSON.
    private static final String SPECIAL = "!#$%&*+-=?@^";
    private static final String ALL = UPPER + LOWER + DIGITS + SPECIAL;
    private static final int LENGTH = 20;
    private static final Pattern STRONG_POLICY = Pattern
            .compile("^(?!.*(.)\\1)(?!.*\\s)(?=.*\\d)(?=.*[a-z])(?=.*[A-Z])(?=.*[^\\w\\s]).{12,50}$");

    private TestPasswordGenerator() {}

    /**
     * @return a new random password that satisfies the Fineract "strong" password validation policy
     */
    public static char[] generate() {
        char[] candidate = new char[LENGTH];
        do {
            for (int i = 0; i < LENGTH; i++) {
                candidate[i] = ALL.charAt(RANDOM.nextInt(ALL.length()));
            }
        } while (!STRONG_POLICY.matcher(CharBuffer.wrap(candidate)).matches());
        return candidate;
    }
}
