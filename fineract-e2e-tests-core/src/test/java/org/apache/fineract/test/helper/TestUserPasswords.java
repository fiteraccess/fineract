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
package org.apache.fineract.test.helper;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Generates passwords for the users that the e2e tests create themselves, so that no password is hard-coded in the test
 * sources.
 *
 * <p>
 * Generated passwords satisfy the strictest password validation policy shipped with Fineract (key {@code strong}): 12
 * to 50 characters, at least one upper case letter, one lower case letter, one digit and one special character, no
 * whitespace and no consecutive repeating characters.
 */
public final class TestUserPasswords {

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

    /**
     * Generated once per JVM so that the step that creates a user and the steps that later log in as that user use the
     * same value.
     */
    private static final String USER_WITH_ROLE = generate();

    private TestUserPasswords() {}

    /**
     * @return the password used for users created by "Admin creates new user with ..." steps; the same value for the
     *         whole test run
     */
    public static String userWithRole() {
        return USER_WITH_ROLE;
    }

    /**
     * @return a new random password that satisfies the Fineract "strong" password validation policy
     */
    public static String generate() {
        while (true) {
            StringBuilder sb = new StringBuilder(LENGTH);
            for (int i = 0; i < LENGTH; i++) {
                sb.append(ALL.charAt(RANDOM.nextInt(ALL.length())));
            }
            String candidate = sb.toString();
            if (STRONG_POLICY.matcher(candidate).matches()) {
                return candidate;
            }
        }
    }
}
