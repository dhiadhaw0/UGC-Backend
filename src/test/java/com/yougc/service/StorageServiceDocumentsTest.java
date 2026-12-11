package com.yougc.service;

import com.yougc.config.StorageProperties;
import com.yougc.enums.MediaType;
import com.yougc.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Types de fichiers acceptés : les livrables de conseil sont des documents bureautiques. */
class StorageServiceDocumentsTest {

    private final StorageService storage = new StorageService(null, null,
            new StorageProperties("http://localhost", "eu-west-3", "bucket", "k", "s", true, 10, 1_000, 10_000));

    @Test
    void officeDocumentsAreAcceptedAsDocuments() {
        for (String type : new String[]{
                "application/pdf",
                StorageService.DOCX, StorageService.XLSX, StorageService.PPTX,
                "text/plain", "text/csv"}) {
            assertThat(storage.mediaTypeOf(type)).as(type).isEqualTo(MediaType.DOCUMENT);
        }
    }

    @Test
    void documentsFollowTheSmallFileSizeLimit() {
        assertThat(storage.validate(StorageService.DOCX, 1_000)).isEqualTo(MediaType.DOCUMENT);
        assertThatThrownBy(() -> storage.validate(StorageService.DOCX, 1_001))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    }
}
