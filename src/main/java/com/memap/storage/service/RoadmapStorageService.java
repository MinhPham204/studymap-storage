package com.memap.storage.service;

import com.memap.storage.entity.RoadmapStorage;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

public interface RoadmapStorageService {
    RoadmapStorage findByRoadmapId(String roadmapId);
    List<RoadmapStorage> findAllByOwnerId(String ownerId);
    void updateStorageQuota(Long maxStorageCapacity, String ownerId);
    String uploadRoadmapFile(MultipartFile file, String roadmapId, String ownerId, String operationId);
    default String uploadRoadmapFile(MultipartFile file, String roadmapId, String ownerId, String operationId,
                                    java.util.function.Consumer<String> periodResolved) {
        String periodId = uploadRoadmapFile(file, roadmapId, ownerId, operationId);
        periodResolved.accept(periodId);
        return periodId;
    }
    void releaseRoadmapUpload(String ownerId, String periodId, String operationId, long fileSize);
    void rollbackFailedRoadmapUpload(long fileSize, String roadmapId);
    void rollbackFailedRoadmapUpload(long fileSize, String roadmapId, String ownerId, String periodId, String operationId);
    void commitRoadmapUpload(String ownerId, String periodId, String operationId, long fileSize);
    void deleteRoadmapFile(Long fileSize, String roadmapId);
}
