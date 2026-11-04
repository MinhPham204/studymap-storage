package com.memap.storage.grpc.client;

import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;

public interface RoadmapGrpcClient {

  ValidateRoadmapStorageContextResponse validateRoadmapStorageContext(String roadmapId, String userId);
  CanAccessRoadmapFileResponse canAccessRoadmapFile(String roadmapId, String fileId, String userId);
}
