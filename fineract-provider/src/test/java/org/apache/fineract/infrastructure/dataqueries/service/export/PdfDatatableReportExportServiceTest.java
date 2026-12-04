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
package org.apache.fineract.infrastructure.dataqueries.service.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.dataqueries.service.ReadReportingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PdfDatatableReportExportServiceTest {

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "Asia/Kolkata", null));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void returnsThePdfBytesWithADownloadNameThatHoldsNoServerPath() {
        final ReadReportingService reporting = mock(ReadReportingService.class);
        final byte[] pdf = "%PDF-1.4".getBytes(StandardCharsets.US_ASCII);
        final Map<String, String> params = Map.of("R_officeId", "1");
        when(reporting.retrieveReportPDF("../../etc/Client Listing", "report", params)).thenReturn(pdf);

        final ResponseHolder response = new PdfDatatableReportExportService(reporting).export("../../etc/Client Listing", null, params,
                "report");

        assertArrayEquals(pdf, (byte[]) response.entity());
        assertEquals("application/pdf", response.contentType());
        final Header disposition = response.headers().get(0);
        assertEquals("Content-Disposition", disposition.getKey());
        assertTrue(disposition.getValue().startsWith("attachment;filename="));
        assertTrue(disposition.getValue().endsWith(".pdf"));
        assertFalse(disposition.getValue().contains("/"), disposition.getValue());
    }
}
