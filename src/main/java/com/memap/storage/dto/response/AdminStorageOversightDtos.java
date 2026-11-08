package com.memap.storage.dto.response;

import java.time.LocalDateTime;
import java.util.List;

public final class AdminStorageOversightDtos {
    private AdminStorageOversightDtos() {}

    public record UsageRow(String ownerId, String roadmapId, long usedBytes, Long quotaBytes,
                           int fileCount, boolean quotaKnown, LocalDateTime updatedAt) {}

    public record UsagePage(List<UsageRow> content, long totalElements, long totalUsedBytes,
                            long totalQuotaBytes, long totalFileCount, long quotaUnknownRows,
                            int page, int size, int totalPages, LocalDateTime asOf) {}

    public record FileHealth(String fileId, String ownerId, String roadmapId, long sizeBytes,
                             LocalDateTime createdAt, String objectStatus, String referenceStatus,
                             boolean orphanCandidate) {}

    public record FileHealthPage(List<FileHealth> content, String nextCursor, boolean hasMore,
                                 int scannedCount, LocalDateTime scannedAt) {}
}
