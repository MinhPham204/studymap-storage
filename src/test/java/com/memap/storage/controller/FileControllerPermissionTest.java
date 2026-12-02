package com.memap.storage.controller;

import com.memap.storage.dto.response.FileInfoResponse;
import com.memap.storage.entity.FileMetadata;
import com.memap.storage.grpc.client.RoadmapGrpcClient;
import com.memap.storage.service.IFileService;
import com.memap.grpc.roadmap.CanAccessRoadmapFileResponse;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.core.io.ByteArrayResource;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class FileControllerPermissionTest {
    private final IFileService files = mock(IFileService.class);
    private final RoadmapGrpcClient roadmap = mock(RoadmapGrpcClient.class);
    private final FileController controller = new FileController(files, roadmap);

    @Test
    void anonymousCanReadInfoOnlyWhenRoadmapServiceAllowsPublicPublishedReference() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").roadmapId("r1").build());
        when(roadmap.canAccessRoadmapFile("r1", "f1", "")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true).setScope("PUBLISHED").build());
        when(files.getInfo("f1")).thenReturn(FileInfoResponse.builder().fileId("f1").name("Lesson.pdf").build());

        var response = controller.getInfo("f1", null);

        assertThat(response.getBody().getResult().getFileId()).isEqualTo("f1");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        verify(roadmap).canAccessRoadmapFile("r1", "f1", "");
    }

    @Test
    void deniedFileDoesNotReturnMetadata() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").roadmapId("r1").build());
        when(roadmap.canAccessRoadmapFile("r1", "f1", "guest")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).build());
        var guest = new UsernamePasswordAuthenticationToken("guest", "n/a", java.util.List.of());

        assertThatThrownBy(() -> controller.getInfo("f1", guest))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(403);
        verify(files, never()).getInfo("f1");
    }

    @Test
    void deleteRefusesFilesReferencedByPublishedOrLearningEvidence() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").roadmapId("r1").build());
        when(roadmap.canAccessRoadmapFile("r1", "f1", "")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("PUBLISHED").build());

        assertThatThrownBy(() -> controller.delete("f1"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(409);
        verify(files, never()).delete("f1");
    }

    @Test
    void publicPublishedScopeAllowsAnonymousDownloadAndInlineAccessWithoutCaching() {
        FileMetadata metadata = FileMetadata.builder().id("f1").roadmapId("r1").originalName("lesson.pdf")
                .contentType("application/pdf").size(6L).md5Checksum("abc").build();
        when(files.getFileMetadata("f1")).thenReturn(metadata);
        when(roadmap.canAccessRoadmapFile("r1", "f1", "")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true).setScope("PUBLISHED").build());
        when(files.download("f1")).thenReturn(new ByteArrayResource("lesson".getBytes(StandardCharsets.UTF_8)));

        var download = controller.download("f1", null, null);
        var preview = controller.access("f1", null, null);

        assertThat(download.getStatusCode().value()).isEqualTo(200);
        assertThat(download.getHeaders().getFirst("Content-Disposition")).contains("attachment");
        assertThat(preview.getStatusCode().value()).isEqualTo(200);
        assertThat(preview.getHeaders().getFirst("Content-Disposition")).contains("inline");
        assertThat(preview.getHeaders().getCacheControl()).contains("no-store");
    }

    @Test
    void accessAndDownloadBothRejectUnreferencedNonOwner() {
        FileMetadata metadata = FileMetadata.builder().id("f1").roadmapId("r1").build();
        when(files.getFileMetadata("f1")).thenReturn(metadata);
        when(roadmap.canAccessRoadmapFile("r1", "f1", "guest")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).setScope("NONE").build());
        var guest = new UsernamePasswordAuthenticationToken("guest", "n/a", java.util.List.of());

        assertThatThrownBy(() -> controller.access("f1", guest, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.download("f1", guest, null)).isInstanceOf(ResponseStatusException.class);
        verify(files, never()).download("f1");
    }

    @Test
    void learnerCanReadUnattachedQuizIllustrationOnlyThroughTheirAuthorizedAttempt() {
        FileMetadata metadata = FileMetadata.builder().id("f1").ownerId("teacher")
                .originalName("question.png").contentType("image/png").size(4L).md5Checksum("abc").build();
        when(files.getFileMetadata("f1")).thenReturn(metadata);
        when(roadmap.canAccessQuizAttemptFile("attempt-1", "f1", "student-1")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setVerified(true)
                        .setScope("QUIZ_ATTEMPT").build());
        when(files.download("f1")).thenReturn(new ByteArrayResource(new byte[] {1, 2, 3, 4}));
        var student = new UsernamePasswordAuthenticationToken("student-1", "n/a", java.util.List.of());

        var response = controller.download("f1", student, "attempt-1", null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(roadmap).canAccessQuizAttemptFile("attempt-1", "f1", "student-1");
    }

    @Test
    void attemptFileCheckDoesNotGrantAccessToAnotherStudent() {
        FileMetadata metadata = FileMetadata.builder().id("f1").ownerId("teacher").build();
        when(files.getFileMetadata("f1")).thenReturn(metadata);
        when(roadmap.canAccessQuizAttemptFile("attempt-1", "f1", "student-2")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).setScope("NONE").build());
        when(roadmap.canAccessCommunityFile("f1", "student-2", false)).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).setScope("NONE").build());
        var otherStudent = new UsernamePasswordAuthenticationToken("student-2", "n/a", java.util.List.of());

        assertThatThrownBy(() -> controller.access("f1", otherStudent, "attempt-1", null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(403);
        verify(files, never()).download("f1");
    }

    @Test
    void authorizationTransportFailureReturnsServiceUnavailableInsteadOfForbidden() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").roadmapId("r1").build());
        when(roadmap.canAccessRoadmapFile("r1", "f1", "guest")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(false).build());
        var guest = new UsernamePasswordAuthenticationToken("guest", "n/a", java.util.List.of());

        assertThatThrownBy(() -> controller.access("f1", guest, null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(503);
    }

    @Test
    void attemptAuthorizationTransportFailureIsNotMaskedByVerifiedCommunityDenial() {
        when(files.getFileMetadata("f1")).thenReturn(FileMetadata.builder().id("f1").ownerId("teacher").build());
        when(roadmap.canAccessQuizAttemptFile("attempt-1", "f1", "student-1")).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(false).build());
        when(roadmap.canAccessCommunityFile("f1", "student-1", false)).thenReturn(
                CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setVerified(true).build());
        var student = new UsernamePasswordAuthenticationToken("student-1", "n/a", java.util.List.of());

        assertThatThrownBy(() -> controller.access("f1", student, "attempt-1", null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(503);
    }

    @Test
    void missingFileReturnsNotFoundBeforeRoadmapPermissionLookup() {
        when(files.getFileMetadata("missing")).thenThrow(new ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "File not found"));
        assertThatThrownBy(() -> controller.getInfo("missing", null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(error -> ((ResponseStatusException) error).getStatusCode().value())
                .isEqualTo(404);
        verifyNoInteractions(roadmap);
    }
}
