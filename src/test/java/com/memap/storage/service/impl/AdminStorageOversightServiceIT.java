package com.memap.storage.service.impl;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.entity.RoadmapStorage;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.storage.IStorageBackend;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(AdminStorageOversightServiceIT.Config.class)
class AdminStorageOversightServiceIT {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 7, 0, 0);

    @Configuration
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            return MongoClients.create(System.getenv().getOrDefault("TEST_MONGO_URI",
                    "mongodb://localhost:27017/storage_admin_test?replicaSet=rs0&directConnection=true"));
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) { return new MongoTemplate(client, "storage_admin_test"); }
        @Bean RoadmapGrpcClient roadmapGrpcClient() { return mock(RoadmapGrpcClient.class); }
        @Bean IStorageBackend storageBackend() { return mock(IStorageBackend.class); }
        @Bean AdminStorageOversightService service(MongoTemplate template, RoadmapGrpcClient roadmap,
                                                   IStorageBackend storage) {
            return new AdminStorageOversightService(template, roadmap, storage);
        }
    }

    @Autowired AdminStorageOversightService service;
    @Autowired MongoTemplate mongoTemplate;
    @Autowired RoadmapGrpcClient roadmapGrpcClient;
    @Autowired IStorageBackend storageBackend;

    @BeforeEach
    void cleanTestCollections() {
        mongoTemplate.dropCollection("roadmap_storage");
        mongoTemplate.dropCollection("file_metadata");
        org.mockito.Mockito.reset(roadmapGrpcClient, storageBackend);
    }

    @Test
    void usageReturnsPageAndSummaryFromTheSameOwnerFilter() {
        mongoTemplate.insert(RoadmapStorage.builder().ownerId("teacher-1").roadmapId("r1")
                .usedStorage(120L).maxStorage(1000L).fileCount(2).updatedAt(NOW).build());
        mongoTemplate.insert(RoadmapStorage.builder().ownerId("teacher-1").roadmapId("r2")
                .usedStorage(80L).maxStorage(500L).fileCount(1).updatedAt(NOW).build());
        mongoTemplate.insert(RoadmapStorage.builder().ownerId("teacher-2").roadmapId("r3")
                .usedStorage(700L).maxStorage(null).fileCount(3).updatedAt(NOW).build());

        var result = service.usage("teacher-1", null, 0, 1);

        assertThat(result.content()).hasSize(1);
        assertThat(result.totalElements()).isEqualTo(2);
        assertThat(result.totalUsedBytes()).isEqualTo(200);
        assertThat(result.totalQuotaBytes()).isEqualTo(1500);
        assertThat(result.totalFileCount()).isEqualTo(3);
        assertThat(result.quotaUnknownRows()).isZero();
    }

    @Test
    void cursorScanDistinguishesReferencesOrphansUnknownAndMissingObjects() {
        mongoTemplate.insert(file("f-1", "teacher-1", "r-published", List.of(), "a/path", 10));
        mongoTemplate.insert(file("f-2", "teacher-1", "r-unverified", List.of(), "b/path", 20));
        mongoTemplate.insert(file("f-3", "teacher-2", "r-orphan", List.of("r-shared"), "c/path", 30));
        mongoTemplate.insert(file("f-4", "teacher-2", "r-evidence", List.of(), "d/path", 40));
        mongoTemplate.insert(file("f-5", "teacher-2", null, List.of(), "e/path", 50));
        when(roadmapGrpcClient.canAccessRoadmapFile("r-published", "f-1", ""))
                .thenReturn(reference("PUBLISHED", true));
        when(roadmapGrpcClient.canAccessRoadmapFile("r-unverified", "f-2", ""))
                .thenReturn(reference("UNKNOWN", false));
        when(roadmapGrpcClient.canAccessRoadmapFile("r-orphan", "f-3", ""))
                .thenReturn(reference("NONE", true));
        when(roadmapGrpcClient.canAccessRoadmapFile("r-shared", "f-3", ""))
                .thenReturn(reference("NONE", true));
        when(roadmapGrpcClient.canAccessRoadmapFile("r-evidence", "f-4", ""))
                .thenReturn(reference("EVIDENCE", true));
        when(storageBackend.exists(anyString())).thenReturn(true);
        when(storageBackend.exists("b/path")).thenThrow(new IllegalStateException("backend unavailable"));
        when(storageBackend.exists("c/path")).thenReturn(false);

        var first = service.scanFiles(null, null, null, 2);
        var second = service.scanFiles(first.nextCursor(), null, null, 2);
        var third = service.scanFiles(second.nextCursor(), null, null, 2);

        assertThat(first.hasMore()).isTrue();
        assertThat(first.content()).extracting(row -> row.fileId()).containsExactly("f-1", "f-2");
        assertThat(first.content().getFirst().referenceStatus()).isEqualTo("REFERENCED");
        assertThat(first.content().getFirst().objectStatus()).isEqualTo("PRESENT");
        assertThat(first.content().get(1).referenceStatus()).isEqualTo("UNKNOWN");
        assertThat(first.content().get(1).objectStatus()).isEqualTo("UNKNOWN");
        assertThat(second.hasMore()).isTrue();
        assertThat(second.content().getFirst().referenceStatus()).isEqualTo("ORPHAN_CANDIDATE");
        assertThat(second.content().getFirst().orphanCandidate()).isTrue();
        assertThat(second.content().getFirst().objectStatus()).isEqualTo("MISSING");
        assertThat(second.content().get(1).referenceStatus()).isEqualTo("REFERENCED");
        assertThat(third.hasMore()).isFalse();
        assertThat(third.content().getFirst().referenceStatus()).isEqualTo("UNKNOWN");
        assertThat(second.content().toString()).doesNotContain("a/path", "b/path", "d/path", "private file name");
    }

    private FileMetadata file(String id, String owner, String roadmap, List<String> references, String path, long size) {
        return FileMetadata.builder().id(id).ownerId(owner).roadmapId(roadmap).referencedRoadmapIds(references)
                .storagePath(path).originalName("private file name").size(size).createdAt(NOW).build();
    }

    private CanAccessRoadmapFileResponse reference(String scope, boolean verified) {
        return CanAccessRoadmapFileResponse.newBuilder().setScope(scope).setVerified(verified)
                .setAllowed(verified && !"NONE".equals(scope)).build();
    }
}
