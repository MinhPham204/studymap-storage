package com.memap.storage.controller;

import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.service.IFileService;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileControllerTest {
    private final IFileService fileService = mock(IFileService.class);
    private final RoadmapGrpcClient roadmap = mock(RoadmapGrpcClient.class);
    private final FileController controller = new FileController(fileService, roadmap);

    @Test
    void checksEachRoadmapReferenceUntilOneCurrentScopeAllowsAccess() {
        var metadata = com.memap.storage.entity.FileMetadata.builder().id("file-1")
                .ownerId("uploader").roadmapId("roadmap-source").referencedRoadmapIds(java.util.List.of("roadmap-copy"))
                .build();
        when(roadmap.canAccessRoadmapFile("roadmap-source", "file-1", "student-1"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").setVerified(true).build());
        when(roadmap.canAccessRoadmapFile("roadmap-copy", "file-1", "student-1"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setScope("PUBLISHED").setVerified(true).build());

        ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata,
                authenticatedStudent());

        verify(roadmap).canAccessRoadmapFile("roadmap-copy", "file-1", "student-1");
    }

    @Test
    void deniesFileWhenNoReferencedRoadmapGrantsCurrentAccess() {
        var metadata = com.memap.storage.entity.FileMetadata.builder().id("file-2")
                .ownerId("uploader").roadmapId("roadmap-private").referencedRoadmapIds(java.util.List.of("roadmap-copy"))
                .build();
        when(roadmap.canAccessRoadmapFile(eq("roadmap-private"), eq("file-2"), eq("student-1")))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").setVerified(true).build());
        when(roadmap.canAccessRoadmapFile(eq("roadmap-copy"), eq("file-2"), eq("student-1")))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").setVerified(true).build());

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata,
                authenticatedStudent()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
    }

    @Test
    void authorizesHistoricalAssignmentEvidenceThroughItsSubmissionId() {
        var metadata = com.memap.storage.entity.FileMetadata.builder().id("evidence-file")
                .ownerId("uploader").build();
        when(roadmap.canAccessAssignmentSubmissionFile("submission-1", "evidence-file", "student-1"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true)
                        .setScope("ASSIGNMENT_SUBMISSION").build());

        ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata, authenticatedStudent(), null, "submission-1");

        verify(roadmap).canAccessAssignmentSubmissionFile("submission-1", "evidence-file", "student-1");
    }

    @Test
    void fileOwnerCannotBypassDeniedQuizAttemptEvidenceAuthorization() {
        var metadata = com.memap.storage.entity.FileMetadata.builder().id("evidence-file")
                .ownerId("student-1").roadmapId("roadmap-private").build();
        when(roadmap.canAccessQuizAttemptFile("attempt-1", "evidence-file", "student-1"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true)
                        .setScope("NONE").build());

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata,
                authenticatedStudent(), "attempt-1", null))
                .isInstanceOf(ResponseStatusException.class);

        verify(roadmap).canAccessQuizAttemptFile("attempt-1", "evidence-file", "student-1");
        org.mockito.Mockito.verify(roadmap, org.mockito.Mockito.never())
                .canAccessRoadmapFile(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString());
    }

    private static UsernamePasswordAuthenticationToken authenticatedStudent() {
        return new UsernamePasswordAuthenticationToken("student-1", "token",
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT")));
    }
}
