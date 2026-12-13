package com.memap.storage.grpc.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.memap.grpc.roadmap.CanAccessCommunityFileRequest;
import com.memap.grpc.roadmap.RoadmapLookupServiceGrpc;
import com.memap.grpc.roadmap.CanAccessRoadmapFileRequest;
import com.memap.grpc.roadmap.CanAccessQuizAttemptFileRequest;
import com.memap.grpc.roadmap.CanAccessAssignmentSubmissionFileRequest;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextRequest;
import com.memap.grpc.roadmap.ValidateRoadmapStorageContextResponse;
import com.memap.storage.exception.AppException;
import com.memap.storage.exception.ErrorCode;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RoadmapGrpcClientImplTest {

  @Mock
  private RoadmapLookupServiceGrpc.RoadmapLookupServiceBlockingStub roadmapStub;

  private RoadmapGrpcClientImpl client;

  @BeforeEach
  void setUp() {
    client = new RoadmapGrpcClientImpl(5000L);
    client.setRoadmapStub(roadmapStub);
    Mockito.lenient().when(roadmapStub.withWaitForReady()).thenReturn(roadmapStub);
  }

  @Test
  void shouldReturnRpcResponseWhenValidationSucceeds() {
    ValidateRoadmapStorageContextResponse expectedResponse = ValidateRoadmapStorageContextResponse.newBuilder()
        .setRoadmapId("rm-1")
        .setUserId("user-1")
        .setFound(true)
        .setAllowed(true)
        .setRoadmapOwnerId("owner-1")
        .build();

    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.validateRoadmapStorageContext(any(ValidateRoadmapStorageContextRequest.class)))
        .thenReturn(expectedResponse);

    ValidateRoadmapStorageContextResponse response = client.validateRoadmapStorageContext("rm-1", "user-1");

    assertThat(response).isEqualTo(expectedResponse);
    verify(roadmapStub).withDeadlineAfter(5000L, TimeUnit.MILLISECONDS);
    verify(roadmapStub).validateRoadmapStorageContext(any(ValidateRoadmapStorageContextRequest.class));
  }

  @Test
  void shouldReportDependencyUnavailableWhenGrpcServiceIsUnavailable() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.validateRoadmapStorageContext(any(ValidateRoadmapStorageContextRequest.class)))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

    assertThatThrownBy(() -> client.validateRoadmapStorageContext("rm-1", "user-1"))
        .isInstanceOf(AppException.class)
        .extracting("errorCode").isEqualTo(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
  }

  @Test
  void shouldReportDependencyUnavailableWhenDeadlineIsExceeded() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.validateRoadmapStorageContext(any(ValidateRoadmapStorageContextRequest.class)))
        .thenThrow(new StatusRuntimeException(Status.DEADLINE_EXCEEDED));

    assertThatThrownBy(() -> client.validateRoadmapStorageContext("rm-2", "user-2"))
        .isInstanceOf(AppException.class)
        .extracting("errorCode").isEqualTo(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
  }

  @Test
  void shouldReportDependencyUnavailableWhenUnexpectedExceptionOccurs() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.validateRoadmapStorageContext(any(ValidateRoadmapStorageContextRequest.class)))
        .thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(() -> client.validateRoadmapStorageContext("rm-3", "user-3"))
        .isInstanceOf(AppException.class)
        .extracting("errorCode").isEqualTo(ErrorCode.ROADMAP_SERVICE_UNAVAILABLE);
  }

  @Test
  void shouldReturnFallbackWithoutCallingGrpcWhenInputIsBlank() {
    ValidateRoadmapStorageContextResponse response = client.validateRoadmapStorageContext("", "user-1");

    assertFallbackResponse(response, "", "user-1");
    verify(roadmapStub, never()).withDeadlineAfter(eq(5000L), eq(TimeUnit.MILLISECONDS));
  }

  @Test
  void fileReferenceTransportFailureIsMarkedUnverified() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessRoadmapFile(any(CanAccessRoadmapFileRequest.class)))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

    CanAccessRoadmapFileResponse response = client.canAccessRoadmapFile("r1", "f1", "");

    assertThat(response.getVerified()).isFalse();
    assertThat(response.getScope()).isEqualTo("UNKNOWN");
  }

  private void assertFallbackResponse(
      ValidateRoadmapStorageContextResponse response,
      String roadmapId,
      String userId) {
    assertThat(response.getRoadmapId()).isEqualTo(roadmapId);
    assertThat(response.getUserId()).isEqualTo(userId);
    assertThat(response.getFound()).isFalse();
    assertThat(response.getAllowed()).isFalse();
    assertThat(response.getRoadmapOwnerId()).isEmpty();
  }
  @Test
  void communityFileAnswerIsPassedThroughWithTheCallerId() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessCommunityFile(any(CanAccessCommunityFileRequest.class)))
        .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true).setScope("COMMUNITY").build());

    CanAccessRoadmapFileResponse response = client.canAccessCommunityFile("f1", null, false);

    assertThat(response.getAllowed()).isTrue();
    assertThat(response.getVerified()).isTrue();
    verify(roadmapStub).canAccessCommunityFile(CanAccessCommunityFileRequest.newBuilder().setFileId("f1").setUserId("").build());
  }

  @Test
  void communityFileCheckFailsClosedWhenTheRpcFailsOrTheFileIdIsBlank() {
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessCommunityFile(any(CanAccessCommunityFileRequest.class)))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

    CanAccessRoadmapFileResponse failed = client.canAccessCommunityFile("f1", "u1", false);
    assertThat(failed.getAllowed()).isFalse();
    assertThat(failed.getVerified()).isFalse();

    CanAccessRoadmapFileResponse blank = client.canAccessCommunityFile(" ", "u1", false);
    assertThat(blank.getAllowed()).isFalse();
    assertThat(blank.getVerified()).isFalse();
  }

  @Test
  void quizAttemptFileCheckPassesTheAttemptFileAndLearnerToRoadmap() {
    CanAccessRoadmapFileResponse allowed = CanAccessRoadmapFileResponse.newBuilder()
        .setAllowed(true).setVerified(true).setScope("QUIZ_ATTEMPT").build();
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessQuizAttemptFile(any(CanAccessQuizAttemptFileRequest.class))).thenReturn(allowed);

    CanAccessRoadmapFileResponse response = client.canAccessQuizAttemptFile("attempt-1", "image-1", "student-1");

    assertThat(response).isEqualTo(allowed);
    verify(roadmapStub).canAccessQuizAttemptFile(CanAccessQuizAttemptFileRequest.newBuilder()
        .setAttemptId("attempt-1").setFileId("image-1").setUserId("student-1").build());
  }

  @Test
  void quizAttemptFileCheckFailsClosedOnBlankInputOrRpcFailure() {
    CanAccessRoadmapFileResponse blank = client.canAccessQuizAttemptFile(" ", "image-1", "student-1");
    assertThat(blank.getAllowed()).isFalse();
    assertThat(blank.getVerified()).isFalse();
    verify(roadmapStub, never()).withDeadlineAfter(eq(5000L), eq(TimeUnit.MILLISECONDS));

    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessQuizAttemptFile(any(CanAccessQuizAttemptFileRequest.class)))
        .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));
    CanAccessRoadmapFileResponse failed = client.canAccessQuizAttemptFile("attempt-1", "image-1", "student-1");
    assertThat(failed.getAllowed()).isFalse();
    assertThat(failed.getVerified()).isFalse();
  }

  @Test
  void assignmentSubmissionFileCheckPassesSubmissionAndFailsClosed() {
    CanAccessRoadmapFileResponse allowed = CanAccessRoadmapFileResponse.newBuilder()
        .setAllowed(true).setVerified(true).setScope("ASSIGNMENT_SUBMISSION").build();
    when(roadmapStub.withDeadlineAfter(5000L, TimeUnit.MILLISECONDS)).thenReturn(roadmapStub);
    when(roadmapStub.canAccessAssignmentSubmissionFile(any(CanAccessAssignmentSubmissionFileRequest.class)))
        .thenReturn(allowed);

    CanAccessRoadmapFileResponse response = client.canAccessAssignmentSubmissionFile("submission-1", "file-1", "teacher-1");

    assertThat(response).isEqualTo(allowed);
    verify(roadmapStub).canAccessAssignmentSubmissionFile(CanAccessAssignmentSubmissionFileRequest.newBuilder()
        .setSubmissionId("submission-1").setFileId("file-1").setUserId("teacher-1").build());

    CanAccessRoadmapFileResponse blank = client.canAccessAssignmentSubmissionFile(" ", "file-1", "teacher-1");
    assertThat(blank.getAllowed()).isFalse();
    assertThat(blank.getVerified()).isFalse();
  }
}
