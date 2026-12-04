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
package org.apache.fineract.template.service;

import com.github.mustachejava.DefaultMustacheFactory;
import java.io.Reader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.template.data.TemplateData;
import org.apache.fineract.template.domain.TemplateFunctions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Service;

/**
 * Merges a template with the scopes supplied by the caller.
 *
 * Template mappers are not resolved: merging never makes an outbound HTTP request, so a template cannot be used to
 * reach other hosts (SSRF). The data a template needs must be passed in the scopes.
 */
@Slf4j
@Service
@ConditionalOnMissingBean(value = TemplateMergeService.class, ignored = TemplateMergeServiceImpl.class)
public class TemplateMergeServiceImpl implements TemplateMergeService {

    @Override
    public String compile(final TemplateData template, final Map<String, Object> scopes) {
        scopes.put("static", TemplateFunctions.INSTANCE);

        var mf = new DefaultMustacheFactory();
        var mustache = mf.compile(Reader.of(template.getText()), template.getName());

        if (template.getMappers() != null && !template.getMappers().isEmpty()) {
            log.warn("Template {} has {} mapper(s); mappers are no longer fetched, their values must be passed as scopes", template.getId(),
                    template.getMappers().size());
        }

        expandMapArrays(scopes);

        var stringWriter = new StringWriter();
        mustache.execute(stringWriter, scopes);

        return stringWriter.toString();
    }

    @SuppressWarnings("unchecked")
    private void expandMapArrays(Object value) {
        if (value instanceof Map) {
            Map<String, Object> valueAsMap = (Map<String, Object>) value;
            Map<String, Object> valueAsMapTemp = new HashMap<>();

            for (Map.Entry<String, Object> valueAsMapEntry : valueAsMap.entrySet()) {
                Object valueAsMapEntryValue = valueAsMapEntry.getValue();
                if (valueAsMapEntryValue instanceof Map) { // JSON Object
                    expandMapArrays(valueAsMapEntryValue);
                } else if (valueAsMapEntryValue instanceof Iterable) { // JSON
                    // Array
                    Iterable<Object> valueAsMapEntryValueIterable = (Iterable<Object>) valueAsMapEntryValue;
                    String valueAsMapEntryKey = valueAsMapEntry.getKey();
                    int i = 0;
                    for (Object object : valueAsMapEntryValueIterable) {
                        valueAsMapTemp.put(valueAsMapEntryKey + "#" + i, object);
                        ++i;
                        expandMapArrays(object);

                    }
                }

            }
            valueAsMap.putAll(valueAsMapTemp);

        }
    }
}
