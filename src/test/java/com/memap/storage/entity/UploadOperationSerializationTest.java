package com.memap.storage.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Date;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

class UploadOperationSerializationTest {
  @Test void pendingOperationCanBeRestoredWithItsSideEffectState() throws Exception {
    UploadOperation operation = new UploadOperation();
    operation.setId("op-1");
    operation.setFileId("file-1");
    operation.setStoragePath("2026/12/file.pdf");
    operation.setState(UploadOperation.State.COMMIT_PENDING);
    operation.setUpdatedAt(Date.from(java.time.Instant.parse("2026-12-12T00:00:00Z")));

    ObjectMapper mapper = new ObjectMapper();
    UploadOperation restored = mapper.readValue(mapper.writeValueAsBytes(operation), UploadOperation.class);

    assertThat(restored.getId()).isEqualTo("op-1");
    assertThat(restored.getFileId()).isEqualTo("file-1");
    assertThat(restored.getStoragePath()).isEqualTo("2026/12/file.pdf");
    assertThat(restored.getState()).isEqualTo(UploadOperation.State.COMMIT_PENDING);
  }

  @Test void mongoDocumentRoundTripPreservesRestartRecoveryFields() throws Exception {
    MongoMappingContext context = new MongoMappingContext();
    context.afterPropertiesSet();
    MappingMongoConverter converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
    converter.afterPropertiesSet();
    UploadOperation operation = new UploadOperation();
    operation.setId("op-mongo");
    operation.setOwnerId("owner-1");
    operation.setRoadmapOwnerId("owner-1");
    operation.setPeriodId("period-1");
    operation.setSize(123L);
    operation.setState(UploadOperation.State.COMMIT_PENDING);
    operation.setUpdatedAt(Date.from(java.time.Instant.parse("2026-12-12T00:00:00Z")));
    Document document = new Document();

    converter.write(operation, document);
    UploadOperation restored = converter.read(UploadOperation.class, document);

    assertThat(restored.getId()).isEqualTo("op-mongo");
    assertThat(restored.getState()).isEqualTo(UploadOperation.State.COMMIT_PENDING);
    assertThat(restored.getPeriodId()).isEqualTo("period-1");
    assertThat(restored.getSize()).isEqualTo(123L);
  }
}
