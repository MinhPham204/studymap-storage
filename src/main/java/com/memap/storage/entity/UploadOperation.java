package com.memap.storage.entity;

import java.util.Date;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "file_upload_operations")
@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UploadOperation {
  @Id String id;
  String ownerId;
  String roadmapId;
  String roadmapOwnerId;
  String periodId;
  Long size;
  String storagePath;
  String fileId;
  State state;
  String lastFailure;
  Date updatedAt;

  public enum State {
    STARTED, RESERVED, OBJECT_STORED, METADATA_SAVED, COMMIT_PENDING, COMPLETED,
    RESERVATION_PENDING, COMPENSATED, COMPENSATION_PENDING
  }
}
