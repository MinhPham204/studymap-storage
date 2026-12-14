package com.memap.storage.grpc.client;

import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;

public interface RoadmapGrpcClient {

  ValidateRoadmapStorageContextResponse validateRoadmapStorageContext(String roadmapId, String userId);
  CanAccessRoadmapFileResponse canAccessRoadmapFile(String roadmapId, String fileId, String userId);
  CanAccessRoadmapFileResponse canAccessQuizAttemptFile(String attemptId, String fileId, String userId);
  CanAccessRoadmapFileResponse canAccessAssignmentSubmissionFile(String submissionId, String fileId, String userId);

  /** Community posts or replies the caller may see reference this file. Any failure answers allowed=false. */
  CanAccessRoadmapFileResponse canAccessCommunityFile(String fileId, String userId, boolean moderator);
}
