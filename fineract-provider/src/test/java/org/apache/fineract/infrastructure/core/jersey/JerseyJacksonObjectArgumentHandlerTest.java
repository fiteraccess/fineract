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

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.core.MultivaluedHashMap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JerseyJacksonObjectArgumentHandlerTest {

    private static final String MARKUP = "<script>alert('x')</script> & co";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JerseyJacksonObjectArgumentHandler<Object> handler = new JerseyJacksonObjectArgumentHandler<>(objectMapper);

    @Test
    void writesHtmlSignificantCharactersAsUnicodeEscapes() throws IOException {
        String json = write(List.of(Map.of("name", MARKUP)), new TypeReference<List<Map<String, String>>>() {}.getType());

        assertThat(json).doesNotContain("<", ">", "&", "'").contains(unicodeEscape('<'), unicodeEscape('>'), unicodeEscape('&'),
                unicodeEscape('\''));
    }

    @Test
    void clientsReadBackTheSameValues() throws IOException {
        List<Map<String, String>> body = List.of(Map.of("name", MARKUP));

        String json = write(body, new TypeReference<List<Map<String, String>>>() {}.getType());

        assertThat(objectMapper.readValue(json, new TypeReference<List<Map<String, String>>>() {})).isEqualTo(body);
    }

    @Test
    void leavesPrebuiltJsonStringsAsTheyAre() throws IOException {
        String prebuilt = "{\"name\":\"a & b\"}";

        assertThat(write(prebuilt, String.class)).isEqualTo(prebuilt);
    }

    private static String unicodeEscape(char c) {
        return "\\" + "u" + String.format("%04X", (int) c);
    }

    private String write(Object body, Type genericType) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        handler.writeTo(body, body.getClass(), genericType, new Annotation[0], jakarta.ws.rs.core.MediaType.APPLICATION_JSON_TYPE,
                new MultivaluedHashMap<>(), out);
        return out.toString(StandardCharsets.UTF_8);
    }
}
