package com.memap.storage.controller;

import com.memap.storage.entity.FileMetadata;
import com.memap.storage.repository.FileMetadataRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileReferenceControllerTest {
    private final FileMetadataRepository files = mock(FileMetadataRepository.class);
    private final FileReferenceController controller = new FileReferenceController(files);

    FileReferenceControllerTest() {
        ReflectionTestUtils.setField(controller, "internalApiKey", "test-key");
    }

    @Test
    void grantsDestinationRoadmapReferenceWithoutCopyingTheFile() {
        FileMetadata metadata = FileMetadata.builder().id("file-1").ownerId("uploader")
                .roadmapId("source-roadmap").referencedRoadmapIds(List.of()).build();
        when(files.findById("file-1")).thenReturn(Optional.of(metadata));
        when(files.save(any(FileMetadata.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.grant("test-key", new FileReferenceController.ReferenceRequest(
                "source-roadmap", "copy-roadmap", "teacher", List.of("file-1", "file-1")));

        assertThat(metadata.getReferencedRoadmapIds()).containsExactly("copy-roadmap");
        verify(files).save(metadata);
    }

    @Test
    void rejectsGrantWhenSourceRoadmapDoesNotReferenceFile() {
        when(files.findById("file-1")).thenReturn(Optional.of(FileMetadata.builder().id("file-1")
                .ownerId("owner").roadmapId("other-roadmap").build()));

        assertThatThrownBy(() -> controller.grant("test-key", new FileReferenceController.ReferenceRequest(
                "source-roadmap", "copy-roadmap", "teacher", List.of("file-1"))))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void revokeIsIdempotentAndLeavesOriginalRoadmapReference() {
        FileMetadata metadata = FileMetadata.builder().id("file-1").roadmapId("source-roadmap")
                .referencedRoadmapIds(List.of("copy-roadmap")).build();
        when(files.findById("file-1")).thenReturn(Optional.of(metadata));
        when(files.save(any(FileMetadata.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.revoke("test-key", new FileReferenceController.ReferenceRequest(
                null, "copy-roadmap", null, List.of("file-1", "file-1")));
        controller.revoke("test-key", new FileReferenceController.ReferenceRequest(
                null, "copy-roadmap", null, List.of("file-1")));

        assertThat(metadata.getRoadmapId()).isEqualTo("source-roadmap");
        assertThat(metadata.getReferencedRoadmapIds()).isEmpty();
    }
}
