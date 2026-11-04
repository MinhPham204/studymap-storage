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
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").build());
        when(roadmap.canAccessRoadmapFile("roadmap-copy", "file-1", "student-1"))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(true).setScope("PUBLISHED").build());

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
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").build());
        when(roadmap.canAccessRoadmapFile(eq("roadmap-copy"), eq("file-2"), eq("student-1")))
                .thenReturn(CanAccessRoadmapFileResponse.newBuilder().setAllowed(false).setScope("NONE").build());

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(controller, "authorizeFile", metadata,
                authenticatedStudent()))
                .isInstanceOf(ResponseStatusException.class);
    }

    private static UsernamePasswordAuthenticationToken authenticatedStudent() {
        return new UsernamePasswordAuthenticationToken("student-1", "token",
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT")));
    }
}
