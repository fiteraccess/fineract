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
package org.apache.fineract.infrastructure.core.jersey;

import com.fasterxml.jackson.core.SerializableString;
import com.fasterxml.jackson.core.io.CharacterEscapes;

/**
 * JSON escaping for REST responses that also escapes the HTML-significant characters {@code <}, {@code >}, {@code &}
 * and {@code '} as unicode escape sequences.
 * <p>
 * JSON readers decode these back to the original characters. Escaping keeps literal HTML delimiters out of ordinary
 * Jackson-serialized string values, as defence in depth against cross-site scripting (CWE-80); consumers remain
 * responsible for rendering decoded values safely. Values written with {@code @JsonRawValue} are not escaped.
 * Fineract's Gson serializer, which writes the other API responses, escapes the same characters by default.
 */
final class HtmlSafeJsonEscapes extends CharacterEscapes {

    private static final long serialVersionUID = 1L;

    static final HtmlSafeJsonEscapes INSTANCE = new HtmlSafeJsonEscapes();

    private final int[] asciiEscapes;

    private HtmlSafeJsonEscapes() {
        asciiEscapes = standardAsciiEscapesForJSON();
        asciiEscapes['<'] = ESCAPE_STANDARD;
        asciiEscapes['>'] = ESCAPE_STANDARD;
        asciiEscapes['&'] = ESCAPE_STANDARD;
        asciiEscapes['\''] = ESCAPE_STANDARD;
    }

    @Override
    public int[] getEscapeCodesForAscii() {
        return asciiEscapes;
    }

    @Override
    public SerializableString getEscapeSequence(int ch) {
        // only the standard unicode escapes are used
        return null;
    }
}
