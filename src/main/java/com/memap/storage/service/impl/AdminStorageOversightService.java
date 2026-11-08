package com.memap.storage.service.impl;

import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.storage.dto.response.AdminStorageOversightDtos.FileHealth;
import com.memap.storage.dto.response.AdminStorageOversightDtos.FileHealthPage;
import com.memap.storage.dto.response.AdminStorageOversightDtos.UsagePage;
import com.memap.storage.dto.response.AdminStorageOversightDtos.UsageRow;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.storage.IStorageBackend;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AdminStorageOversightService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SCAN_BATCH = 100;
    private final MongoTemplate mongoTemplate;
    private final RoadmapGrpcClient roadmapGrpcClient;
    private final IStorageBackend storageBackend;

    public UsagePage usage(String ownerId, String roadmapId, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Query filter = new Query();
        addTextFilter(filter, "ownerId", ownerId);
        addTextFilter(filter, "roadmapId", roadmapId);
        long total = mongoTemplate.count(filter, RoadmapStorage.class);
        List<RoadmapStorage> rows = mongoTemplate.find(Query.of(filter)
                .with(Sort.by(Sort.Order.asc("ownerId"), Sort.Order.asc("roadmapId")))
                .skip((long) page * size).limit(size), RoadmapStorage.class);
        Document aggregateFilter = new Document();
        if (hasText(ownerId)) aggregateFilter.put("ownerId", ownerId.trim());
        if (hasText(roadmapId)) aggregateFilter.put("roadmapId", roadmapId.trim());
        List<Document> pipeline = List.of(new Document("$match", aggregateFilter), new Document("$group",
                new Document("_id", null).append("usedBytes", new Document("$sum", "$usedStorage"))
                        .append("quotaBytes", new Document("$sum", new Document("$ifNull", List.of("$maxStorage", 0))))
                        .append("fileCount", new Document("$sum", "$fileCount"))
                        .append("quotaKnownRows", new Document("$sum", new Document("$cond", List.of(
                                new Document("$ne", java.util.Arrays.asList("$maxStorage", null)), 1, 0))))));
        Document summary = mongoTemplate.getCollection("roadmap_storage").aggregate(pipeline).first();
        long quotaKnown = summary == null ? 0 : number(summary, "quotaKnownRows");
        List<UsageRow> content = rows.stream().map(row -> new UsageRow(row.getOwnerId(), row.getRoadmapId(),
                value(row.getUsedStorage()), row.getMaxStorage(), Math.toIntExact(value(row.getFileCount())),
                row.getMaxStorage() != null, row.getUpdatedAt())).toList();
        return new UsagePage(content, total, summary == null ? 0 : number(summary, "usedBytes"),
                summary == null ? 0 : number(summary, "quotaBytes"), summary == null ? 0 : number(summary, "fileCount"),
                Math.max(0, total - quotaKnown), page, size,
                total == 0 ? 0 : (int) Math.ceil((double) total / size), LocalDateTime.now());
    }

    public FileHealthPage scanFiles(String cursor, String ownerId, String roadmapId, int limit) {
        if (limit < 1 || limit > MAX_SCAN_BATCH) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Query query = new Query();
        addTextFilter(query, "ownerId", ownerId);
        addTextFilter(query, "roadmapId", roadmapId);
        if (hasText(cursor)) query.addCriteria(Criteria.where("id").gt(cursor.trim()));
        query.with(Sort.by(Sort.Direction.ASC, "id")).limit(limit + 1);
        List<FileMetadata> found = mongoTemplate.find(query, FileMetadata.class);
        boolean hasMore = found.size() > limit;
        List<FileMetadata> batch = hasMore ? found.subList(0, limit) : found;
        List<FileHealth> content = batch.stream().map(this::inspect).toList();
        String nextCursor = hasMore && !batch.isEmpty() ? batch.getLast().getId() : null;
        return new FileHealthPage(content, nextCursor, hasMore, batch.size(), LocalDateTime.now());
    }

    private FileHealth inspect(FileMetadata file) {
        String objectStatus = "UNKNOWN";
        if (hasText(file.getStoragePath())) {
            try { objectStatus = storageBackend.exists(file.getStoragePath()) ? "PRESENT" : "MISSING"; }
            catch (RuntimeException inspectionFailure) { objectStatus = "UNKNOWN"; }
        }
        Set<String> roadmapIds = new LinkedHashSet<>();
        if (hasText(file.getRoadmapId())) roadmapIds.add(file.getRoadmapId());
        if (file.getReferencedRoadmapIds() != null) file.getReferencedRoadmapIds().stream()
                .filter(AdminStorageOversightService::hasText).forEach(roadmapIds::add);
        String referenceStatus = "UNKNOWN";
        if (!roadmapIds.isEmpty()) {
            boolean verified = true;
            boolean referenced = false;
            for (String roadmapId : roadmapIds) {
                CanAccessRoadmapFileResponse result = roadmapGrpcClient.canAccessRoadmapFile(roadmapId, file.getId(), "");
                if (!result.getVerified()) { verified = false; break; }
                if (!"NONE".equals(result.getScope())) referenced = true;
            }
            referenceStatus = !verified ? "UNKNOWN" : referenced ? "REFERENCED" : "ORPHAN_CANDIDATE";
        }
        return new FileHealth(file.getId(), file.getOwnerId(), file.getRoadmapId(), value(file.getSize()),
                file.getCreatedAt(), objectStatus, referenceStatus, "ORPHAN_CANDIDATE".equals(referenceStatus));
    }

    private void addTextFilter(Query query, String field, String value) {
        if (hasText(value)) query.addCriteria(Criteria.where(field).is(value.trim()));
    }

    private static boolean hasText(String value) { return value != null && !value.isBlank(); }
    private static long value(Number value) { return value == null ? 0 : value.longValue(); }
    private static long number(Document source, String key) { return value(source.get(key, Number.class)); }
}
