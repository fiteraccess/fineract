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
package org.apache.fineract.infrastructure.bulkimport.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.glassfish.jersey.media.multipart.FormDataContentDisposition;
import org.junit.jupiter.api.Test;

class BulkImportWorkbookServiceImplFileNameTest {

    private static FormDataContentDisposition upload(String fileName) {
        return FormDataContentDisposition.name("file").fileName(fileName).build();
    }

    @Test
    void keepsOrdinaryFileNames() {
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("Clients 2026-12_v1.xls"))).isEqualTo("Clients 2026-12_v1.xls");
    }

    @Test
    void replacesMarkupAndControlCharacters() {
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("<img src=x onerror=alert(1)>.xls")))
                .isEqualTo("_img src_x onerror_alert_1__.xls");
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("a\r\nb.xls"))).isEqualTo("a__b.xls");
    }

    @Test
    void dropsDirectoryComponents() {
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("../../etc/passwd.xls"))).isEqualTo("passwd.xls");
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("C:\\temp\\loans.xls"))).isEqualTo("loans.xls");
    }

    @Test
    void fallsBackForMissingOrBlankNames() {
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(null)).isEqualTo("import.xls");
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload(" "))).isEqualTo("import.xls");
    }

    @Test
    void limitsTheLength() {
        assertThat(BulkImportWorkbookServiceImpl.safeFileName(upload("a".repeat(400) + ".xls"))).hasSize(250).endsWith(".xls");
    }
}
