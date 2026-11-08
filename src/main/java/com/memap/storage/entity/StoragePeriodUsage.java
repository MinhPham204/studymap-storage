package com.memap.storage.entity;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** Immutable-period upload accounting. The id is deterministically derived from ownerId + periodId. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "storage_period_usage")
@CompoundIndex(name = "storage_owner_period_unique", def = "{'ownerId': 1, 'periodId': 1}", unique = true)
public class StoragePeriodUsage {
    @Id private String id;
    private String ownerId;
    private String periodId;
    @Builder.Default private long periodUploadedBytes = 0;
}
