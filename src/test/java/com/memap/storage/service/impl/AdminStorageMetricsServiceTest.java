package com.memap.storage.service.impl;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminStorageMetricsServiceTest {
    @Test
    void sumsPersistedQuotaCountersAndMarksMissingJobLedgerUnavailable() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        @SuppressWarnings("unchecked")
        MongoCollection<Document> collection = mock(MongoCollection.class);
        @SuppressWarnings("unchecked")
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(mongo.getCollection("roadmap_storage")).thenReturn(collection);
        when(collection.aggregate(anyList())).thenReturn(aggregate);
        when(aggregate.first()).thenReturn(new Document("usedBytes", 400L).append("quotaBytes", 1000L)
                .append("fileCount", 6L).append("rows", 3L).append("knownQuotaRows", 2L));

        var result = new AdminStorageMetricsService(mongo).get();
        assertThat(result.usedBytes()).isEqualTo(400);
        assertThat(result.quotaBytes()).isEqualTo(1000);
        assertThat(result.fileCount()).isEqualTo(6);
        assertThat(result.quotaUnknownRoadmaps()).isEqualTo(1);
        assertThat(result.status()).isEqualTo("AVAILABLE");
        assertThat(result.backgroundJobsStatus()).isEqualTo("UNAVAILABLE");
    }
}
