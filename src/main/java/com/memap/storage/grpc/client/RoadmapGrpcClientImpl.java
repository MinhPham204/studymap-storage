package com.memap.storage.grpc.client;

import com.memap.grpc.roadmap.RoadmapLookupServiceGrpc;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextRequest;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.grpc.roadmap.CanAccessCommunityFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileRequest;
import com.memap.grpc.roadmap.CanAccessQuizAttemptFileRequest;
import com.memap.grpc.roadmap.CanAccessAssignmentSubmissionFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import io.grpc.StatusRuntimeException;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class RoadmapGrpcClientImpl implements RoadmapGrpcClient {

  private final long deadlineMs;

  private RoadmapLookupServiceGrpc.RoadmapLookupServiceBlockingStub roadmapStub;

  public RoadmapGrpcClientImpl(@Value("${grpc.client.roadmap-service.deadline:5000}") long deadlineMs) {
    this.deadlineMs = deadlineMs;
  }

  @GrpcClient(value = "roadmap-service", interceptors = com.memap.storage.grpc.config.GrpcCorrelationClientInterceptor.class)
  void setRoadmapStub(RoadmapLookupServiceGrpc.RoadmapLookupServiceBlockingStub roadmapStub) {
    this.roadmapStub = roadmapStub;
  }

  @Override
  public ValidateRoadmapStorageContextResponse validateRoadmapStorageContext(String roadmapId, String userId) {
    log.debug("gRPC validateRoadmapStorageContext called for roadmapId={} userId={}", roadmapId, userId);

    if (roadmapId == null || roadmapId.isBlank() || userId == null || userId.isBlank()) {
      return buildFallbackResponse(roadmapId, userId);
    }
    if (roadmapStub == null) throw new AppException(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);

    try {
      ValidateRoadmapStorageContextRequest request = ValidateRoadmapStorageContextRequest.newBuilder()
          .setRoadmapId(roadmapId)
          .setUserId(userId)
          .build();

      ValidateRoadmapStorageContextResponse response = roadmapStub
          .withWaitForReady()
          .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .validateRoadmapStorageContext(request);

      log.debug(
          "gRPC validateRoadmapStorageContext response for roadmapId={} userId={}: found={} allowed={}",
          roadmapId,
          userId,
          response.getFound(),
          response.getAllowed());
      return response;
    } catch (StatusRuntimeException exception) {
      log.warn(
          "gRPC call failed for validateRoadmapStorageContext roadmapId={} userId={}: {} - {}",
          roadmapId,
          userId,
          exception.getStatus().getCode(),
          exception.getStatus().getDescription());
      throw new AppException(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
    } catch (Exception exception) {
      log.error(
          "Unexpected error in validateRoadmapStorageContext for roadmapId={} userId={}: {}",
          roadmapId,
          userId,
          exception.getMessage(),
          exception);
      throw new AppException(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
    }
  }

  @Override
  public CanAccessRoadmapFileResponse canAccessRoadmapFile(String roadmapId, String fileId, String userId) {
    if (roadmapId == null || roadmapId.isBlank() || fileId == null || fileId.isBlank())
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    try {
      return roadmapStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .canAccessRoadmapFile(CanAccessRoadmapFileRequest.newBuilder().setRoadmapId(roadmapId)
              .setFileId(fileId).setUserId(userId == null ? "" : userId).build());
    } catch (Exception exception) {
      logRpcFailure("canAccessRoadmapFile", exception, "fileId=" + fileId);
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    }
  }

  @Override
  public CanAccessRoadmapFileResponse canAccessQuizAttemptFile(String attemptId, String fileId, String userId) {
    if (attemptId == null || attemptId.isBlank() || fileId == null || fileId.isBlank() || userId == null || userId.isBlank())
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    try {
      return roadmapStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .canAccessQuizAttemptFile(CanAccessQuizAttemptFileRequest.newBuilder().setAttemptId(attemptId)
              .setFileId(fileId).setUserId(userId).build());
    } catch (Exception exception) {
      logRpcFailure("canAccessQuizAttemptFile", exception, "attemptId=" + attemptId + " fileId=" + fileId);
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    }
  }

  @Override
  public CanAccessRoadmapFileResponse canAccessAssignmentSubmissionFile(String submissionId, String fileId, String userId) {
    if (submissionId == null || submissionId.isBlank() || fileId == null || fileId.isBlank()
        || userId == null || userId.isBlank())
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    try {
      return roadmapStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .canAccessAssignmentSubmissionFile(CanAccessAssignmentSubmissionFileRequest.newBuilder()
              .setSubmissionId(submissionId).setFileId(fileId).setUserId(userId).build());
    } catch (Exception exception) {
      logRpcFailure("canAccessAssignmentSubmissionFile", exception,
          "submissionId=" + submissionId + " fileId=" + fileId);
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    }
  }

  @Override
  public CanAccessRoadmapFileResponse canAccessCommunityFile(String fileId, String userId, boolean moderator) {
    if (fileId == null || fileId.isBlank())
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    try {
      return roadmapStub.withWaitForReady().withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
          .canAccessCommunityFile(CanAccessCommunityFileRequest.newBuilder()
              .setFileId(fileId).setUserId(userId == null ? "" : userId).setModerator(moderator).build());
    } catch (Exception exception) {
      logRpcFailure("canAccessCommunityFile", exception, "fileId=" + fileId);
      return CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("UNKNOWN").setVerified(false).build();
    }
  }

  private void logRpcFailure(String method, Exception failure, String context) {
    Throwable root = failure;
    while (root.getCause() != null && root.getCause() != root) root = root.getCause();
    if (failure instanceof StatusRuntimeException status) {
      log.warn("Roadmap gRPC {} unavailable/failed ({}): status={} description={} rootCause={} {}",
          method, context, status.getStatus().getCode(), status.getStatus().getDescription(),
          root.getClass().getName(), root.getMessage());
    } else {
      log.warn("Roadmap gRPC {} failed closed ({}): rootCause={} {}",
          method, context, root.getClass().getName(), root.getMessage(), failure);
    }
  }

  private ValidateRoadmapStorageContextResponse buildFallbackResponse(String roadmapId, String userId) {
    return ValidateRoadmapStorageContextResponse.newBuilder()
        .setRoadmapId(roadmapId != null ? roadmapId : "")
        .setUserId(userId != null ? userId : "")
        .setFound(false)
        .setAllowed(false)
        .setRoadmapOwnerId("")
        .build();
  }
}
