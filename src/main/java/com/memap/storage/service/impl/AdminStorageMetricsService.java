package com.memap.storage.service.impl;

import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminStorageMetricsService {
    private final MongoTemplate mongoTemplate;

    public record Metrics(long usedBytes, long quotaBytes, long fileCount, long quotaUnknownRoadmaps,
                          Instant asOf, String status, Long failedBackgroundJobs, String backgroundJobsStatus) {}

    public Metrics get() {
        List<Document> pipeline = List.of(new Document("$group", new Document("_id", null)
                .append("usedBytes", new Document("$sum", new Document("$ifNull", List.of("$usedStorage", 0))))
                .append("quotaBytes", new Document("$sum", new Document("$ifNull", List.of("$maxStorage", 0))))
                .append("fileCount", new Document("$sum", new Document("$ifNull", List.of("$fileCount", 0))))
                .append("rows", new Document("$sum", 1))
                .append("knownQuotaRows", new Document("$sum", new Document("$cond", List.of(
                        new Document("$ne", java.util.Arrays.asList("$maxStorage", null)), 1, 0))))));
        Document totals = mongoTemplate.getCollection("roadmap_storage").aggregate(pipeline).first();
        if (totals == null) return new Metrics(0, 0, 0, 0, Instant.now(), "AVAILABLE", null, "UNAVAILABLE");
        long rows = number(totals, "rows");
        long unknown = Math.max(0, rows - number(totals, "knownQuotaRows"));
        return new Metrics(number(totals, "usedBytes"), number(totals, "quotaBytes"),
                number(totals, "fileCount"), unknown, Instant.now(), "AVAILABLE", null, "UNAVAILABLE");
    }

    private long number(Document document, String key) {
        Number number = document.get(key, Number.class);
        return number == null ? 0 : number.longValue();
    }
}
